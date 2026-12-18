package com.deepblue.yd_jz.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 由规则计算产生的财务洞察，LLM 只负责解释，不直接猜测账本数据。 */
@Data
public class BudgetInsightDto {
    private String cycleStart;
    private String cycleEnd;
    private BigDecimal budget = BigDecimal.ZERO;
    private BigDecimal spent = BigDecimal.ZERO;
    private BigDecimal forecast = BigDecimal.ZERO;
    private BigDecimal remaining = BigDecimal.ZERO;
    private BigDecimal dailyAverage = BigDecimal.ZERO;
    private BigDecimal previousSpent = BigDecimal.ZERO;
    private BigDecimal monthOverMonthRate = BigDecimal.ZERO;
    private boolean overBudget;
    private int anomalyCount;
    private List<CategoryInsight> categories = new ArrayList<>();
    private List<InsightItem> insights = new ArrayList<>();

    @Data
    public static class CategoryInsight {
        private String name;
        private BigDecimal amount = BigDecimal.ZERO;
        private BigDecimal share = BigDecimal.ZERO;
    }

    @Data
    public static class InsightItem {
        private String type;
        private String title;
        private String detail;
        private String severity;
        private String evidence;

        public InsightItem() {}
        public InsightItem(String type, String title, String detail, String severity, String evidence) {
            this.type = type; this.title = title; this.detail = detail;
            this.severity = severity; this.evidence = evidence;
        }
    }
}
