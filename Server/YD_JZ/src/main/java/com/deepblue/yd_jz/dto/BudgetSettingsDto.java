package com.deepblue.yd_jz.dto;

import lombok.Data;
import java.util.ArrayList;
import java.util.List;

@Data
public class BudgetSettingsDto {
    private BudgetConfigDto config;
    private List<BudgetCategoryDto> categories = new ArrayList<>();
}
