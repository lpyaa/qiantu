package com.deepblue.yd_jz.service;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class FinanceNewsServiceTest {
    private final FinanceNewsService service = new FinanceNewsService();

    @Test void rssReadsChineseAndStripsMarkup() throws Exception {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <rss><channel><item><title>理财知识 &amp; 热点</title>
                <link>https://www.chinanews.com.cn/cj/example.shtml</link>
                <description><![CDATA[<p>新闻摘要</p>]]></description>
                <pubDate>Thu, 10 Dec 2026 12:00:00 +0800</pubDate></item></channel></rss>
                """;
        var articles = service.parseRss(xml.getBytes(StandardCharsets.UTF_8));
        assertEquals(1, articles.size());
        assertEquals("理财知识 & 热点", articles.get(0).title());
        assertEquals("新闻摘要", articles.get(0).summary());
        assertEquals(Instant.parse("2026-12-10T04:00:00Z"), articles.get(0).publishedAt());
    }

    @Test void rssRejectsExternalEntities() {
        String xml = "<!DOCTYPE rss [<!ENTITY xxe SYSTEM 'file:///etc/passwd'>]><rss><item><title>&xxe;</title></item></rss>";
        assertThrows(Exception.class, () -> service.parseRss(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test void sinaFiltersUnsafeLinksAndToleratesUnknownDates() throws Exception {
        String json = """
                {"result":{"status":{"code":0},"data":[
                {"title":"正常文章","url":"https://finance.sina.com.cn/a.shtml","ctime":"1796875200","intro":"<b>摘要</b>"},
                {"title":"恶意跳转","url":"javascript:alert(1)"},
                {"title":"伪造域名","url":"https://sina.com.cn.evil.test/a"},
                {"title":"日期缺失","url":"https://finance.sina.com.cn/b.shtml"}]}}
                """;
        var articles = service.parseSina(json.getBytes(StandardCharsets.UTF_8));
        assertEquals(2, articles.size());
        assertEquals("摘要", articles.get(0).summary());
        assertNotNull(articles.get(0).publishedAt());
        assertNull(articles.get(1).publishedAt());
        assertNotEquals(articles.get(0).id(), articles.get(1).id());
    }

    @Test void validatesDomainBoundariesAndCredentials() {
        assertTrue(FinanceNewsService.safeUrl("https://finance.sina.com.cn/a", "sina.com.cn"));
        assertFalse(FinanceNewsService.safeUrl("https://sina.com.cn@evil.test/a", "sina.com.cn"));
        assertFalse(FinanceNewsService.safeUrl("https://evil@sina.com.cn/a", "sina.com.cn"));
        assertFalse(FinanceNewsService.safeUrl("https://evilsina.com.cn/a", "sina.com.cn"));
        assertFalse(FinanceNewsService.safeUrl("https://sina.com.cn:8080/a", "sina.com.cn"));
    }

    @Test void malformedFeedsDoNotBecomeEmptySuccesses() {
        assertThrows(Exception.class, () -> service.parseSina("not json".getBytes(StandardCharsets.UTF_8)));
        assertThrows(Exception.class, () -> service.parseSina("{\"result\":{\"status\":{\"code\":1}}}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test void cachesSuccessAndRetainsOldArticlesOnSourceFailure() {
        MutableClock clock = new MutableClock();
        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean fail = new AtomicBoolean();
        FinanceNewsService cached = new FinanceNewsService(clock, uri -> {
            calls.incrementAndGet();
            if (fail.get()) throw new IllegalStateException("offline");
            if (uri.getHost().contains("investor")) return "<a href='./202610/t1.shtml' class='reading_list_top'><div class='title'>基金知识</div><span class='date'>2026-10-26</span></a>".getBytes(StandardCharsets.UTF_8);
            return uri.getHost().contains("sina")
                    ? "{\"result\":{\"status\":{\"code\":0},\"data\":[{\"title\":\"Sina\",\"url\":\"https://finance.sina.com.cn/a\"}]}}".getBytes(StandardCharsets.UTF_8)
                    : "<rss><item><title>中新</title><link>https://www.chinanews.com.cn/a</link></item></rss>".getBytes(StandardCharsets.UTF_8);
        });
        var first = cached.getNews();
        assertEquals(2, first.articles().size());
        assertEquals(1, first.knowledgeArticles().size());
        assertTrue(first.sources().stream().allMatch(s -> s.status().equals("ok")));
        assertSame(first, cached.getNews());
        assertEquals(3, calls.get());
        clock.now = clock.now.plusSeconds(600);
        fail.set(true);
        var stale = cached.getNews();
        assertEquals(first.articles(), stale.articles());
        assertEquals(first.knowledgeArticles(), stale.knowledgeArticles());
        assertTrue(stale.sources().stream().allMatch(s -> s.status().equals("stale")));
        assertEquals(first.sources().get(0).updatedAt(), stale.sources().get(0).updatedAt());
        assertSame(stale, cached.getNews());
        assertEquals(6, calls.get());
        clock.now = clock.now.plusSeconds(60);
        fail.set(false);
        assertTrue(cached.getNews().sources().stream().allMatch(s -> s.status().equals("ok")));
        assertEquals(9, calls.get());
    }

    @Test void totalFailureIsExplicitAndDoesNotInventArticles() {
        FinanceNewsService offline = new FinanceNewsService(new MutableClock(), uri -> { throw new IllegalStateException("offline"); });
        var feed = offline.getNews();
        assertTrue(feed.articles().isEmpty());
        assertTrue(feed.sources().stream().allMatch(s -> s.status().equals("unavailable") && s.updatedAt() == null));
    }

    @Test void knowledgeResolvesRelativeLinksAndIgnoresOffsiteUrls() {
        String html = """
                <a href='./202610/t20261026_1.shtml' class="reading_list_top">
                <div class="title">基金知识：<b>货币基金</b></div><span class="date">2026-10-26</span></a>
                <a href='https://evil.test/a' class="reading_list_top"><div class="title">不可信内容</div></a>
                <a href='javascript:alert(1)' class="reading_list_top"><div class="title">脚本链接</div></a>
                """;
        var articles = service.parseKnowledge(html.getBytes(StandardCharsets.UTF_8));
        assertEquals(1, articles.size());
        assertEquals("基金知识： 货币基金", articles.get(0).title());
        assertEquals("https://www.investor.org.cn/xxzx/tzzkt/jj/jczs/202610/t20261026_1.shtml", articles.get(0).url());
        assertEquals(Instant.parse("2026-10-25T16:00:00Z"), articles.get(0).publishedAt());
    }

    private static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-10T00:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
    }
}
