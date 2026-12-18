package com.deepblue.yd_jz.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class BudgetTrendPointDto {
    private String date;
    private BigDecimal spent;
    private BigDecimal dailyBudget;
}
