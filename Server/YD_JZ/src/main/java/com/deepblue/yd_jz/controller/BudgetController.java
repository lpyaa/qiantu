package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.*;
import com.deepblue.yd_jz.service.BudgetService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/budget")
public class BudgetController {
    @Autowired private BudgetService service;
    @GetMapping("/config") public BaseDto<BudgetConfigDto> getConfig() { BaseDto<BudgetConfigDto> r=BaseDto.setSuccessBean(); r.setData(service.getConfig()); return r; }
    @PutMapping("/config") public BaseDto<BudgetConfigDto> update(@RequestBody BudgetConfigDto dto) { BaseDto<BudgetConfigDto> r=BaseDto.setSuccessBean(); r.setData(service.update(dto)); return r; }
    @GetMapping("/summary") public BaseDto<BudgetSummaryDto> summary(@RequestParam(required = false) String mode, @RequestParam(required = false) String date) { BaseDto<BudgetSummaryDto> r=BaseDto.setSuccessBean(); r.setData(service.summary(mode, date)); return r; }
    @GetMapping("/trend") public BaseDto<java.util.List<BudgetTrendPointDto>> trend(@RequestParam(required = false) String start, @RequestParam(required = false) String end) { BaseDto<java.util.List<BudgetTrendPointDto>> r=BaseDto.setSuccessBean(); r.setData(service.trend(start, end)); return r; }
    @GetMapping("/insights") public BaseDto<BudgetInsightDto> insights() { BaseDto<BudgetInsightDto> r=BaseDto.setSuccessBean(); r.setData(service.insights()); return r; }
    @GetMapping("/categories") public BaseDto<java.util.List<BudgetCategoryDto>> categories() { BaseDto<java.util.List<BudgetCategoryDto>> r=BaseDto.setSuccessBean(); r.setData(service.getCategoryConfigs()); return r; }
    @PutMapping("/categories") public BaseDto<java.util.List<BudgetCategoryDto>> updateCategories(@RequestBody java.util.List<BudgetCategoryDto> dto) { BaseDto<java.util.List<BudgetCategoryDto>> r=BaseDto.setSuccessBean(); r.setData(service.updateCategories(dto)); return r; }
    @PutMapping("/settings") public BaseDto<BudgetSettingsDto> updateSettings(@RequestBody BudgetSettingsDto dto) { BaseDto<BudgetSettingsDto> r=BaseDto.setSuccessBean(); r.setData(service.updateSettings(dto)); return r; }
    @GetMapping("/plans") public BaseDto<java.util.List<BudgetPlannedExpenseDto>> plans(@RequestParam(required = false) String start, @RequestParam(required = false) String end) { BaseDto<java.util.List<BudgetPlannedExpenseDto>> r=BaseDto.setSuccessBean(); r.setData(service.getPlans(start, end)); return r; }
    @PostMapping("/plans") public BaseDto<BudgetPlannedExpenseDto> savePlan(@RequestBody BudgetPlannedExpenseDto dto) { BaseDto<BudgetPlannedExpenseDto> r=BaseDto.setSuccessBean(); r.setData(service.savePlan(dto)); return r; }
    @PostMapping("/plans/installments")
    public BaseDto<Void> saveInstallments(@RequestBody BudgetService.Installments request) {
        service.saveInstallments(request);
        return BaseDto.setSuccessBean();
    }
    @DeleteMapping("/plans/{id}") public BaseDto<Void> deletePlan(@PathVariable long id) { service.deletePlan(id); return BaseDto.setSuccessBean(); }
    @GetMapping("/history") public BaseDto<java.util.List<BudgetPeriodSnapshotDto>> history(@RequestParam(defaultValue = "12") int limit) { BaseDto<java.util.List<BudgetPeriodSnapshotDto>> r=BaseDto.setSuccessBean(); r.setData(service.history(limit)); return r; }
}
