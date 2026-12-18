package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.BaseDto;
import com.deepblue.yd_jz.dto.DecisionDto;
import com.deepblue.yd_jz.service.DecisionService;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/decision")
public class DecisionController {
    private final DecisionService service;
    public DecisionController(DecisionService service) { this.service = service; }
    private <T> BaseDto<T> ok(T data) { BaseDto<T> r = BaseDto.setSuccessBean(); r.setData(data); return r; }
    @GetMapping("/posts") public BaseDto<List<Map<String,Object>>> list() { return ok(service.list()); }
    @PostMapping("/posts") public BaseDto<Map<String,Object>> create(@RequestBody DecisionDto body) { return ok(service.save(body,null)); }
    @PutMapping("/posts/{id}") public BaseDto<Map<String,Object>> update(@PathVariable String id, @RequestBody DecisionDto body) { return ok(service.save(body,id)); }
    @PostMapping("/posts/{id}/responses") public BaseDto<Map<String,Object>> respond(@PathVariable String id, @RequestBody Map<String,String> body) { return ok(service.respond(id,body.get("choice"),body.getOrDefault("note",""))); }
    @PostMapping("/posts/{id}/comments") public BaseDto<Map<String,Object>> comment(@PathVariable String id, @RequestBody Map<String,String> body) { return ok(service.comment(id,body.get("text"))); }
    @DeleteMapping("/posts/{id}") public BaseDto<Void> delete(@PathVariable String id) { service.delete(id); return ok(null); }
}
