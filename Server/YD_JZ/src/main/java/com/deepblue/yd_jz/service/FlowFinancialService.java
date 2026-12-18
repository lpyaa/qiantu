package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dto.FlowAddRequestDto;
import com.deepblue.yd_jz.entity.Flow;
import com.deepblue.yd_jz.entity.ScheduledFlowRule;
import com.deepblue.yd_jz.dao.mybatis.FlowDao;
import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.exception.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/** Cash stays on the original bill. Only the budget is amortized. */
@Service
public class FlowFinancialService {
    private static final ObjectMapper JSON = new ObjectMapper();
    @Autowired @Lazy private ScheduledFlowRuleService rules;
    @Autowired private ActionService actions;
    @Autowired private FlowDao dao;

    @Data
    public static class Details {
        private String paidMoney;
        private String discount = "0";
        private String refund = "0";
        private String refundNote = "";
        private int installmentMonths = 1;
        private int cycle = 0;
        private String nextDate = "";
        private String endDate = "";
        private String runTime = "09:00";
        private Integer ruleId;
    }
    public static Details read(String value) {
        if (value == null || value.isBlank()) return new Details();
        try { return JSON.readValue(value, Details.class); }
        catch (Exception e) { throw invalid("账单扩展信息格式错误"); }
    }
    public static String write(Object value) {
        try { return JSON.writeValueAsString(value); }
        catch (Exception e) { throw invalid("无法保存账单扩展信息"); }
    }
    private static BusinessException invalid(String message) { return new BusinessException(ErrorCode.PARAM_INVALID, message); }
    private static BigDecimal amount(String value) {
        try {
            BigDecimal result = new BigDecimal(value == null || value.isBlank() ? "0" : value);
            if (result.signum() < 0 || result.scale() > 2 || result.compareTo(new BigDecimal("999999999.99")) > 0) throw new Exception();
            return result.setScale(2);
        } catch (Exception e) { throw invalid("金额必须为非负数，最多两位小数"); }
    }
    public void prepare(FlowAddRequestDto request, Flow previous) {
        Details old = read(previous == null ? null : previous.getFinancialDetails());
        boolean omitted = request.getFinancialDetails() == null;
        Details d = omitted ? old : read(request.getFinancialDetails());
        // Rule references are server owned; a client cannot edit somebody else's rule.
        d.setRuleId(old.getRuleId());
        if (d.getRuleId() != null && !rules.hasRule(d.getRuleId())) d.setRuleId(null);
        BigDecimal paid = amount(request.getMoney());
        if (omitted && previous != null && old.getPaidMoney() != null
                && request.getMoney().equals(previous.getMoney())) paid = amount(old.getPaidMoney());
        BigDecimal discount = amount(d.getDiscount()), refund = amount(d.getRefund());
        if (refund.compareTo(paid) > 0) throw invalid("退款/返现不能超过实付金额");
        if (d.getInstallmentMonths() < 1 || d.getInstallmentMonths() > 120) throw invalid("分期月数应为1至120个月");
        if (d.getCycle() < 0 || d.getCycle() > 4) throw invalid("自动记账周期无效");
        if (actions.getAction(request.getActionId()).getHandle() != 1
                && (discount.signum() > 0 || refund.signum() > 0 || d.getInstallmentMonths() > 1))
            throw invalid("优惠、退款和分期仅用于支出账单");
        if (d.getRefundNote() != null && d.getRefundNote().length() > 200) throw invalid("退款说明最多200字");
        if (d.getCycle() > 0) {
            try {
                LocalDate next = LocalDate.parse(d.getNextDate());
                // Existing rules may have an old start date; their cursor is maintained by the scheduler.
                if ((old.getRuleId() == null || !Objects.equals(old.getNextDate(), d.getNextDate())) && !next.isAfter(LocalDate.now()))
                    throw invalid("首次自动记账日期须晚于今天");
                LocalTime.parse(d.getRunTime());
                if (d.getEndDate() != null && !d.getEndDate().isBlank() && LocalDate.parse(d.getEndDate()).isBefore(next))
                    throw invalid("结束日期不能早于首次记账日期");
            } catch (BusinessException e) { throw e; }
            catch (Exception e) { throw invalid("请填写正确的自动记账日期与时间"); }
        }
        d.setPaidMoney(paid.toPlainString()); d.setDiscount(discount.toPlainString()); d.setRefund(refund.toPlainString());
        request.setMoney(paid.subtract(refund).toPlainString());
        request.setFinancialDetails(write(d));
    }
    public String paidMoney(Flow flow) {
        String paid = read(flow.getFinancialDetails()).getPaidMoney();
        return paid == null ? flow.getMoney() : paid;
    }
    public void syncRule(Flow flow, FlowAddRequestDto request) {
        Details d = read(flow.getFinancialDetails());
        if (d.getCycle() == 0) {
            if (d.getRuleId() != null && rules.hasRule(d.getRuleId())) { rules.deleteRule(d.getRuleId()); d.setRuleId(null); }
            d.setRuleId(null);
        } else {
            ScheduledFlowRule rule = new ScheduledFlowRule();
            rule.setName("账单 #" + flow.getId() + " 自动记账");
            rule.setMoney(d.getPaidMoney()); rule.setTypeId(flow.getTypeId()); rule.setActionId(flow.getActionId());
            rule.setAccountId(flow.getAccountId()); rule.setAccountToId(flow.getAccountToId());
            rule.setNote(flow.getNote()); rule.setCycleType(d.getCycle());
            LocalDate start = LocalDate.parse(d.getNextDate());
            rule.setCycleDates(switch(d.getCycle()) {
                case 2 -> "[" + start.getDayOfWeek().getValue() + "]";
                case 3 -> "[" + start.getDayOfMonth() + "]";
                case 4 -> "[\"" + start.toString().substring(5) + "\"]";
                default -> null;
            });
            rule.setStartDate(java.sql.Date.valueOf(start)); rule.setRunTime(d.getRunTime());
            rule.setEndDate(d.getEndDate() == null || d.getEndDate().isBlank() ? null : java.sql.Date.valueOf(d.getEndDate()));
            FlowAddRequestDto template = new FlowAddRequestDto();
            org.springframework.beans.BeanUtils.copyProperties(request, template);
            Details future = read(write(d)); future.setRefund("0"); future.setRefundNote(""); future.setCycle(0); future.setRuleId(null);
            template.setFinancialDetails(write(future)); template.setImages(null);
            rule.setFlowTemplate(write(template));
            if (d.getRuleId() == null) d.setRuleId(rules.createRule(rule).getId());
            else rules.updateRule(d.getRuleId(), rule);
        }
        flow.setFinancialDetails(write(d)); dao.updateFlow(flow);
    }
    public void removeRule(Flow flow) {
        Integer ruleId = read(flow.getFinancialDetails()).getRuleId();
        if (ruleId != null && rules.hasRule(ruleId)) rules.deleteRule(ruleId);
    }
    public static FlowAddRequestDto template(String value) {
        if (value == null || value.isBlank()) return new FlowAddRequestDto();
        try { return JSON.readValue(value, FlowAddRequestDto.class); }
        catch (Exception e) { throw invalid("自动记账模板损坏"); }
    }
    /** Expand installments into budget dates, including prior-month purchases, without duplicating cash flows. */
    public static List<Map<String,Object>> budgetRows(List<Map<String,Object>> rows, String from, String to) {
        LocalDate start = LocalDate.parse(from.trim()), end = LocalDate.parse(to.trim());
        List<Map<String,Object>> result = new ArrayList<>();
        for (Map<String,Object> row : rows) {
            Object value = row.get("flowDate");
            LocalDate date = value instanceof java.sql.Date sql ? sql.toLocalDate() :
                    value instanceof Date dt ? dt.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate() : LocalDate.parse(value.toString().substring(0,10));
            Details d = read((String) row.get("financialDetails"));
            int months = Math.max(1, Math.min(120, d.getInstallmentMonths()));
            BigDecimal total = new BigDecimal(row.get("money").toString()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal share = total.divide(BigDecimal.valueOf(months), 2, RoundingMode.DOWN);
            for (int i=0;i<months;i++) {
                LocalDate due = date.plusMonths(i);
                if (due.isBefore(start) || due.isAfter(end)) continue;
                Map<String,Object> copy = new HashMap<>(row);
                copy.put("flowDate", due.toString());
                copy.put("money", (i == months-1 ? total.subtract(share.multiply(BigDecimal.valueOf(months-1))) : share).toPlainString());
                result.add(copy);
            }
        }
        return result;
    }
}
