package com.deepblue.yd_jz.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class BudgetCategoryDto {
    private Integer typeId;
    private String typeName;
    private BigDecimal amount;
    private BigDecimal spent;
    private BigDecimal remaining;
    private BigDecimal usedPercent;
    private String status;
}
