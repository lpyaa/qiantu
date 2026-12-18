package com.deepblue.yd_jz.service;

import org.junit.jupiter.api.Test;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class FinanceArticleExtractorTest {
    private FinanceNewsService.Article article(String source, String url) {
        return new FinanceNewsService.Article("id", "标题", "摘要", source, url, null);
    }

    @Test void retainsParagraphOrderAndDropsScriptsAdsAndPageChrome() {
        String html = """
                <html><body><div>导航广告</div><div id="artibody">
                <h2>小标题</h2><p>第一段<b>加粗</b> &amp; 实体。</p>
                <script>alert('evil')</script><style>.leak{color:red}</style><div class="ad">广告正文</div>
                <div class="appendQr_wrap">APP推广</div><p>更多精彩内容请进入财经频道</p>
                <iframe src="https://evil.test"></iframe><p onclick="attack()">第二段</p>
                </div><footer>推荐内容</footer></body></html>
                """;
        var detail = FinanceArticleExtractor.extract(article("新浪财经", "https://finance.sina.com.cn/a.shtml"), html.getBytes(StandardCharsets.UTF_8), Instant.EPOCH);
        assertEquals(3, detail.blocks().size());
        assertEquals("heading", detail.blocks().get(0).type());
        assertEquals("第一段加粗 & 实体。", detail.blocks().get(1).text());
        assertEquals("第二段", detail.blocks().get(2).text());
        assertTrue(detail.hasUnsupportedMedia());
        assertFalse(detail.toString().contains("evil"));
        assertFalse(detail.toString().contains("广告"));
    }

    @Test void supportsKnowledgeLongImagesWithoutRequiringParagraphText() {
        String html = "<div class='trs_editor_view TRS_UEDITOR'><p><img src='./figure.jpg' onerror='attack()' alt='投教图'></p></div>";
        var detail = FinanceArticleExtractor.extract(article("中国投资者网", "https://www.investor.org.cn/x/article.shtml"), html.getBytes(StandardCharsets.UTF_8), Instant.EPOCH);
        assertEquals(1, detail.blocks().size());
        assertEquals("image", detail.blocks().get(0).type());
        assertEquals("https://www.investor.org.cn/x/figure.jpg", detail.blocks().get(0).imageUrl());
    }

    @Test void handlesLegacyChineseEncodingAndRelativeImages() {
        String html = "<meta charset='gb2312'><div class='content_maincontent_content'><p>中文正文</p><img src='//i2.chinanews.com.cn/a.jpg'></div>";
        var detail = FinanceArticleExtractor.extract(article("中国新闻网", "https://www.chinanews.com.cn/cj/a.shtml"), html.getBytes(Charset.forName("GB18030")), Instant.EPOCH);
        assertEquals("中文正文", detail.blocks().get(0).text());
        assertEquals("https://i2.chinanews.com.cn/a.jpg", detail.blocks().get(1).imageUrl());
    }

    @Test void neverFallsBackToEntirePageOrSummary() {
        assertThrows(IllegalStateException.class, () -> FinanceArticleExtractor.extract(article("新浪财经", "https://finance.sina.com.cn/a"),
                "<html><body>验证访问或付费阅读</body></html>".getBytes(StandardCharsets.UTF_8), Instant.EPOCH));
    }

    @Test void rejectsUnsafeImagesAndAllowsKnownImageCdns() {
        URI base = URI.create("https://finance.sina.com.cn/a");
        assertNull(FinanceArticleExtractor.imageUrl(base, "http://127.0.0.1/secret"));
        assertNull(FinanceArticleExtractor.imageUrl(base, "https://sinaimg.cn.evil.test/a.jpg"));
        assertNull(FinanceArticleExtractor.imageUrl(base, "javascript:alert(1)"));
        assertNull(FinanceArticleExtractor.imageUrl(base, "data:image/svg+xml,malicious"));
        assertEquals("https://n.sinaimg.cn/a.jpg", FinanceArticleExtractor.imageUrl(base, "//n.sinaimg.cn/a.jpg"));
    }

    @Test void fetchesOnlyCatalogArticlesAndCachesFullText() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var service = new FinanceNewsService(java.time.Clock.systemUTC(), uri -> {
            if (uri.getPath().equals("/a.shtml")) { calls.incrementAndGet(); return "<div id='artibody'><p>真实正文</p></div>".getBytes(StandardCharsets.UTF_8); }
            if (uri.getHost().contains("sina")) return "{\"result\":{\"status\":{\"code\":0},\"data\":[{\"title\":\"文章\",\"url\":\"https://finance.sina.com.cn/a.shtml\"}]}}".getBytes(StandardCharsets.UTF_8);
            throw new IllegalStateException("offline");
        });
        var news = service.getNews().articles().get(0);
        var first = service.getArticle(news.id());
        assertEquals("真实正文", first.blocks().get(0).text());
        assertSame(first, service.getArticle(news.id()));
        assertEquals(1, calls.get());
        assertThrows(IllegalArgumentException.class, () -> service.getArticle("http://127.0.0.1/private"));
        assertEquals(1, calls.get());
    }
}
