package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.entity.Action;
import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.service.PlanningService.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlanningServiceTest {
    @Test void validation() {
        var service=new PlanningService(null,null,null,null);
        assertThrows(BusinessException.class,()->service.goals(new GoalList(0,List.of(
            new Goal("g","test",BigDecimal.ONE,BigDecimal.TEN,LocalDate.now(),null)))));
        assertThrows(BusinessException.class,()->service.plan(new Plan(0,"2027-01",800000L,0L,0L,400000L,0L,Map.of("food",450000L),"")));
    }

    @Test @EnabledIfSystemProperty(named="planning.integration",matches="true")
    void isolatedMigrationSyncAndPayment() throws Exception {
        Properties props=new Properties();
        try(var input=Files.newInputStream(Path.of("src/main/resources/application-local.properties"))){props.load(input);}
        String schema="ea_plan_test_"+UUID.randomUUID().toString().replace("-","");
        try(var conn=DriverManager.getConnection(props.getProperty("spring.datasource.url"),props.getProperty("spring.datasource.username"),props.getProperty("spring.datasource.password"))){
            String old=conn.getCatalog();
            try(var statement=conn.createStatement()){statement.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");}
            try{
                conn.setCatalog(schema);
                assertEquals(schema,conn.getCatalog());
                var ds=new SingleConnectionDataSource(conn,true);
                var db=new JdbcTemplate(ds);
                db.execute("CREATE TABLE budget_planned_expense(id BIGINT PRIMARY KEY,amount DECIMAL(12,2),completed BOOLEAN)");
                var migration=new SpringLiquibase();
                migration.setDataSource(ds);migration.setChangeLog("classpath:/db/changelog/planning.yaml");migration.afterPropertiesSet();
                var flow=mock(FlowService.class);
                var actions=mock(ActionService.class);
                Action expense=new Action(); expense.setHandle(1);
                when(actions.getAction(2)).thenReturn(expense);
                when(flow.doAddFlow(any())).thenReturn(71);
                var service=new PlanningService(db,new ObjectMapper().findAndRegisterModules().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS),flow,actions);
                var goals=new GoalList(0,List.of(new Goal("g","旅行",BigDecimal.TEN,BigDecimal.ZERO,LocalDate.now(),null)));
                assertEquals(1,service.goals(goals));
                assertThrows(BusinessException.class,()->service.goals(goals));
                assertEquals(1,service.plan(new Plan(0,"2027-01",800000L,0L,0L,400000L,0L,Map.of("food",200000L),"report")));
                assertEquals(2,service.list().size());
                String now=java.time.YearMonth.now().toString();
                if(!now.equals("2027-01"))service.plan(new Plan(0,now,800000L,0L,100000L,400000L,0L,Map.of(),""));
                var allocation=new PlanningService.Deposit(1,now,Map.of("g",500L));
                assertEquals(2,service.deposit(allocation));
                assertThrows(BusinessException.class,()->service.deposit(allocation));
                assertEquals(500,service.list().stream().filter(d->now.equals(d.key())).findFirst().orElseThrow().value().get("confirmed").asInt());
                assertThrows(BusinessException.class,()->service.deposit(new PlanningService.Deposit(2,now,Map.of("g",501L))));
                assertThrows(BusinessException.class,()->service.plan(new Plan(2,now,800000L,0L,100000L,400000L,100L,Map.of(),"")));
                var report=new PlanningService.Report(0,now,"{\"月份\":\""+now+"\",\"任务\":\"月度财务复盘\"}","复盘测试");
                assertEquals(1,service.archive(report));
                assertThrows(BusinessException.class,()->service.archive(report));
                assertEquals(service.list().size()+2,service.list(true).size());
                db.update("INSERT INTO budget_planned_expense(id,amount,completed) VALUES(1,10,false),(2,10,false)");
                var purchase=new Purchase("test-request-1",1L,null,"午饭",BigDecimal.TEN,LocalDate.now(),1,2,null);
                assertEquals(71,service.purchase(purchase));
                assertEquals(71,service.purchase(purchase));
                verify(flow,times(1)).doAddFlow(any());
                assertTrue(db.queryForObject("SELECT completed FROM budget_planned_expense WHERE flow_id=71",Boolean.class));
                var repeated=new Purchase("test-request-2",1L,null,"午饭",BigDecimal.TEN,LocalDate.now(),1,2,null);
                assertThrows(BusinessException.class,()->service.purchase(repeated));
                var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
                var conflict=new Purchase("test-request-3",2L,null,"午饭",BigDecimal.TEN,LocalDate.now(),1,2,null);
                assertThrows(RuntimeException.class,()->tx.execute(status->{
                    try{return service.purchase(conflict);}catch(Exception e){throw new RuntimeException(e);}
                }));
                assertFalse(db.queryForObject("SELECT completed FROM budget_planned_expense WHERE id=2",Boolean.class));
                assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM purchase_receipt WHERE request_id='test-request-3'",Integer.class));
                db.execute("CREATE TABLE flow(id INT PRIMARY KEY,action_id INT,money DECIMAL(12,2))");
                db.update("INSERT INTO flow VALUES(72,2,10)");
                var codec=new ObjectMapper().findAndRegisterModules().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
                var history=new AccountHistoryService(service,db,codec);
                var patch=AccountHistoryService.Patch.class;
                var alert=Map.of("key","a","title","消费","detail","异常");
                var claim=codec.convertValue(Map.of("alerts",List.of(alert),"claim",true),patch);
                assertTrue(history.sync(claim).notifyNow());
                assertFalse(history.sync(claim).notifyNow());
                history.sync(codec.convertValue(Map.of("seen",List.of("a"),"auto",false),patch));
                var sync=history.sync(codec.convertValue(Map.of("hide",List.of("b"),"hours",1),patch));
                assertTrue(sync.state().seen.contains("a")&&sync.state().hidden.contains("b")&&!sync.state().auto);
                assertFalse(history.sync(claim).notifyNow());
                assertEquals(1,history.sync(codec.convertValue(Map.of("seed",true,"hours",168),patch)).state().hours);
                assertTrue(history.sync(codec.convertValue(Map.of("restore",List.of("b")),patch)).state().hidden.isEmpty());
                var snapshot=history.capture(new AccountHistoryService.Snapshot(72,List.of("预算剩余 10"),null));
                assertEquals(snapshot,history.capture(new AccountHistoryService.Snapshot(72,List.of("预算剩余 1"),null)));
                assertEquals(List.of(snapshot),history.snapshots(null));
                assertEquals(List.of(snapshot),history.snapshots(72));
                assertFalse(service.list(true).stream().anyMatch(d->d.key().startsWith("sync:")));
                assertThrows(BusinessException.class,()->history.capture(new AccountHistoryService.Snapshot(500,List.of("x"),null)));
                assertEquals(72,service.purchase(new Purchase("test-request-4",2L,72,null,BigDecimal.TEN,null,null,null,null)));
            } finally {
                conn.setCatalog(old);
                try(var statement=conn.createStatement()){statement.execute("DROP DATABASE "+schema);}
            }
        }
    }
}
