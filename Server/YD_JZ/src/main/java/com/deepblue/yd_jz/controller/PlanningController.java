package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.BaseDto;
import com.deepblue.yd_jz.service.PlanningService;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/planning")
public class PlanningController {
    private final PlanningService service;
    public PlanningController(PlanningService service){ this.service=service; }
    private <T> BaseDto<T> ok(T value){ BaseDto<T> result=BaseDto.setSuccessBean(); result.setData(value); return result; }
    @GetMapping public BaseDto<List<PlanningService.Document>> list(@RequestParam(defaultValue="false") boolean extended){ return ok(service.list(extended)); }
    @PostMapping("/deposit") public BaseDto<Long> deposit(@RequestBody PlanningService.Deposit dto) throws Exception {return ok(service.deposit(dto));}
    @PutMapping("/report") public BaseDto<Long> report(@RequestBody PlanningService.Report dto) throws Exception {return ok(service.archive(dto));}
    @PutMapping("/goals") public BaseDto<Long> goals(@RequestBody PlanningService.GoalList list) throws Exception {return ok(service.goals(list));}
    @PutMapping("/month") public BaseDto<Long> plan(@RequestBody PlanningService.Plan plan) throws Exception {return ok(service.plan(plan));}
    @PostMapping("/purchase") public BaseDto<Integer> purchase(@RequestBody PlanningService.Purchase item) throws Exception {return ok(service.purchase(item));}
}
