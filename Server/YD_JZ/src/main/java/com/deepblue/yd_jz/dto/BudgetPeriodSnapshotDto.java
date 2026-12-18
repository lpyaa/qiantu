package com.deepblue.yd_jz.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class BudgetPeriodSnapshotDto {
    private Long id;
    private String cycleStart;
    private String cycleEnd;
    private BigDecimal budget;
    private Boolean configured;
    private Integer startDay;
}
