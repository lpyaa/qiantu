package com.deepblue.yd_jz.service;

import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/** 输出纯文本和受限图片地址，前端不渲染外站 HTML、脚本或 iframe。 */
public final class FinanceArticleExtractor {
    public record Block(String type, String text, String imageUrl) {}
    public record Detail(FinanceNewsService.Article article, List<Block> blocks, Instant fetchedAt, boolean hasUnsupportedMedia) {}
    private static final Set<String> SKIP = Set.of("script", "style", "iframe", "form", "button", "input", "select", "noscript", "object", "embed");
    private static final Set<String> BLOCK = Set.of("p", "div", "h1", "h2", "h3", "h4", "li", "blockquote", "tr", "table", "ul", "ol", "section", "figure", "figcaption");
    private static final Pattern NOISE = Pattern.compile("(?:^|[ _-])(ad|ads|advert|share|recommend|related|app|banner|stock|wgt)(?:$|[ _-])", Pattern.CASE_INSENSITIVE);
    private FinanceArticleExtractor() {}

    private static class Node {
        String tag, id, css;
        Map<String, String> attrs = new HashMap<>();
        List<Object> children = new ArrayList<>();
        Node(String tag) { this.tag = tag; }
        boolean hasClass(String name) { return Arrays.asList(css.split("\\s+")).contains(name); }
    }

    public static Detail extract(FinanceNewsService.Article article, byte[] bytes, Instant now) {
        try {
            String html = decode(bytes).replaceAll("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>", "");
            Node root = parse(html);
            Node content = find(root, article.source());
            if (content == null) throw new IllegalStateException("未找到可阅读的正文");
            List<Block> blocks = new ArrayList<>();
            StringBuilder text = new StringBuilder();
            boolean[] unsupported = {false};
            walk(content, URI.create(article.url()), blocks, text, unsupported);
            flush(blocks, text, "paragraph");
            if (blocks.isEmpty()) throw new IllegalStateException("正文为空或暂不支持站内阅读");
            return new Detail(article, List.copyOf(blocks), now, unsupported[0]);
        } catch (IllegalStateException ex) { throw ex; }
        catch (Exception ex) { throw new IllegalStateException("暂时无法提取正文", ex); }
    }

    private static String decode(byte[] bytes) {
        String prefix = new String(bytes, 0, Math.min(bytes.length, 8192), StandardCharsets.ISO_8859_1);
        var encoding = Pattern.compile("charset\\s*=\\s*[\"']?\\s*([a-zA-Z0-9_-]+)", Pattern.CASE_INSENSITIVE).matcher(prefix);
        Charset charset = StandardCharsets.UTF_8;
        if (encoding.find()) {
            String name = encoding.group(1);
            if (name.equalsIgnoreCase("gb2312") || name.equalsIgnoreCase("gbk")) name = "GB18030";
            try { charset = Charset.forName(name); } catch (RuntimeException ignored) {}
        }
        return new String(bytes, charset);
    }

    private static Node parse(String html) throws Exception {
        Node root = new Node("root"); root.id = ""; root.css = "";
        Deque<Node> stack = new ArrayDeque<>(); stack.push(root);
        new ParserDelegator().parse(new StringReader(html), new HTMLEditorKit.ParserCallback() {
            private Node node(HTML.Tag tag, MutableAttributeSet attrs) {
                Node n = new Node(tag.toString().toLowerCase(Locale.ROOT));
                for (var keys = attrs.getAttributeNames(); keys.hasMoreElements();) {
                    Object key = keys.nextElement();
                    n.attrs.put(key.toString().toLowerCase(Locale.ROOT), String.valueOf(attrs.getAttribute(key)));
                }
                n.id = n.attrs.getOrDefault("id", ""); n.css = n.attrs.getOrDefault("class", "");
                stack.peek().children.add(n); return n;
            }
            public void handleStartTag(HTML.Tag tag, MutableAttributeSet attrs, int pos) { stack.push(node(tag, attrs)); }
            public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attrs, int pos) { node(tag, attrs); }
            public void handleEndTag(HTML.Tag tag, int pos) {
                String name = tag.toString();
                if (stack.stream().noneMatch(n -> n.tag.equals(name))) return;
                while (stack.size() > 1) { if (stack.pop().tag.equals(name)) break; }
            }
            public void handleText(char[] data, int pos) { stack.peek().children.add(new String(data)); }
        }, true);
        return root;
    }

    private static Node find(Node node, String source) {
        boolean match = switch (source) {
            case "新浪财经" -> node.id.equals("artibody");
            case "中国新闻网" -> node.hasClass("content_maincontent_content");
            case "中国投资者网" -> node.hasClass("TRS_UEDITOR") || node.hasClass("TRS_Editor") || node.hasClass("content_style");
            default -> false;
        };
        if (match) return node;
        for (Object child : node.children) if (child instanceof Node element) {
            Node found = find(element, source); if (found != null) return found;
        }
        return null;
    }

    private static void walk(Node node, URI base, List<Block> blocks, StringBuilder text, boolean[] unsupported) {
        if (blocks.size() >= 800) throw new IllegalStateException("文章过长，暂不支持站内阅读");
        if (Set.of("iframe", "video", "object", "embed").contains(node.tag)) unsupported[0] = true;
        if (SKIP.contains(node.tag) || NOISE.matcher(node.css + " " + node.id).find()
                || (node.css + " " + node.id).toLowerCase(Locale.ROOT).contains("appendqr")
                || node.attrs.containsKey("hidden") || node.attrs.getOrDefault("style", "").replace(" ", "").contains("display:none")) return;
        if (node.tag.equals("img")) {
            flush(blocks, text, "paragraph");
            String url = imageUrl(base, node.attrs.getOrDefault("data-src", node.attrs.getOrDefault("src", "")));
            if (url != null && !url.contains("/ad2008/")) blocks.add(new Block("image", node.attrs.getOrDefault("alt", ""), url));
            return;
        }
        boolean boundary = BLOCK.contains(node.tag) || node.tag.equals("br");
        if (boundary) flush(blocks, text, "paragraph");
        for (Object child : node.children) {
            if (child instanceof Node element) walk(element, base, blocks, text, unsupported);
            else text.append(child);
        }
        if (boundary) flush(blocks, text, node.tag.matches("h[1-4]") ? "heading" : "paragraph");
    }

    private static void flush(List<Block> blocks, StringBuilder text, String type) {
        String value = text.toString().replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        text.setLength(0);
        if (!value.isEmpty() && !value.startsWith("更多精彩内容请进入") && !value.startsWith("海量资讯、精准解读"))
            blocks.add(new Block(type, value, null));
    }

    static String imageUrl(URI base, String src) {
        try {
            URI url = base.resolve(src.strip());
            if (url.getScheme().equals("http")) url = URI.create("https:" + url.toString().substring(5));
            String value = url.toString();
            for (String domain : List.of("chinanews.com.cn", "chinanews.com", "sinaimg.cn", "sina.com.cn", "investor.org.cn")) {
                if (FinanceNewsService.safeUrl(value, domain) && url.getScheme().equals("https")) return value;
            }
        } catch (RuntimeException ignored) {}
        return null;
    }
}
