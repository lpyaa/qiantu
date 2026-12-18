package com.deepblue.yd_jz.dto;

import lombok.Data;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
public class BudgetSummaryDto {
    private BigDecimal budget;
    private BigDecimal spent;
    private BigDecimal remaining;
    private BigDecimal dailyAvailable;
    private Integer remainingDays;
    private String cycleStart;
    private String cycleEnd;
    private Integer startDay;
    private Boolean configured;
    private String mode;
    private BigDecimal planned;
    private BigDecimal projectedRemaining;
    private List<BudgetCategoryDto> categories = new ArrayList<>();
}
