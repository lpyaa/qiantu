package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dto.DecisionDto;
import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.exception.ErrorCode;
import java.math.BigDecimal;
import java.util.*;

public final class DecisionRules {
    public static final Set<String> TAGS = Set.of("综合", "生活", "食物", "穿搭", "美妆", "数码", "追星", "二次元", "游戏", "艺术", "旅行", "运动", "宠物", "学习", "职场", "情感", "家居", "母婴");
    private DecisionRules() {}
    public static void require(boolean condition, String message) {
        if (!condition) throw new BusinessException(ErrorCode.PARAM_INVALID, message);
    }
    public static boolean closed(DecisionDto p, long now) {
        return !p.draft && (now >= p.deadline || ("SINGLE".equals(p.rule) && !p.responses.isEmpty()) || ("QUOTA".equals(p.rule) && p.responses.size() >= p.quota));
    }
    public static String result(DecisionDto p, long now) {
        if (p.draft) return "草稿";
        if (!closed(p, now)) return "进行中";
        if (p.responses.isEmpty()) return "无人参与";
        Map<String, Long> counts = new HashMap<>();
        p.responses.forEach(r -> counts.merge(r.choice, 1L, Long::sum));
        long max = Collections.max(counts.values());
        List<String> winners = counts.entrySet().stream().filter(e -> e.getValue() == max).map(Map.Entry::getKey).toList();
        if (winners.size() > 1) return "平票";
        String winner = winners.get(0);
        return "APPROVAL".equals(p.type) ? ("YES".equals(winner) ? "已通过" : "已驳回") : "票选：" + p.options.get(Integer.parseInt(winner)).label;
    }
    public static void validate(DecisionDto p) {
        require(p != null, "内容不能为空");
        require(Set.of("APPROVAL", "POLL").contains(Objects.toString(p.type, "")), "参与方式无效");
        require(Set.of("SINGLE", "TIME", "QUOTA").contains(Objects.toString(p.rule, "")), "结束规则无效");
        require(!"POLL".equals(p.type) || !"SINGLE".equals(p.rule), "投票请选择限时或定额人数");
        require(Set.of(2, 6, 24, 72, 168).contains(p.hours), "截止时间无效");
        require(Set.of(3, 5, 10, 20, 50).contains(p.quota), "参与人数无效");
        require(Set.of("CNY", "USD", "EUR").contains(Objects.toString(p.currency, "")), "货币无效");
        require(p.title != null && p.title.length() <= 80 && p.reason != null && p.reason.length() <= 500 && p.item != null && p.item.length() <= 80 && p.alternative != null && p.alternative.length() <= 300, "内容长度超出限制");
        require(p.tags != null && p.tags.size() <= 3 && new HashSet<>(p.tags).size() == p.tags.size() && p.tags.stream().allMatch(t -> t != null && TAGS.contains(t)), "请选择最多三个有效标签");
        require(p.images != null && p.images.size() <= 4 && p.images.stream().allMatch(s -> s != null && s.matches("[A-Za-z0-9_.-]{1,150}")), "图片信息无效");
        require(p.options != null && p.options.size() <= 6 && p.options.stream().allMatch(o -> o != null && o.label != null && o.label.length() <= 80 && validPrice(o.price)), "投票选项无效");
        require(validPrice(p.price), "价格须为不超过一亿元的非负金额，最多两位小数");
        if (p.draft) return;
        require(!p.title.isBlank() && !p.reason.isBlank() && !p.tags.isEmpty(), "请填写主题、理由或纠结点，并选择标签");
        if ("APPROVAL".equals(p.type)) require(!p.item.isBlank() && p.price != null && p.price.signum() > 0, "请填写物品和大于零的价格");
        else require(p.options.size() >= 2 && p.options.stream().allMatch(o -> !o.label.isBlank()) && p.options.stream().map(o -> o.label.trim()).distinct().count() == p.options.size(), "请填写至少两个不同的选项");
    }
    private static boolean validPrice(BigDecimal n) { return n == null || (n.signum() >= 0 && n.compareTo(new BigDecimal("100000000")) <= 0 && n.stripTrailingZeros().scale() <= 2); }
    public static void canRespond(DecisionDto p, String member, String choice, long now) {
        require(!p.draft && !closed(p, now), "该决策已结束或尚未发布");
        require(!member.equals(p.owner), "不能处理自己发起的决策");
        require(p.responses.stream().noneMatch(r -> member.equals(r.member)), "你已经参与过该决策");
        if ("APPROVAL".equals(p.type)) require("YES".equals(choice) || "NO".equals(choice), "请选择通过或驳回");
        else require(choice != null && choice.matches("[0-5]") && Integer.parseInt(choice) < p.options.size(), "选项无效");
    }
}
