package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.service.BudgetService.Installments;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InstallmentPlanTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final BudgetService service = new BudgetService();
    private final LocalDate first = LocalDate.now().withDayOfMonth(LocalDate.now().lengthOfMonth());

    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service, "jdbc", jdbc);
    }

    @Test void createsOneBatchWithExactTotalAndCalendarDates() {
        service.saveInstallments(new Installments(" 耳机 ", new BigDecimal("1210.01"), first, 3));
        ArgumentCaptor<List<Object[]>> batch = ArgumentCaptor.captor();
        verify(jdbc).batchUpdate(contains("budget_planned_expense"), batch.capture());
        var rows = batch.getValue();
        assertEquals(3, rows.size());
        assertArrayEquals(new Object[]{"耳机（1/3期）", new BigDecimal("403.34"), Date.valueOf(first)}, rows.get(0));
        assertArrayEquals(new Object[]{"耳机（2/3期）", new BigDecimal("403.34"), Date.valueOf(first.plusMonths(1))}, rows.get(1));
        assertArrayEquals(new Object[]{"耳机（3/3期）", new BigDecimal("403.33"), Date.valueOf(first.plusMonths(2))}, rows.get(2));
    }

    @Test void duplicateFirstPaymentBlocksTheWholePlan() {
        when(jdbc.queryForList(anyString(), eq(Long.class), eq(Date.valueOf(first)), eq("耳机（1/6期）")))
                .thenReturn(List.of(1L));
        assertThrows(BusinessException.class, () -> service.saveInstallments(new Installments("耳机", BigDecimal.TEN, first, 6)));
        verify(jdbc, never()).batchUpdate(anyString(), anyList());
    }

    @Test void rejectsBadInputBeforeWriting() {
        for (var request : List.of(
                new Installments("耳机", BigDecimal.ONE, first, 1),
                new Installments("耳机", BigDecimal.TEN, first, 121),
                new Installments("耳机", new BigDecimal("0.05"), first, 6),
                new Installments("耳机", new BigDecimal("1.001"), first, 3),
                new Installments("耳机", BigDecimal.ONE, LocalDate.now().minusDays(1), 3),
                new Installments(" ", BigDecimal.ONE, first, 3))) {
            assertThrows(BusinessException.class, () -> service.saveInstallments(request));
        }
        verifyNoInteractions(jdbc);
    }
}
