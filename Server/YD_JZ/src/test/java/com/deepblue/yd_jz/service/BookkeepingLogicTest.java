package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dao.jpa.TypeRepository;
import com.deepblue.yd_jz.dao.mybatis.FlowDao;
import com.deepblue.yd_jz.dto.FlowAddRequestDto;
import com.deepblue.yd_jz.dto.TypeSingleDto;
import com.deepblue.yd_jz.entity.Action;
import com.deepblue.yd_jz.entity.Account;
import com.deepblue.yd_jz.entity.Flow;
import com.deepblue.yd_jz.entity.Type;
import com.deepblue.yd_jz.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookkeepingLogicTest {
    FlowService flows(int handle) {
        var service = new FlowService();
        service.typeRepository = mock(TypeRepository.class);
        service.actionService = mock(ActionService.class);
        service.accountService = mock(AccountService.class);
        service.flowDao = mock(FlowDao.class);
        var action = new Action(); action.setId(16); action.setHandle(handle);
        when(service.actionService.getAction(16)).thenReturn(action);
        var type = new Type(); type.setId(1); type.setActionId(16);
        when(service.typeRepository.findById(1)).thenReturn(Optional.of(type));
        return service;
    }
    FlowAddRequestDto request() {
        var input = new FlowAddRequestDto(); input.setMoney("12.30"); input.setfDate("2026-12-11"); input.setActionId(16); input.setTypeId(1);
        return input;
    }
    @Test void incomeAndExpenseCanBeSavedWithoutAccount() throws Exception {
        for (int handle : new int[]{0,1}) {
            var service = flows(handle);
            service.doAddFlow(request());
            verify(service.flowDao).addFlow(argThat(flow -> flow.getAccountId() == null && "12.30".equals(flow.getMoney())));
            verifyNoInteractions(service.accountService);
        }
    }
    @Test void transfersRequireTwoDifferentAccountsBeforeAnyBalanceChanges() {
        var service = flows(2); var input = request();
        assertThrows(BusinessException.class, () -> service.doAddFlow(input));
        input.setAccountId(5); input.setAccountToId(5);
        assertThrows(BusinessException.class, () -> service.doAddFlow(input));
        verifyNoInteractions(service.accountService);
        verify(service.flowDao, never()).addFlow(any());
    }
    @Test void parentCategoriesRemainSelectableAndAccountlessEditingAndDeletingAreSafe() throws Exception {
        var service = flows(1);
        when(service.typeRepository.findByParent(1)).thenReturn(List.of(new Type()));
        service.doAddFlow(request());
        var existing = new Flow(); existing.setId(7); existing.setActionId(16); existing.setMoney("5.00");
        when(service.flowDao.queryFlowById(7)).thenReturn(List.of(existing));
        service.imageService = mock(ImageService.class);
        service.doUpdateFlow(7, request());
        service.doDeleteFlow(7);
        verifyNoInteractions(service.accountService);
        verify(service.flowDao).updateFlow(argThat(flow -> flow.getAccountId() == null));
        verify(service.flowDao).deleteFlowById(7);
    }
    @Test void removingAccountWhileEditingRestoresOnlyTheOldAccountBalance() throws Exception {
        var service = flows(1);
        var existing = new Flow(); existing.setId(7); existing.setActionId(16); existing.setMoney("5.00"); existing.setAccountId(2);
        var account = new Account(); account.setId(2); account.setAName("现金"); account.setMoney("95.00"); account.setExemptMoney("0");
        when(service.flowDao.queryFlowById(7)).thenReturn(List.of(existing));
        when(service.accountService.getOriginAccountById(2)).thenReturn(account);
        service.imageService = mock(ImageService.class);
        service.doUpdateFlow(7, request());
        assertEquals("100.00", account.getMoney());
        verify(service.accountService, times(1)).updateOriginAccount(account);
        verify(service.flowDao).updateFlow(argThat(flow -> flow.getAccountId() == null));
    }
    @Test void legacyUpdatesPreserveDetailOptionsAndExplicitFalseClearsThem() throws Exception {
        var service = flows(1);
        var old = new Flow(); old.setId(7); old.setActionId(16); old.setMoney("5.00");
        old.setExcludeFromBudget(true); old.setExcludeFromStatistics(true); old.setReimbursable(true);
        old.setCounterparty("商店"); old.setTags("旅行"); old.setFrom("ai");
        when(service.flowDao.queryFlowById(7)).thenReturn(List.of(old)); service.imageService=mock(ImageService.class);
        service.doUpdateFlow(7,request());
        verify(service.flowDao).updateFlow(argThat(f -> f.isExcludeFromBudget() && f.isExcludeFromStatistics()
                && f.isReimbursable() && "商店".equals(f.getCounterparty()) && "旅行".equals(f.getTags()) && "ai".equals(f.getFrom())));
        var changed=request(); changed.setExcludeFromBudget(false); changed.setExcludeFromStatistics(false); changed.setReimbursable(false); changed.setTags("");
        service.doUpdateFlow(7,changed);
        verify(service.flowDao).updateFlow(argThat(f -> !f.isExcludeFromBudget() && !f.isExcludeFromStatistics()
                && !f.isReimbursable() && "".equals(f.getTags())));
    }
    @Test void detailSwitchesDoNotAlterTheActualAccountBalance() throws Exception {
        var service=flows(1); var old=new Flow(); old.setId(7); old.setActionId(16); old.setMoney("5.00"); old.setAccountId(2);
        var account=new Account(); account.setId(2); account.setAName("现金"); account.setMoney("95.00"); account.setExemptMoney("0");
        when(service.flowDao.queryFlowById(7)).thenReturn(List.of(old)); when(service.accountService.getOriginAccountById(2)).thenReturn(account);
        service.imageService=mock(ImageService.class);
        var input=request(); input.setMoney("5.00"); input.setAccountId(2); input.setExcludeFromBudget(true); input.setExcludeFromStatistics(true);
        service.doUpdateFlow(7,input);
        assertEquals("95.00",account.getMoney()); assertEquals("0",account.getExemptMoney());
        verify(service.flowDao).updateFlow(argThat(f -> f.isExcludeFromBudget() && f.isExcludeFromStatistics() && !f.isExempt()));
    }
    @Test void childCategoryInheritsActionAndPersistsIcon() {
        var service = new TypeService(); service.typeRepository = mock(TypeRepository.class);
        var parent = new Type(); parent.setId(2); parent.setActionId(16);
        when(service.typeRepository.findById(2)).thenReturn(Optional.of(parent));
        when(service.typeRepository.findAll()).thenReturn(List.of(parent));
        var input = new TypeSingleDto(); input.setTName("下午茶"); input.setParent(2); input.setActionId(15); input.setIcon("🧋");
        service.addType(input);
        verify(service.typeRepository).save(argThat(type -> type.getActionId() == 16 && type.getParent() == 2 && "🧋".equals(type.getIcon())));
    }
    @Test void updatesPreserveArchiveDisableAndExistingIconAndRejectDuplicateNames() {
        var service = new TypeService(); service.typeRepository = mock(TypeRepository.class);
        var existing = new Type(); existing.setId(1); existing.setTName("餐饮"); existing.setIcon("🍜"); existing.setArchive(true); existing.setDisable(true);
        when(service.typeRepository.findById(1)).thenReturn(Optional.of(existing));
        when(service.typeRepository.findAll()).thenReturn(List.of(existing));
        var input = new TypeSingleDto(); input.setId(1); input.setTName("日常餐饮");
        service.updateType(input);
        assertTrue(existing.isDisable()); assertTrue(existing.getArchive()); assertEquals("🍜",existing.getIcon());
        var duplicate = new TypeSingleDto(); duplicate.setTName("日常餐饮");
        assertThrows(BusinessException.class, () -> service.addType(duplicate));
    }
    @Test void rejectsThirdLevelAndSelfParent() {
        var service = new TypeService(); service.typeRepository = mock(TypeRepository.class);
        var child = new Type(); child.setId(2); child.setParent(1);
        when(service.typeRepository.findById(2)).thenReturn(Optional.of(child));
        var input = new TypeSingleDto(); input.setTName("三级分类"); input.setParent(2);
        assertThrows(BusinessException.class, () -> service.addType(input));
    }
}
