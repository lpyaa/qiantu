package com.deepblue.yd_jz.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class BudgetPlannedExpenseDto {
    private Long id;
    private Integer flowId;
    private String name;
    private BigDecimal amount;
    private String dueDate;
    private Boolean completed;
}
