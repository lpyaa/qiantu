package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dto.FlowAddRequestDto;
import com.deepblue.yd_jz.entity.*;
import com.deepblue.yd_jz.dao.mybatis.FlowDao;
import com.deepblue.yd_jz.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlowFinancialServiceTest {
    FlowFinancialService finance(ActionService actions, FlowDao dao, ScheduledFlowRuleService rules) {
        var service=new FlowFinancialService(); when(rules.hasRule(anyInt())).thenReturn(true);
        ReflectionTestUtils.setField(service,"actions",actions); ReflectionTestUtils.setField(service,"dao",dao); ReflectionTestUtils.setField(service,"rules",rules);
        return service;
    }
    FlowAddRequestDto request(String json) {
        var dto=new FlowAddRequestDto(); dto.setMoney("100.00"); dto.setActionId(16); dto.setTypeId(1); dto.setfDate("2026-12-12"); dto.setFinancialDetails(json); return dto;
    }
    ActionService expense() {
        var service=mock(ActionService.class); var action=new Action(); action.setHandle(1); when(service.getAction(16)).thenReturn(action); return service;
    }
    @Test void discountDocumentsOriginalPriceAndRefundChangesOnlyTheNetCash() {
        var service=finance(expense(),mock(FlowDao.class),mock(ScheduledFlowRuleService.class));
        var dto=request("{\"discount\":\"15.00\",\"refund\":\"30.00\",\"installmentMonths\":3}");
        service.prepare(dto,null);
        assertEquals("70.00",dto.getMoney()); var d=FlowFinancialService.read(dto.getFinancialDetails());
        assertEquals("100.00",d.getPaidMoney()); assertEquals("15.00",d.getDiscount()); assertEquals(3,d.getInstallmentMonths());
        var flow=new Flow(); flow.setMoney(dto.getMoney()); flow.setFinancialDetails(dto.getFinancialDetails());
        assertEquals("100.00",service.paidMoney(flow));
    }
    @Test void refundsRejectOverpaymentAndBadAmountsBeforeMutatingMoney() {
        var service=finance(expense(),mock(FlowDao.class),mock(ScheduledFlowRuleService.class));
        for(String json:List.of("{\"refund\":\"101\"}","{\"discount\":\"-1\"}","{\"refund\":\"1.001\"}","{\"installmentMonths\":0}","{\"installmentMonths\":121}","{\"cycle\":5}"))
            assertThrows(BusinessException.class,()->service.prepare(request(json),null));
    }
    @Test void fullRefundCanBeSavedAndRepeatedLegacyEditsDoNotApplyItTwice() {
        var service=finance(expense(),mock(FlowDao.class),mock(ScheduledFlowRuleService.class));
        var dto=request("{\"refund\":\"100.00\"}"); service.prepare(dto,null); assertEquals("0.00",dto.getMoney());
        var old=new Flow(); old.setMoney("0.00"); old.setFinancialDetails(dto.getFinancialDetails());
        var legacy=request(null); legacy.setMoney("0.00"); service.prepare(legacy,old);
        assertEquals("0.00",legacy.getMoney()); assertEquals("100.00",FlowFinancialService.read(legacy.getFinancialDetails()).getPaidMoney());
    }
    @Test void refundEditingAndDeletionRestoreTheRightAccountBalance() throws Exception {
        var flows=new BookkeepingLogicTest().flows(1); var rules=mock(ScheduledFlowRuleService.class);
        flows.financialService=finance(flows.actionService,flows.flowDao,rules); flows.imageService=mock(ImageService.class);
        var account=new Account(); account.setId(2); account.setAName("现金"); account.setMoney("900.00"); account.setExemptMoney("0");
        when(flows.accountService.getOriginAccountById(2)).thenReturn(account);
        var old=new Flow(); old.setId(7); old.setActionId(16); old.setMoney("100.00"); old.setAccountId(2);
        when(flows.flowDao.queryFlowById(7)).thenReturn(List.of(old));
        var input=request("{\"refund\":\"30.00\"}"); input.setAccountId(2);
        flows.doUpdateFlow(7,input); assertEquals("930.00",account.getMoney());
        var captured=ArgumentCaptor.forClass(Flow.class); verify(flows.flowDao,times(2)).updateFlow(captured.capture());
        var saved=captured.getValue(); assertEquals("70.00",saved.getMoney());
        when(flows.flowDao.queryFlowById(7)).thenReturn(List.of(saved));
        var edit=request(saved.getFinancialDetails()); edit.setAccountId(2); edit.setExcludeFromBudget(true);
        flows.doUpdateFlow(7,edit); assertEquals("930.00",account.getMoney());
        flows.doDeleteFlow(7); assertEquals("1000.00",account.getMoney());
    }
    @Test void installmentMonthEndAndRoundingPreserveEveryCentAcrossYears() {
        var row=new HashMap<String,Object>(); row.put("flowDate","2026-12-31"); row.put("money","100.00"); row.put("financialDetails","{\"installmentMonths\":3}");
        var expanded=FlowFinancialService.budgetRows(List.of(row),"2026-12-01","2027-12-31");
        assertEquals(List.of("2026-12-31","2027-01-31","2027-02-28"),expanded.stream().map(x->x.get("flowDate")).toList());
        assertEquals(List.of("33.33","33.33","33.34"),expanded.stream().map(x->x.get("money")).toList());
        assertEquals(1,FlowFinancialService.budgetRows(List.of(row),"2027-01-15","2027-02-14").size());
        assertTrue(FlowFinancialService.budgetRows(List.of(row),"2027-03-01","2027-03-31").isEmpty());
    }
    @Test void recurringRuleIsCreatedOnceUpdatedAndDisabledWithSafeTemplate() {
        var rules=mock(ScheduledFlowRuleService.class); var dao=mock(FlowDao.class); var service=finance(expense(),dao,rules);
        when(rules.createRule(any())).thenAnswer(call->{ScheduledFlowRule r=call.getArgument(0);r.setId(42);return r;});
        var next=LocalDate.now().plusDays(1);
        var input=request("{\"refund\":\"20\",\"cycle\":3,\"nextDate\":\""+next+"\",\"ruleId\":999}");
        input.setExcludeFromBudget(true); input.setExcludeFromStatistics(false); input.setReimbursable(false); input.setTags("房租"); service.prepare(input,null);
        var flow=new Flow(); org.springframework.beans.BeanUtils.copyProperties(input,flow); flow.setId(7);
        service.syncRule(flow,input);
        assertEquals(42,FlowFinancialService.read(flow.getFinancialDetails()).getRuleId());
        var capture=ArgumentCaptor.forClass(ScheduledFlowRule.class); verify(rules).createRule(capture.capture());
        var rule=capture.getValue(); assertNull(rule.getAccountId()); assertEquals("100.00",rule.getMoney());
        assertEquals("["+next.getDayOfMonth()+"]",rule.getCycleDates());
        var future=FlowFinancialService.template(rule.getFlowTemplate()); var d=FlowFinancialService.read(future.getFinancialDetails());
        assertEquals(0,d.getCycle()); assertNull(d.getRuleId()); assertEquals("0",d.getRefund()); assertEquals(true,future.getExcludeFromBudget()); assertEquals("房租",future.getTags());
        service.syncRule(flow,input); verify(rules,times(1)).createRule(any()); verify(rules).updateRule(eq(42),any());
        var off=FlowFinancialService.read(flow.getFinancialDetails()); off.setCycle(0); flow.setFinancialDetails(FlowFinancialService.write(off));
        service.syncRule(flow,input); verify(rules).deleteRule(42); assertNull(FlowFinancialService.read(flow.getFinancialDetails()).getRuleId());
    }
    @Test void deletingBillCancelsFutureOccurrencesAndInvalidDatesAreRejected() {
        var rules=mock(ScheduledFlowRuleService.class); var service=finance(expense(),mock(FlowDao.class),rules);
        var flow=new Flow(); flow.setFinancialDetails("{\"ruleId\":42}"); service.removeRule(flow); verify(rules).deleteRule(42);
        for(String date:List.of("",LocalDate.now().toString(),"invalid"))
            assertThrows(BusinessException.class,()->service.prepare(request("{\"cycle\":1,\"nextDate\":\""+date+"\"}"),null));
    }
    @Test void scheduledExecutionSupportsNoAccountAndInheritsDetailTemplate() throws Exception {
        var service=new ScheduledFlowRuleService();
        var types=mock(com.deepblue.yd_jz.dao.jpa.TypeRepository.class);
        var actions=mock(com.deepblue.yd_jz.dao.jpa.ActionRepository.class);
        var accounts=mock(com.deepblue.yd_jz.dao.jpa.AccountRepository.class);
        var notices=mock(com.deepblue.yd_jz.dao.jpa.UserNoticeRepository.class);
        var flows=mock(FlowService.class);
        ReflectionTestUtils.setField(service,"typeRepo",types); ReflectionTestUtils.setField(service,"actionRepo",actions);
        ReflectionTestUtils.setField(service,"accountRepo",accounts); ReflectionTestUtils.setField(service,"noticeRepo",notices); ReflectionTestUtils.setField(service,"flowService",flows);
        var type=new Type(); type.setId(1); when(types.findById(1)).thenReturn(Optional.of(type));
        var action=new Action(); action.setHandle(1); when(actions.findById(16)).thenReturn(Optional.of(action));
        var template=request("{\"refund\":\"0\",\"installmentMonths\":3,\"cycle\":0}");
        template.setExcludeFromBudget(true); template.setCounterparty("商家"); template.setTags("订阅");
        var rule=new ScheduledFlowRule(); rule.setId(42); rule.setTypeId(1); rule.setActionId(16); rule.setMoney("100.00"); rule.setRunTime("08:30"); rule.setNote("详细备注".repeat(200)); rule.setFlowTemplate(FlowFinancialService.write(template));
        when(flows.doAddFlow(any())).thenReturn(77);
        assertEquals(77,service.executeRuleOrThrow(rule,LocalDate.of(2026,12,13)));
        var capture=ArgumentCaptor.forClass(FlowAddRequestDto.class); verify(flows).doAddFlow(capture.capture());
        var generated=capture.getValue(); assertNull(generated.getAccountId()); assertEquals("100.00",generated.getMoney());
        assertEquals("2026-12-13 08:30:00",generated.getOccurredAt()); assertEquals("scheduled",generated.getFrom());
        assertEquals(true,generated.getExcludeFromBudget()); assertEquals("订阅",generated.getTags()); assertEquals(rule.getNote(),generated.getNote());
        verifyNoInteractions(accounts);
    }

}
