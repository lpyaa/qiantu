package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dao.mybatis.FlowDao;
import com.deepblue.yd_jz.dto.*;
import com.deepblue.yd_jz.entity.Flow;
import liquibase.integration.spring.SpringLiquibase;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlowDetailBudgetIntegrationTest {
    @Test @EnabledIfSystemProperty(named="flow.details.integration",matches="true")
    void persistenceAndAllBudgetViewsHonorTheIndependentExclusionSwitch() throws Exception {
        Properties props = new Properties();
        try(var in=Files.newInputStream(Path.of("src/main/resources/application-local.properties"))) { props.load(in); }
        String catalog="ea_detail_test_"+UUID.randomUUID().toString().replace("-", "");
        try(var connection=DriverManager.getConnection(props.getProperty("spring.datasource.url"),props.getProperty("spring.datasource.username"),props.getProperty("spring.datasource.password"))) {
            String original=connection.getCatalog();
            try(var statement=connection.createStatement()) { statement.execute("CREATE DATABASE `"+catalog+"` CHARACTER SET utf8mb4"); }
            try {
                connection.setCatalog(catalog);
                var source=new SingleConnectionDataSource(connection,true);
                var jdbc=new JdbcTemplate(source);
                jdbc.execute("CREATE TABLE scheduled_flow_rule(id INT PRIMARY KEY,note VARCHAR(200))");
                jdbc.execute("CREATE TABLE account(id INT PRIMARY KEY,a_name VARCHAR(50))");
                jdbc.execute("CREATE TABLE action(id INT PRIMARY KEY,h_name VARCHAR(50),handle INT,exempt BOOLEAN)");
                jdbc.execute("CREATE TABLE type(id INT PRIMARY KEY,t_name VARCHAR(50),parent INT,icon VARCHAR(32))");
                jdbc.execute("CREATE TABLE flow(id INT AUTO_INCREMENT PRIMARY KEY,f_date DATE,occurred_at DATETIME,money VARCHAR(20),type_id INT,action_id INT,exempt BOOLEAN,note VARCHAR(100),f_create_date DATETIME,account_id INT,account_to_id INT,collect BOOLEAN,from_source VARCHAR(50))");
                jdbc.execute("CREATE TABLE budget_category_config(id INT AUTO_INCREMENT PRIMARY KEY,type_id INT,amount DECIMAL(12,2))");
                jdbc.execute("CREATE TABLE budget_planned_expense(id INT PRIMARY KEY,amount DECIMAL(12,2),due_date DATE,completed BOOLEAN)");
                jdbc.update("INSERT INTO action VALUES (16,'支出',1,0),(15,'收入',0,0),(17,'转账',2,0)");
                jdbc.update("INSERT INTO type VALUES(1,'餐饮',-1,'🍜'),(2,'午餐',1,'🍱')");
                jdbc.update("INSERT INTO budget_category_config(type_id,amount) VALUES(1,100)");
                var migration=new SpringLiquibase(); migration.setDataSource(source);
                migration.setChangeLog("classpath:/db/changelog/flow-detail-options.yaml"); migration.afterPropertiesSet();
                var financialMigration=new SpringLiquibase(); financialMigration.setDataSource(source); financialMigration.setChangeLog("classpath:/db/changelog/flow-financial-details.yaml"); financialMigration.afterPropertiesSet();
                var configuration=new Configuration(new Environment("test",new JdbcTransactionFactory(),source));
                configuration.setMapUnderscoreToCamelCase(true); configuration.addMapper(FlowDao.class);
                var factory=new SqlSessionFactoryBuilder().build(configuration);
                try(var session=factory.openSession()) {
                    FlowDao dao=session.getMapper(FlowDao.class);
                    var normal=flow("20",false,false); dao.addFlow(normal);
                    var noBudget=flow("30",true,false); dao.addFlow(noBudget);
                    var noStats=flow("40",false,true); dao.addFlow(noStats);
                    var neither=flow("50",true,true); dao.addFlow(neither);
                    session.commit();
                    var stored=dao.queryFlowById(noBudget.getId()).get(0);
                    assertTrue(stored.isExcludeFromBudget()); assertFalse(stored.isExcludeFromStatistics());
                    assertTrue(stored.isReimbursable()); assertEquals("测试餐厅",stored.getCounterparty()); assertEquals("工作餐,出差",stored.getTags());
                    assertTrue(dao.queryFlowById(noStats.getId()).get(0).isExcludeFromStatistics());
                    var both=dao.queryFlowById(neither.getId()).get(0);
                    assertTrue(both.isExcludeFromBudget()); assertTrue(both.isExcludeFromStatistics());

                    var screen=new ScreenService(); screen.flowDao=dao; screen.imageService=mock(ImageService.class);
                    var request=new ScreenFlowRequestDto(); request.setChooseHandle(3); request.setStartDate("2026-12-01"); request.setEndDate("2026-12-31");
                    var list=screen.getFlowByScreen(request);
                    assertEquals(4,list.getFlows().size()); assertEquals(0,new BigDecimal("50").compareTo(new BigDecimal(list.getTotalOut())));

                    var budgets=new BudgetService() {
                        @Override public BudgetConfigDto getConfig() {
                            var config=new BudgetConfigDto(); config.setAmount(new BigDecimal("100")); config.setStartDay(1); config.setConfigured(true); return config;
                        }
                        @Override public BudgetSummaryDto summary() { return summary("CALENDAR","2026-12-12"); }
                    };
                    ReflectionTestUtils.setField(budgets,"jdbc",jdbc); ReflectionTestUtils.setField(budgets,"screen",screen);
                    var summary=budgets.summary();
                    assertEquals(new BigDecimal("60.00"),summary.getSpent()); assertEquals(new BigDecimal("40.00"),summary.getRemaining());
                    assertEquals(new BigDecimal("60.00"),summary.getCategories().get(0).getSpent());
                    var trend=budgets.trend("2026-12-01","2026-12-31");
                    assertEquals(new BigDecimal("60.00"),trend.stream().map(BudgetTrendPointDto::getSpent).reduce(BigDecimal.ZERO,BigDecimal::add));
                    // Toggle back on: all budget views must immediately include it again.
                    stored.setExcludeFromBudget(false); dao.updateFlow(stored); session.commit();
                    assertEquals(new BigDecimal("90.00"),budgets.summary().getSpent());
                    assertEquals(new BigDecimal("90.00"),budgets.summary().getCategories().get(0).getSpent());
                    assertEquals(4,screen.getFlowByScreen(request).getFlows().size());
                    // Future records must not leak into this month's spending.
                    var nextMonth=flow("999",false,false); nextMonth.setFDate("2027-01-01"); dao.addFlow(nextMonth); session.commit();
                    assertEquals(new BigDecimal("90.00"),budgets.summary().getSpent());
                    // A November purchase contributes one installment to December, never the whole purchase.
                    var installment=flow("100.00",false,false); installment.setFDate("2026-11-30");
                    installment.setFinancialDetails("{\"paidMoney\":\"120.00\",\"discount\":\"10.00\",\"refund\":\"20.00\",\"installmentMonths\":3}");
                    dao.addFlow(installment); session.commit();
                    var roundtrip=dao.queryFlowById(installment.getId()).get(0);
                    assertEquals("20.00",FlowFinancialService.read(roundtrip.getFinancialDetails()).getRefund());
                    assertEquals(new BigDecimal("123.33"),budgets.summary().getSpent());
                    assertEquals(new BigDecimal("123.33"),budgets.summary().getCategories().get(0).getSpent());
                    assertEquals(new BigDecimal("123.33"),budgets.trend("2026-12-01","2026-12-31").stream().map(BudgetTrendPointDto::getSpent).reduce(BigDecimal.ZERO,BigDecimal::add));
                    assertEquals(new BigDecimal("1032.34"),budgets.summary("CALENDAR","2027-01-15").getSpent());
                    roundtrip.setExcludeFromBudget(true); dao.updateFlow(roundtrip); session.commit();
                    assertEquals(new BigDecimal("90.00"),budgets.summary().getSpent());
                    assertEquals(new BigDecimal("999.00"),budgets.summary("CALENDAR","2027-01-15").getSpent());
                }
            } finally {
                if(!catalog.matches("ea_detail_test_[a-f0-9]{32}")) throw new IllegalStateException("Invalid test catalog");
                connection.setCatalog(original);
                try(var cleanup=connection.createStatement()) { cleanup.execute("DROP DATABASE `"+catalog+"`"); }
            }
        }
    }
    private Flow flow(String amount,boolean noBudget,boolean noStats) {
        var flow=new Flow(); flow.setMoney(amount); flow.setFDate("2026-12-12"); flow.setOccurredAt("2026-12-12 12:30:00");
        flow.setTypeId(2); flow.setActionId(16); flow.setExcludeFromBudget(noBudget); flow.setExcludeFromStatistics(noStats);
        flow.setReimbursable(true); flow.setCounterparty("测试餐厅"); flow.setTags("工作餐,出差"); flow.setNote("详细备注".repeat(60));
        return flow;
    }
}
