package com.deepblue.yd_jz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** 固定公开资讯源，聚合目录并提供站内正文阅读。 */
@Service
public class FinanceNewsService {
    public record Article(String id, String title, String summary, String source, String url, Instant publishedAt) {}
    public record SourceStatus(String name, String status, Instant updatedAt) {}
    public record Feed(List<Article> articles, List<Article> knowledgeArticles, List<SourceStatus> sources, Instant checkedAt) {}
    private record Source(String name, String endpoint) {}
    private record Snapshot(List<Article> articles, Instant updatedAt, boolean available) {}
    private static final List<Source> SOURCES = List.of(
            new Source("中国新闻网", "https://www.chinanews.com.cn/rss/finance.xml"),
            new Source("新浪财经", "https://feed.mix.sina.com.cn/api/roll/get?pageid=153&lid=2516&num=40&page=1"),
            new Source("中国投资者网", "https://www.investor.org.cn/xxzx/tzzkt/jj/jczs/"));
    private static final int MAX_BYTES = 2_000_000;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final ObjectMapper mapper = new ObjectMapper();
    private final Clock clock;
    private final java.util.function.Function<URI, byte[]> loader;
    private final Map<String, Snapshot> snapshots = new HashMap<>();
    private Instant nextCheck = Instant.EPOCH;
    private Feed cached;
    private final Map<String, Article> catalog = new LinkedHashMap<>();
    private final Map<String, FinanceArticleExtractor.Detail> details = new LinkedHashMap<>();
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.jdbc.core.JdbcTemplate savedArticles;

    public FinanceNewsService() {
        this.clock = Clock.systemUTC();
        this.loader = this::download;
    }

    FinanceNewsService(Clock clock, java.util.function.Function<URI, byte[]> loader) {
        this.clock = clock;
        this.loader = loader;
    }

    // 所有用户共享缓存；失败时保留该源的上次成功结果，一分钟后再尝试。
    public synchronized Feed getNews() {
        Instant now = clock.instant();
        if (cached != null && now.isBefore(nextCheck)) return cached;
        List<CompletableFuture<Snapshot>> jobs = SOURCES.stream()
                .map(source -> CompletableFuture.supplyAsync(() -> fetch(source))).toList();
        List<SourceStatus> statuses = new ArrayList<>();
        Map<String, Article> unique = new LinkedHashMap<>();
        boolean allAvailable = true;
        for (int i = 0; i < SOURCES.size(); i++) {
            Source source = SOURCES.get(i);
            Snapshot fresh = jobs.get(i).join();
            Snapshot previous = snapshots.get(source.name());
            Snapshot selected = fresh.available() ? fresh : previous;
            if (fresh.available()) snapshots.put(source.name(), fresh);
            allAvailable &= fresh.available();
            statuses.add(new SourceStatus(source.name(), fresh.available() ? "ok" : selected == null ? "unavailable" : "stale",
                    selected == null ? null : selected.updatedAt()));
            if (selected != null) selected.articles().forEach(article -> unique.putIfAbsent(article.url(), article));
        }
        Comparator<Article> byDate = Comparator.comparing(Article::publishedAt, Comparator.nullsLast(Comparator.reverseOrder()));
        List<Article> articles = unique.values().stream().filter(a -> !a.source().equals("中国投资者网")).sorted(byDate).limit(80).toList();
        List<Article> knowledge = unique.values().stream().filter(a -> a.source().equals("中国投资者网")).sorted(byDate).limit(30).toList();
        cached = new Feed(articles, knowledge, List.copyOf(statuses), now);
        unique.values().forEach(article -> catalog.put(article.id(), article));
        while (catalog.size() > 1000) catalog.remove(catalog.keySet().iterator().next());
        nextCheck = now.plusSeconds(allAvailable ? 600 : 60);
        return cached;
    }

    public FinanceArticleExtractor.Detail getArticle(String id) {
        Article article;
        synchronized (this) { article = catalog.get(id); }
        if (article == null) {
            getNews();
            synchronized (this) { article = catalog.get(id); }
        }
        if (article == null && savedArticles != null) {
            var saved = savedArticles.query("SELECT title,source,url FROM finance_reading_article WHERE article_key=?",
                    (r,i) -> new Article(id,r.getString(1),"",r.getString(2),r.getString(3),null), "external:"+id);
            if (!saved.isEmpty()) {
                Article restored = saved.get(0);
                String domain = switch (restored.source()) {
                    case "新浪财经" -> "sina.com.cn";
                    case "中国新闻网" -> "chinanews.com.cn";
                    case "中国投资者网" -> "investor.org.cn";
                    default -> "";
                };
                if (!domain.isEmpty() && safeUrl(restored.url(),domain)) {
                    article=restored;
                    synchronized (this) { catalog.put(id,article); }
                }
            }
        }
        if (article == null) throw new IllegalArgumentException("文章已失效，请返回列表刷新后重试");
        synchronized (details) {
            var detail = details.get(id);
            if (detail != null && detail.fetchedAt().plusSeconds(1800).isAfter(clock.instant())) return detail;
        }
        var detail = FinanceArticleExtractor.extract(article, loader.apply(URI.create(article.url())), clock.instant());
        synchronized (details) {
            details.put(id, detail);
            while (details.size() > 100) details.remove(details.keySet().iterator().next());
        }
        return detail;
    }

    public record ArticleImage(byte[] bytes, String contentType) {}

    public ArticleImage getArticleImage(String id, int index) {
        var detail = getArticle(id);
        if (index < 0 || index >= detail.blocks().size()) throw new IllegalArgumentException("图片不存在");
        var block = detail.blocks().get(index);
        if (!block.type().equals("image")) throw new IllegalArgumentException("图片不存在");
        byte[] bytes = download(URI.create(block.imageUrl()), detail.article().url(), 8_000_000);
        String mime;
        if (bytes.length > 3 && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255) mime = "image/jpeg";
        else if (bytes.length > 8 && bytes[0] == (byte)137 && bytes[1] == 80 && bytes[2] == 78 && bytes[3] == 71) mime = "image/png";
        else if (bytes.length > 6 && new String(bytes, 0, 6, StandardCharsets.US_ASCII).matches("GIF8[79]a")) mime = "image/gif";
        else if (bytes.length > 12 && new String(bytes, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
                && new String(bytes, 8, 4, StandardCharsets.US_ASCII).equals("WEBP")) mime = "image/webp";
        else throw new IllegalStateException("不支持的图片格式");
        return new ArticleImage(bytes, mime);
    }

    private Snapshot fetch(Source source) {
        try {
            byte[] bytes = loader.apply(URI.create(source.endpoint()));
            List<Article> articles = switch (source.name()) {
                case "新浪财经" -> parseSina(bytes);
                case "中国投资者网" -> parseKnowledge(bytes);
                default -> parseRss(bytes);
            };
            if (articles.isEmpty()) throw new IllegalStateException("Empty upstream feed");
            return new Snapshot(articles, clock.instant(), true);
        } catch (Exception ex) {
            return new Snapshot(List.of(), null, false);
        }
    }

    private byte[] download(URI uri) {
        return download(uri, null, MAX_BYTES);
    }

    private byte[] download(URI uri, String referer, int limit) {
        var builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5))
                .header("User-Agent", "EasyAccounts-FinanceReader/1.0")
                .header("Accept", "text/html, application/json, application/xml, text/xml, image/*");
        if (referer != null) builder.header("Referer", referer);
        HttpRequest request = builder.GET().build();
        // 同时限制完整响应的耗时和大小，慢速响应也不能一直占用刷新锁。
        var future = client.sendAsync(request, info -> new LimitedBodySubscriber(limit));
        try {
            HttpResponse<byte[]> response = future.get(6, java.util.concurrent.TimeUnit.SECONDS);
            if (response.statusCode() != 200) throw new IllegalStateException("Upstream status " + response.statusCode());
            return response.body();
        } catch (Exception ex) {
            future.cancel(true);
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("Finance feed unavailable", ex);
        }
    }

    List<Article> parseSina(byte[] bytes) throws Exception {
        JsonNode result = mapper.readTree(bytes).path("result");
        if (result.path("status").path("code").asInt(-1) != 0) throw new IllegalArgumentException("Invalid feed");
        List<Article> articles = new ArrayList<>();
        for (JsonNode item : result.path("data")) {
            Instant date = null;
            try { date = Instant.ofEpochSecond(Long.parseLong(item.path("ctime").asText())); } catch (RuntimeException ignored) {}
            add(articles, item.path("title").asText(), item.path("intro").asText(), "新浪财经",
                    item.path("url").asText(), date, "sina.com.cn");
        }
        return List.copyOf(articles);
    }

    List<Article> parseKnowledge(byte[] bytes) {
        String html = new String(bytes, StandardCharsets.UTF_8);
        var links = java.util.regex.Pattern.compile("<a\\b(?=[^>]*\\bclass=[\"']reading_list_top[\"'])[^>]*\\bhref=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
                java.util.regex.Pattern.DOTALL | java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
        var titlePattern = java.util.regex.Pattern.compile("<div\\b[^>]*class=[\"']title[\"'][^>]*>(.*?)</div>", java.util.regex.Pattern.DOTALL);
        var datePattern = java.util.regex.Pattern.compile("<span\\b[^>]*class=[\"']date[\"'][^>]*>\\s*(\\d{4}-\\d{2}-\\d{2})\\s*</span>");
        List<Article> articles = new ArrayList<>();
        URI base = URI.create("https://www.investor.org.cn/xxzx/tzzkt/jj/jczs/");
        while (links.find() && articles.size() < 30) {
            var title = titlePattern.matcher(links.group(2));
            if (!title.find()) continue;
            var date = datePattern.matcher(links.group(2));
            Instant published = null;
            if (date.find()) {
                try { published = LocalDate.parse(date.group(1)).atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant(); }
                catch (RuntimeException ignored) {}
            }
            try {
                String url = base.resolve(links.group(1)).toString();
                add(articles, title.group(1), "中国投资者网基础知识栏目 · 点击阅读原文", "中国投资者网", url, published, "investor.org.cn");
            } catch (RuntimeException ignored) { /* 单条异常链接不影响其他投教内容 */ }
        }
        return List.copyOf(articles);
    }

    List<Article> parseRss(byte[] bytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        NodeList items = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes)).getElementsByTagName("item");
        List<Article> articles = new ArrayList<>();
        for (int i = 0; i < Math.min(items.getLength(), 80); i++) {
            Element item = (Element) items.item(i);
            Instant date = null;
            try { date = ZonedDateTime.parse(child(item, "pubDate"), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant(); }
            catch (RuntimeException ignored) {}
            add(articles, child(item, "title"), child(item, "description"), "中国新闻网", child(item, "link"), date, "chinanews.com.cn");
        }
        return List.copyOf(articles);
    }

    private static String child(Element item, String name) {
        NodeList nodes = item.getElementsByTagName(name);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent();
    }

    private static void add(List<Article> list, String title, String summary, String source, String url, Instant date, String domain) {
        if (!safeUrl(url, domain) || clean(title).isBlank()) return;
        String id = UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)).toString();
        list.add(new Article(id, clean(title), clean(summary), source, url, date));
    }

    static boolean safeUrl(String url, String domain) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            return ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) && uri.getUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443 || uri.getPort() == 80)
                    && host != null && (host.equals(domain) || host.endsWith("." + domain));
        } catch (RuntimeException ex) { return false; }
    }

    private static String clean(String text) {
        String cleaned = text.replaceAll("(?s)<[^>]*>", " ").replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&quot;", "\"").replaceAll("\\s+", " ").strip();
        return cleaned.substring(0, Math.min(600, cleaned.length()));
    }

    private static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final int limit;
        private java.util.concurrent.Flow.Subscription subscription;
        LimitedBodySubscriber(int limit) { this.limit = limit; }
        public java.util.concurrent.CompletionStage<byte[]> getBody() { return body; }
        public void onSubscribe(java.util.concurrent.Flow.Subscription value) { subscription = value; value.request(1); }
        public void onNext(List<java.nio.ByteBuffer> buffers) {
            for (java.nio.ByteBuffer buffer : buffers) {
                if (output.size() + buffer.remaining() > limit) {
                    subscription.cancel(); body.completeExceptionally(new IllegalStateException("Feed too large")); return;
                }
                byte[] chunk = new byte[buffer.remaining()]; buffer.get(chunk); output.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { body.completeExceptionally(error); }
        public void onComplete() { body.complete(output.toByteArray()); }
    }
}
