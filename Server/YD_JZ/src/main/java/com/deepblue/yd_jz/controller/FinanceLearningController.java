package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.BaseDto;
import com.deepblue.yd_jz.service.FinanceNewsService;
import com.deepblue.yd_jz.service.FinanceArticleExtractor;
import org.springframework.http.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/finance-learning")
@Tag(name = "理财学堂")
public class FinanceLearningController {
    private final FinanceNewsService service;
    public FinanceLearningController(FinanceNewsService service) { this.service = service; }

    @GetMapping("/news")
    @Operation(summary = "公开财经资讯聚合，缓存十分钟，失败时保留旧数据")
    public BaseDto<FinanceNewsService.Feed> news() {
        BaseDto<FinanceNewsService.Feed> result = BaseDto.setSuccessBean();
        result.setData(service.getNews());
        return result;
    }

    @GetMapping("/articles/{id}")
    @Operation(summary = "按目录中的文章 ID 获取安全的正文段落与图片")
    public BaseDto<FinanceArticleExtractor.Detail> article(@PathVariable String id) {
        try {
            var result = BaseDto.<FinanceArticleExtractor.Detail>setSuccessBean();
            result.setData(service.getArticle(id));
            return result;
        } catch (IllegalArgumentException ex) {
            return BaseDto.setErrorBean(ex.getMessage(), 404);
        } catch (RuntimeException ex) {
            return BaseDto.setErrorBean("暂时无法加载全文，来源网站可能限制访问或仅提供视频。请稍后重试。", 502);
        }
    }

    @GetMapping("/articles/{id}/images/{index}")
    public ResponseEntity<?> image(@PathVariable String id, @PathVariable int index) {
        try {
            var image = service.getArticleImage(id, index);
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                    .header("X-Content-Type-Options", "nosniff")
                    .cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(10)).cachePrivate())
                    .body(image.bytes());
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(404).body(BaseDto.setErrorBean("图片不存在", 404));
        } catch (RuntimeException ex) {
            return ResponseEntity.status(502).body(BaseDto.setErrorBean("图片暂时无法加载", 502));
        }
    }
}
