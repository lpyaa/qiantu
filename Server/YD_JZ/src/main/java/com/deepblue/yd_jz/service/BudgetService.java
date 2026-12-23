package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dao.jpa.TypeRepository;
import com.deepblue.yd_jz.dto.*;
import com.deepblue.yd_jz.entity.Type;
import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class BudgetService {
    private static final String DOMAIN = "budget";
    private static final String AMOUNT = "amount";
    private static final String START_DAY = "start_day";
    private static final String CONFIGURED = "configured";
    private static final String CATEGORY_INDEPENDENT = "category_independent";

    @Autowired private AppConfigService config;
    @Autowired private ScreenService screen;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TypeRepository typeRepository;

    public BudgetConfigDto getConfig() {
        BudgetConfigDto dto = new BudgetConfigDto();
        String amountText = config.getValue(DOMAIN, AMOUNT);
        dto.setAmount(money(amountText));
        dto.setConfigured(bool(config.getValue(DOMAIN, CONFIGURED), amountText != null));
        try { dto.setStartDay(Integer.parseInt(config.getValue(DOMAIN, START_DAY))); }
        catch (Exception e) { dto.setStartDay(1); }
        dto.setCategoryIndependent(bool(config.getValue(DOMAIN, CATEGORY_INDEPENDENT), false));
        return dto;
    }

    @Transactional(rollbackFor = Exception.class)
    public BudgetConfigDto update(BudgetConfigDto dto) {
        if (dto == null || dto.getAmount() == null || dto.getAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "预算金额不能为负数");
        }
        int day = dto.getStartDay() == null ? 1 : dto.getStartDay();
        if (day < 1 || day > 28) throw new BusinessException(ErrorCode.PARAM_INVALID, "周期起始日必须为 1~28 日");
        boolean configured = dto.getConfigured() == null || dto.getConfigured();
        boolean independent = Boolean.TRUE.equals(dto.getCategoryIndependent());
        BigDecimal amount = dto.getAmount().setScale(2, RoundingMode.HALF_UP);
        config.setValue(DOMAIN, AMOUNT, amount.toPlainString());
        config.setValue(DOMAIN, START_DAY, String.valueOf(day));
        config.setValue(DOMAIN, CONFIGURED, String.valueOf(configured));
        config.setValue(DOMAIN, CATEGORY_INDEPENDENT, String.valueOf(independent));
        DateRange range = budgetRange(LocalDate.now(), day);
        long periodId = upsertSnapshot(range, amount, configured, day);
        refreshCategorySnapshot(periodId);
        return getConfig();
    }

    @Transactional(rollbackFor = Exception.class)
    public BudgetSettingsDto updateSettings(BudgetSettingsDto settings) {
        if (settings == null || settings.getConfig() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "预算设置不能为空");
        }
        BudgetConfigDto incoming = settings.getConfig();
        List<BudgetCategoryDto> categories = settings.getCategories() == null ? List.of() : settings.getCategories();
        if (incoming.getAmount() == null || incoming.getAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "预算金额不能为负数");
        }
        validateCategoryTotal(incoming.getAmount(), Boolean.TRUE.equals(incoming.getCategoryIndependent()), categories);
        BudgetSettingsDto result = new BudgetSettingsDto();
        result.setConfig(update(incoming));
        result.setCategories(updateCategories(categories));
        return result;
    }

    public BudgetSummaryDto summary() { return summary("BUDGET", null); }

    @Transactional(rollbackFor = Exception.class)
    public BudgetSummaryDto summary(String modeText, String dateText) {
        BudgetConfigDto cfg = getConfig();
        LocalDate anchor = parseDate(dateText, LocalDate.now());
        String mode = "CALENDAR".equalsIgnoreCase(modeText) ? "CALENDAR" : "BUDGET";
        DateRange range = "CALENDAR".equals(mode)
                ? new DateRange(anchor.withDayOfMonth(1), anchor.withDayOfMonth(anchor.lengthOfMonth()))
                : budgetRange(anchor, cfg.getStartDay());

        long periodId = 0L;
        BigDecimal budget = cfg.getAmount();
        boolean configured = Boolean.TRUE.equals(cfg.getConfigured());
        int startDay = cfg.getStartDay();
        if ("BUDGET".equals(mode)) {
            Map<String, Object> snapshot = findSnapshot(range);
            if (snapshot == null) periodId = createSnapshot(range, budget, configured, startDay);
            else {
                periodId = ((Number) snapshot.get("id")).longValue();
                budget = money(snapshot.get("budget_amount"));
                configured = truthy(snapshot.get("configured"));
                startDay = number(snapshot.get("start_day"));
            }
        }

        FlowListDto flows = flows(range);
        BigDecimal spent = money(flows.getTotalOut());
        BigDecimal remaining = budget.subtract(spent);
        BigDecimal planned = plannedTotal(range);
        BigDecimal projectedRemaining = remaining.subtract(planned);
        LocalDate today = LocalDate.now();
        int days = today.isAfter(range.end()) ? 0 : (int) ChronoUnit.DAYS.between(today.isBefore(range.start()) ? range.start() : today, range.end()) + 1;
        BigDecimal daily = !configured || days == 0 ? BigDecimal.ZERO
                : projectedRemaining.max(BigDecimal.ZERO).divide(BigDecimal.valueOf(days), 2, RoundingMode.DOWN);

        BudgetSummaryDto out = new BudgetSummaryDto();
        out.setBudget(budget.setScale(2, RoundingMode.HALF_UP)); out.setSpent(spent.setScale(2, RoundingMode.HALF_UP));
        out.setRemaining(remaining.setScale(2, RoundingMode.HALF_UP)); out.setPlanned(planned.setScale(2, RoundingMode.HALF_UP));
        out.setProjectedRemaining(projectedRemaining.setScale(2, RoundingMode.HALF_UP)); out.setDailyAvailable(daily);
        out.setRemainingDays(days); out.setCycleStart(range.start().toString()); out.setCycleEnd(range.end().toString());
        out.setStartDay(startDay); out.setConfigured(configured); out.setMode(mode);
        out.setCategories(categorySummaries(periodId, mode, flows));
        return out;
    }

    public List<BudgetTrendPointDto> trend(String startText, String endText) {
        BudgetSummaryDto current = summary();
        LocalDate start = parseDate(startText, LocalDate.parse(current.getCycleStart()));
        LocalDate end = parseDate(endText, LocalDate.parse(current.getCycleEnd()));
        if (end.isBefore(start)) throw new BusinessException(ErrorCode.PARAM_INVALID, "统计结束日期不能早于开始日期");
        FlowListDto flows = flows(new DateRange(start, end));
        Map<String, BigDecimal> byDay = new HashMap<>();
        if (flows.getFlows() != null) for (FlowListDto.FlowListSingleDto flow : flows.getFlows()) {
            byDay.merge(flow.getFDate(), money(flow.getMoney()), BigDecimal::add);
        }
        long totalDays = ChronoUnit.DAYS.between(start, end) + 1;
        BigDecimal dailyBudget = totalDays > 0 && Boolean.TRUE.equals(current.getConfigured())
                ? current.getBudget().divide(BigDecimal.valueOf(totalDays), 2, RoundingMode.DOWN) : BigDecimal.ZERO;
        List<BudgetTrendPointDto> result = new ArrayList<>();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            BudgetTrendPointDto point = new BudgetTrendPointDto();
            point.setDate(date.toString()); point.setSpent(byDay.getOrDefault(date.toString(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
            point.setDailyBudget(dailyBudget); result.add(point);
        }
        return result;
    }

    public List<BudgetCategoryDto> getCategoryConfigs() {
        return jdbc.query("SELECT c.type_id,t.t_name,c.amount FROM budget_category_config c JOIN type t ON t.id=c.type_id ORDER BY c.id", this::mapCategory);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<BudgetCategoryDto> updateCategories(List<BudgetCategoryDto> categories) {
        List<BudgetCategoryDto> clean = categories == null ? List.of() : categories;
        Set<Integer> seen = new HashSet<>();
        for (BudgetCategoryDto item : clean) {
            if (item.getTypeId() == null || item.getAmount() == null || item.getAmount().compareTo(BigDecimal.ZERO) < 0 || !seen.add(item.getTypeId())) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "分类预算参数无效或分类重复");
            }
            Type type = typeRepository.findById(item.getTypeId()).orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "预算分类不存在"));
            if (!isExpenseType(type)) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "分类预算只能选择支出分类");
            }
        }
        BudgetConfigDto cfg = getConfig();
        validateCategoryTotal(cfg.getAmount(), Boolean.TRUE.equals(cfg.getCategoryIndependent()), clean);
        jdbc.update("DELETE FROM budget_category_config");
        for (BudgetCategoryDto item : clean) {
            jdbc.update("INSERT INTO budget_category_config(type_id,amount,updated_at) VALUES(?,?,NOW())",
                    item.getTypeId(), item.getAmount().setScale(2, RoundingMode.HALF_UP));
        }
        DateRange range = budgetRange(LocalDate.now(), cfg.getStartDay());
        long periodId = upsertSnapshot(range, cfg.getAmount(), Boolean.TRUE.equals(cfg.getConfigured()), cfg.getStartDay());
        refreshCategorySnapshot(periodId);
        return getCategoryConfigs();
    }

    public List<BudgetPlannedExpenseDto> getPlans(String startText, String endText) {
        BudgetSummaryDto current = summary();
        LocalDate start = parseDate(startText, LocalDate.parse(current.getCycleStart()));
        LocalDate end = parseDate(endText, LocalDate.parse(current.getCycleEnd()));
        return jdbc.query("SELECT id,name,amount,due_date,completed,flow_id FROM budget_planned_expense WHERE due_date BETWEEN ? AND ? ORDER BY due_date,id",
                (rs, rowNum) -> {
                    BudgetPlannedExpenseDto dto = new BudgetPlannedExpenseDto();
                    dto.setId(rs.getLong("id")); dto.setFlowId(rs.getObject("flow_id", Integer.class)); dto.setName(rs.getString("name")); dto.setAmount(rs.getBigDecimal("amount"));
                    dto.setDueDate(rs.getDate("due_date").toLocalDate().toString()); dto.setCompleted(rs.getBoolean("completed")); return dto;
                }, Date.valueOf(start), Date.valueOf(end));
    }

    @Transactional(rollbackFor = Exception.class)
    public BudgetPlannedExpenseDto savePlan(BudgetPlannedExpenseDto dto) {
        if (dto == null || dto.getName() == null || dto.getName().isBlank() || dto.getAmount() == null || dto.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "计划支出名称和正数金额不能为空");
        }
        LocalDate dueDate = parseDate(dto.getDueDate(), null);
        boolean completed = Boolean.TRUE.equals(dto.getCompleted());
        if (dto.getId() == null) {
            jdbc.update("INSERT INTO budget_planned_expense(name,amount,due_date,completed,created_at) VALUES(?,?,?,?,NOW())",
                    dto.getName().trim(), dto.getAmount().setScale(2, RoundingMode.HALF_UP), Date.valueOf(dueDate), completed);
            dto.setId(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
        } else {
            int changed = jdbc.update("UPDATE budget_planned_expense SET name=?,amount=?,due_date=?,completed=? WHERE id=? AND flow_id IS NULL",
                    dto.getName().trim(), dto.getAmount().setScale(2, RoundingMode.HALF_UP), Date.valueOf(dueDate), completed, dto.getId());
            if (changed == 0) throw new BusinessException(ErrorCode.PARAM_INVALID, "计划不存在或已关联流水，请刷新");
        }
        dto.setName(dto.getName().trim()); dto.setAmount(dto.getAmount().setScale(2, RoundingMode.HALF_UP)); dto.setDueDate(dueDate.toString()); dto.setCompleted(completed);
        return dto;
    }

    public record Installments(String name, BigDecimal total, LocalDate firstDate, int months) {}

    /** 一次确认写入全部待付。按首期日逐月推算，短月取月末，余下的分依次补到前几期。 */
    @Transactional(rollbackFor = Exception.class)
    public void saveInstallments(Installments request) {
        if (request == null || request.name() == null || request.name().isBlank() || request.name().length() > 40
                || request.months() < 2 || request.months() > 120 || request.firstDate() == null
                || request.firstDate().isBefore(LocalDate.now()) || request.firstDate().isAfter(LocalDate.now().plusMonths(1))
                || request.total() == null || request.total().scale() > 2
                || request.total().compareTo(BigDecimal.valueOf(request.months(), 2)) < 0
                || request.total().compareTo(new BigDecimal("200000000000")) >= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请核对分期名称、首期日期、期数和含费总额");
        }
        String name = request.name().trim();
        int months = request.months();
        long cents = request.total().movePointRight(2).longValueExact();
        var first = Date.valueOf(request.firstDate());
        var existing = jdbc.queryForList("SELECT id FROM budget_planned_expense WHERE due_date=? AND name=? FOR UPDATE",
                Long.class, first, name + "（1/" + months + "期）");
        if (!existing.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "已有同名同日的分期计划，请勿重复添加");
        }
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < months; i++) {
            String title = name + "（" + (i + 1) + "/" + months + "期）";
            long amount = cents / months + (i < cents % months ? 1 : 0);
            rows.add(new Object[]{title, BigDecimal.valueOf(amount, 2), Date.valueOf(request.firstDate().plusMonths(i))});
        }
        jdbc.batchUpdate("INSERT INTO budget_planned_expense(name,amount,due_date,completed,created_at) VALUES(?,?,?,FALSE,NOW())", rows);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deletePlan(long id) {
        if (jdbc.update("DELETE FROM budget_planned_expense WHERE id=? AND flow_id IS NULL", id) == 0) throw new BusinessException(ErrorCode.PARAM_INVALID, "计划不存在或已关联流水，请刷新");
    }

    public List<BudgetPeriodSnapshotDto> history(int limit) {
        int safeLimit = Math.max(1, Math.min(36, limit));
        return jdbc.query("SELECT id,cycle_start,cycle_end,budget_amount,configured,start_day FROM budget_period_snapshot ORDER BY cycle_start DESC LIMIT " + safeLimit,
                (rs, rowNum) -> {
                    BudgetPeriodSnapshotDto dto = new BudgetPeriodSnapshotDto();
                    dto.setId(rs.getLong("id")); dto.setCycleStart(rs.getDate("cycle_start").toLocalDate().toString());
                    dto.setCycleEnd(rs.getDate("cycle_end").toLocalDate().toString()); dto.setBudget(rs.getBigDecimal("budget_amount"));
                    dto.setConfigured(rs.getBoolean("configured")); dto.setStartDay(rs.getInt("start_day")); return dto;
                });
    }

    /** 规则计算后的只读洞察，模型只负责解释。 */
    public BudgetInsightDto insights() {
        BudgetSummaryDto current = summary();
        LocalDate start = LocalDate.parse(current.getCycleStart()); LocalDate end = LocalDate.parse(current.getCycleEnd()); LocalDate today = LocalDate.now();
        LocalDate observedEnd = today.isBefore(start) ? start.minusDays(1) : (today.isAfter(end) ? end : today);
        FlowListDto currentFlows = flows(new DateRange(start, end));
        BigDecimal previousSpent = money(flows(new DateRange(start.minusMonths(1), start.minusDays(1))).getTotalOut());
        long observedDays = observedEnd.isBefore(start) ? 0 : ChronoUnit.DAYS.between(start, observedEnd) + 1;
        long remainingDays = end.isAfter(observedEnd) ? ChronoUnit.DAYS.between(observedEnd, end) : 0;
        BigDecimal dailyAverage = observedDays == 0 ? BigDecimal.ZERO : current.getSpent().divide(BigDecimal.valueOf(observedDays), 2, RoundingMode.HALF_UP);
        BigDecimal forecast = current.getSpent().add(dailyAverage.multiply(BigDecimal.valueOf(remainingDays))).add(current.getPlanned());
        BudgetInsightDto out = new BudgetInsightDto();
        out.setCycleStart(start.toString()); out.setCycleEnd(end.toString()); out.setBudget(current.getBudget()); out.setSpent(current.getSpent());
        out.setRemaining(current.getProjectedRemaining()); out.setDailyAverage(dailyAverage); out.setForecast(forecast); out.setPreviousSpent(previousSpent);
        out.setOverBudget(Boolean.TRUE.equals(current.getConfigured()) && forecast.compareTo(current.getBudget()) > 0);
        if (previousSpent.signum() > 0) out.setMonthOverMonthRate(current.getSpent().subtract(previousSpent).divide(previousSpent, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)));

        Map<String, BigDecimal> categories = new HashMap<>();
        BigDecimal anomalyThreshold = dailyAverage.multiply(BigDecimal.valueOf(2.5)).max(BigDecimal.valueOf(500)); int anomalyCount = 0;
        if (currentFlows.getFlows() != null) for (FlowListDto.FlowListSingleDto flow : currentFlows.getFlows()) {
            if (flow.getHandle() != 1) continue;
            BigDecimal amount = money(flow.getMoney()); String category = flow.getTName() == null || flow.getTName().isBlank() ? "未分类" : flow.getTName();
            categories.merge(category, amount, BigDecimal::add); if (amount.compareTo(anomalyThreshold) >= 0) anomalyCount++;
        }
        out.setAnomalyCount(anomalyCount); BigDecimal total = current.getSpent();
        categories.entrySet().stream().sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed()).limit(5).forEach(entry -> {
            BudgetInsightDto.CategoryInsight category = new BudgetInsightDto.CategoryInsight(); category.setName(entry.getKey()); category.setAmount(entry.getValue());
            category.setShare(total.signum() == 0 ? BigDecimal.ZERO : entry.getValue().divide(total, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100))); out.getCategories().add(category);
        });
        if (out.isOverBudget()) out.getInsights().add(new BudgetInsightDto.InsightItem("BUDGET", "预计本周期可能超预算",
                "已将当前支出节奏和计划支出纳入预测，周期结束预计支出 " + forecast.setScale(2, RoundingMode.HALF_UP) + " 元。", "HIGH", "预算 " + current.getBudget() + " 元"));
        if (out.getMonthOverMonthRate().compareTo(BigDecimal.valueOf(10)) >= 0) out.getInsights().add(new BudgetInsightDto.InsightItem("TREND", "支出较上周期上升",
                "当前周期支出较上周期增加约 " + out.getMonthOverMonthRate().setScale(1, RoundingMode.HALF_UP) + "%。", "MEDIUM", "上周期 " + previousSpent + " 元"));
        if (anomalyCount > 0) out.getInsights().add(new BudgetInsightDto.InsightItem("ANOMALY", "发现大额消费", "有 " + anomalyCount + " 笔消费达到异常提醒阈值。", "MEDIUM", "阈值 " + anomalyThreshold.setScale(2, RoundingMode.HALF_UP) + " 元"));
        if (out.getInsights().isEmpty()) out.getInsights().add(new BudgetInsightDto.InsightItem("POSITIVE", "支出节奏平稳", "当前没有检测到明显的超预算、上升趋势或大额消费风险。", "LOW", "已分析当前预算周期流水"));
        return out;
    }

    private List<BudgetCategoryDto> categorySummaries(long periodId, String mode, FlowListDto flows) {
        String sql = "BUDGET".equals(mode)
                ? "SELECT c.type_id,t.t_name,c.amount FROM budget_period_category c JOIN type t ON t.id=c.type_id WHERE c.period_id=? ORDER BY c.id"
                : "SELECT c.type_id,t.t_name,c.amount FROM budget_category_config c JOIN type t ON t.id=c.type_id ORDER BY c.id";
        List<BudgetCategoryDto> list = "BUDGET".equals(mode) ? jdbc.query(sql, this::mapCategory, periodId) : jdbc.query(sql, this::mapCategory);
        Map<Integer, BigDecimal> spentByType = new HashMap<>(); collectTypeSpending(flows.getTypeList(), spentByType);
        for (BudgetCategoryDto item : list) {
            BigDecimal spent = spentByType.getOrDefault(item.getTypeId(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal remaining = item.getAmount().subtract(spent);
            BigDecimal percent = item.getAmount().signum() == 0 ? (spent.signum() == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(100))
                    : spent.divide(item.getAmount(), 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100));
            item.setSpent(spent); item.setRemaining(remaining); item.setUsedPercent(percent.setScale(1, RoundingMode.HALF_UP));
            item.setStatus(percent.compareTo(BigDecimal.valueOf(100)) >= 0 ? "OVER" : percent.compareTo(BigDecimal.valueOf(80)) >= 0 ? "WARNING" : "NORMAL");
        }
        return list;
    }

    private BudgetCategoryDto mapCategory(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        BudgetCategoryDto dto = new BudgetCategoryDto(); dto.setTypeId(rs.getInt("type_id")); dto.setTypeName(rs.getString("t_name")); dto.setAmount(rs.getBigDecimal("amount")); return dto;
    }

    private void collectTypeSpending(List<FlowListDto.FlowTypeDto> types, Map<Integer, BigDecimal> target) {
        if (types == null) return;
        for (FlowListDto.FlowTypeDto type : types) { target.put(type.getTypeId(), money(type.getMoney())); collectTypeSpending(type.getChildren(), target); }
    }

    private void validateCategoryTotal(BigDecimal total, boolean independent, List<BudgetCategoryDto> categories) {
        if (independent) return;
        BigDecimal sum = categories.stream().map(BudgetCategoryDto::getAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(total) > 0) throw new BusinessException(ErrorCode.PARAM_INVALID, "分类预算合计不能超过总预算，可开启独立分类预算模式");
    }

    private boolean isExpenseType(Type type) {
        Type current = type;
        Set<Integer> visited = new HashSet<>();
        while (current != null && visited.add(current.getId())) {
            if (current.getAction() != null) return current.getAction().getHandle() == 1;
            Integer parentId = current.getParent();
            if (parentId == null || parentId < 0) return false;
            current = typeRepository.findById(parentId).orElse(null);
        }
        return false;
    }

    private FlowListDto flows(DateRange range) {
        ScreenFlowRequestDto req = new ScreenFlowRequestDto(); req.setBudgetOnly(true); req.setChooseHandle(1); req.setAccountId(0);
        req.setStartDate(range.start().toString()); req.setEndDate(range.end().toString()); return screen.getFlowByScreen(req);
    }

    private BigDecimal plannedTotal(DateRange range) {
        BigDecimal value = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM budget_planned_expense WHERE completed=FALSE AND due_date BETWEEN ? AND ?",
                BigDecimal.class, Date.valueOf(range.start()), Date.valueOf(range.end())); return value == null ? BigDecimal.ZERO : value;
    }

    private Map<String, Object> findSnapshot(DateRange range) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id,budget_amount,configured,start_day FROM budget_period_snapshot WHERE cycle_start=? AND cycle_end=?",
                Date.valueOf(range.start()), Date.valueOf(range.end())); return rows.isEmpty() ? null : rows.get(0);
    }

    private long createSnapshot(DateRange range, BigDecimal amount, boolean configured, int startDay) {
        jdbc.update("INSERT INTO budget_period_snapshot(cycle_start,cycle_end,budget_amount,configured,start_day,created_at,updated_at) VALUES(?,?,?,?,?,NOW(),NOW())",
                Date.valueOf(range.start()), Date.valueOf(range.end()), amount, configured, startDay);
        Long id = jdbc.queryForObject("SELECT id FROM budget_period_snapshot WHERE cycle_start=? AND cycle_end=?", Long.class, Date.valueOf(range.start()), Date.valueOf(range.end()));
        refreshCategorySnapshot(id == null ? 0L : id); return id == null ? 0L : id;
    }

    private long upsertSnapshot(DateRange range, BigDecimal amount, boolean configured, int startDay) {
        Map<String, Object> current = findSnapshot(range); if (current == null) return createSnapshot(range, amount, configured, startDay);
        long id = ((Number) current.get("id")).longValue();
        jdbc.update("UPDATE budget_period_snapshot SET budget_amount=?,configured=?,start_day=?,updated_at=NOW() WHERE id=?", amount, configured, startDay, id); return id;
    }

    private void refreshCategorySnapshot(long periodId) {
        if (periodId <= 0) return;
        jdbc.update("DELETE FROM budget_period_category WHERE period_id=?", periodId);
        jdbc.update("INSERT INTO budget_period_category(period_id,type_id,amount) SELECT ?,type_id,amount FROM budget_category_config", periodId);
    }

    private DateRange budgetRange(LocalDate anchor, int day) {
        LocalDate month = anchor.withDayOfMonth(1); LocalDate start = month.withDayOfMonth(Math.min(day, month.lengthOfMonth()));
        if (anchor.isBefore(start)) { month = month.minusMonths(1); start = month.withDayOfMonth(Math.min(day, month.lengthOfMonth())); }
        return new DateRange(start, start.plusMonths(1).minusDays(1));
    }

    private BigDecimal money(Object value) {
        try { return value == null || value.toString().isBlank() ? BigDecimal.ZERO : new BigDecimal(value.toString()); }
        catch (Exception e) { return BigDecimal.ZERO; }
    }
    private boolean bool(String value, boolean fallback) { return value == null ? fallback : Boolean.parseBoolean(value); }
    private boolean truthy(Object value) {
        if (value instanceof Boolean flag) return flag;
        if (value instanceof Number number) return number.intValue() != 0;
        return Boolean.parseBoolean(String.valueOf(value));
    }
    private int number(Object value) { return value instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(value)); }
    private LocalDate parseDate(String text, LocalDate fallback) {
        if (text == null || text.isBlank()) { if (fallback != null) return fallback; throw new BusinessException(ErrorCode.PARAM_INVALID, "日期不能为空"); }
        try { return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE); }
        catch (Exception e) { throw new BusinessException(ErrorCode.PARAM_INVALID, "日期格式必须为 yyyy-MM-dd"); }
    }
    private record DateRange(LocalDate start, LocalDate end) {}
}
