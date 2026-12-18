package com.deepblue.yd_jz.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class BudgetConfigDto {
    private BigDecimal amount;
    private Integer startDay;
    private Boolean configured;
    private Boolean categoryIndependent;
}
