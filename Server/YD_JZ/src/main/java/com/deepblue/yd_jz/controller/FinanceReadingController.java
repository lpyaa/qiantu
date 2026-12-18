package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.BaseDto;
import com.deepblue.yd_jz.service.FinanceReadingService;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/finance-learning/reading")
public class FinanceReadingController {
    private final FinanceReadingService service;
    public FinanceReadingController(FinanceReadingService service) { this.service=service; }
    private <T> BaseDto<T> ok(T data) { BaseDto<T> result=BaseDto.setSuccessBean();result.setData(data);return result; }
    @GetMapping("/collection") public BaseDto<List<FinanceReadingService.Saved>> collection() { return ok(service.collection()); }
    @GetMapping("/{key}") public BaseDto<FinanceReadingService.State> state(@PathVariable String key) { return ok(service.state(key)); }
    public record FavoriteInput(Boolean favorite) {}
    @PutMapping("/{key}/favorite") public BaseDto<Void> favorite(@PathVariable String key,@RequestBody FavoriteInput body) {
        if (body.favorite()==null) return BaseDto.setErrorBean("请选择收藏状态",40003);
        service.favorite(key,body.favorite());return ok(null);
    }
    @PostMapping("/{key}/notes") public BaseDto<Void> note(@PathVariable String key,@RequestBody FinanceReadingService.NoteInput body) { service.saveNote(key,body,null);return ok(null); }
    @PutMapping("/{key}/notes/{id}") public BaseDto<Void> updateNote(@PathVariable String key,@PathVariable String id,@RequestBody FinanceReadingService.NoteInput body) { service.saveNote(key,body,id);return ok(null); }
    @DeleteMapping("/{key}/notes/{id}") public BaseDto<Void> deleteNote(@PathVariable String key,@PathVariable String id) { service.deleteNote(key,id);return ok(null); }
    @PostMapping("/{key}/comments") public BaseDto<Void> comment(@PathVariable String key,@RequestBody Map<String,String> body) { service.comment(key,body.get("content"));return ok(null); }
    @DeleteMapping("/{key}/comments/{id}") public BaseDto<Void> deleteComment(@PathVariable String key,@PathVariable String id) { service.deleteComment(key,id);return ok(null); }
}
