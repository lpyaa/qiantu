package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dto.FlowAddRequestDto;
import com.deepblue.yd_jz.utils.ContentValues;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import static com.deepblue.yd_jz.service.DecisionRules.require;

@Service
public class PlanningService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final FlowService flows;
    private final ActionService actions;
    public PlanningService(JdbcTemplate jdbc, ObjectMapper mapper, FlowService flows, ActionService actions) {
        this.jdbc=jdbc; this.mapper=mapper; this.flows=flows; this.actions=actions;
    }
    public record Goal(String id,String name,BigDecimal target,BigDecimal current,LocalDate deadline,String kind) {}
    public record GoalList(long version,List<Goal> goals) {}
    // Plan amounts are integer cents, confirmed savings are explicitly entered by the user.
    public record Plan(long version,String month,Long income,Long floor,Long saving,Long budget,
                       Long confirmed,Map<String,Long> categories,String advice) {}
    public record Purchase(String requestId,Long planId,Integer existingId,String name,BigDecimal amount,
                           LocalDate date,Integer typeId,Integer actionId,Integer accountId) {}
    public record Document(String key,long version,JsonNode value) {}
    public List<Document> list(){return list(false);}
    public List<Document> list(boolean extended){
        String where=" WHERE version>0 AND record_key NOT LIKE 'sync:%'"+(extended?"":" AND record_key NOT LIKE 'deposit:%' AND record_key NOT LIKE 'report:%'");
        return jdbc.query("SELECT record_key,version,payload FROM planning_record"+where+" ORDER BY record_key DESC",(rs,i)->{
            try {return new Document(rs.getString(1),rs.getLong(2),mapper.readTree(rs.getString(3)));}
            catch(java.io.IOException e){throw new IllegalStateException(e);}
        });
    }
    long save(String key,long version,Object value) throws Exception {
        require(version>=0,"版本无效");
        String data=mapper.writeValueAsString(value);
        require(data.length()<=150000,"规划记录过长");
        jdbc.update("INSERT INTO planning_record(record_key,version,payload) VALUES (?,0,'{}') ON DUPLICATE KEY UPDATE record_key=record_key",key);
        require(jdbc.update("UPDATE planning_record SET payload=?,version=version+1 WHERE record_key=? AND version=?",
                data,key,version)==1,"其他设备已修改，请刷新后重新核对");
        return version+1;
    }
    private boolean validMoney(BigDecimal n) {
        return n!=null && n.signum()>=0 && n.scale()<=2 && n.precision()-n.scale()<=11;
    }
    @Transactional(rollbackFor=Exception.class)
    public long goals(GoalList list) throws Exception {
        require(list.goals()!=null && list.goals().size()<=500,"目标数量异常");
        Set<String> ids=new HashSet<>();
        for(Goal g:list.goals()){
            require(g!=null && g.id()!=null && g.id().matches("[a-zA-Z0-9_-]{1,80}") && ids.add(g.id())
                && g.name()!=null && !g.name().isBlank() && g.name().length()<=100 && g.deadline()!=null
                && (g.kind()==null || g.kind().length()<=32) && validMoney(g.target()) && g.target().signum()>0
                && validMoney(g.current()) && g.current().compareTo(g.target())<=0,"请核对目标名称、金额、累计进度和期限");
        }
        return save("goals",list.version(),list.goals());
    }
    private boolean cents(Long n){return n!=null && n>=0 && n<10000000000000L;}
    @Transactional(rollbackFor=Exception.class)
    public long plan(Plan plan) throws Exception {
        require(plan.month()!=null && plan.month().matches("[0-9]{4}-(0[1-9]|1[012])")
                && cents(plan.income()) && plan.income()>0 && cents(plan.floor()) && cents(plan.saving())
                && (plan.budget()==null || cents(plan.budget())) && cents(plan.confirmed())
                && plan.categories()!=null && plan.categories().size()<=150
                && plan.advice()!=null && plan.advice().length()<=20000,"请核对计划月份和各项金额");
        long sum=0;
        for(var entry:plan.categories().entrySet()){
            require(!entry.getKey().isBlank() && entry.getKey().length()<=160 && cents(entry.getValue()),"分类金额无效");
            sum+=entry.getValue();
        }
        require(plan.budget()==null || sum<=plan.budget(),"分类合计超过生活预算");
        var linked=locked("deposit:"+plan.month());
        require(plan.confirmed()>=linked.value().path("total").asLong(),"本月累计金额不能低于已分配的存入金额");
        return save(plan.month(),plan.version(),plan);
    }

    Document locked(String key){
        jdbc.update("INSERT INTO planning_record(record_key,version,payload) VALUES (?,0,'{}') ON DUPLICATE KEY UPDATE record_key=record_key",key);
        return jdbc.queryForObject("SELECT version,payload FROM planning_record WHERE record_key=? FOR UPDATE",(rs,i)->{
            try{return new Document(key,rs.getLong(1),mapper.readTree(rs.getString(2)));}
            catch(java.io.IOException e){throw new IllegalStateException(e);}
        },key);
    }
    public record Deposit(long version,String month,Map<String,Long> allocations) {}
    public record Report(long version,String month,String summary,String answer) {}

    @Transactional(rollbackFor=Exception.class)
    public long deposit(Deposit input) throws Exception {
        require(YearMonth.now().toString().equals(input.month()) && input.allocations()!=null
                && !input.allocations().isEmpty() && input.allocations().size()<=500,"请核对本月存入分配");
        var doc=locked("goals");
        require(doc.version()==input.version() && doc.value().isArray(),"目标已变化，请刷新后核对");
        var next=new ArrayList<Goal>();
        int matched=0;
        long amount=0;
        var progress=locked("deposit:"+input.month());
        var amounts=new LinkedHashMap<String,Long>();
        progress.value().path("amounts").fields().forEachRemaining(e->amounts.put(e.getKey(),e.getValue().asLong()));
        for(var node:doc.value()){
            var g=mapper.treeToValue(node,Goal.class);
            if(input.allocations().containsKey(g.id())){
                Long n=input.allocations().get(g.id());
                require(cents(n)&&n>0,"存入金额必须为正数");
                matched++;amount+=n;
                amounts.merge(g.id(),n,Long::sum);
                g=new Goal(g.id(),g.name(),g.target(),g.current().add(BigDecimal.valueOf(n,2)),g.deadline(),g.kind());
            }
            next.add(g);
        }
        require(matched==input.allocations().size(),"目标不存在");
        long total=progress.value().path("total").asLong()+amount;
        require(cents(total),"累计金额过大");
        long version=goals(new GoalList(input.version(),next));
        save(progress.key(),progress.version(),Map.of("month",input.month(),"amounts",amounts,"total",total));
        var plans=jdbc.query("SELECT version,payload FROM planning_record WHERE record_key=? FOR UPDATE",
            (rs,i)->Map.entry(rs.getLong(1),rs.getString(2)),input.month());
        if(!plans.isEmpty()){
            var current=plans.get(0);
            var m=mapper.readValue(current.getValue(),Plan.class);
            plan(new Plan(current.getKey(),m.month(),m.income(),m.floor(),m.saving(),m.budget(),
                    m.confirmed()+amount,m.categories(),m.advice()));
        }
        return version;
    }

    @Transactional(rollbackFor=Exception.class)
    public long archive(Report report) throws Exception {
        require(report.month()!=null && report.month().matches("[0-9]{4}-(0[1-9]|1[012])")
            && report.month().compareTo(YearMonth.now().toString())<=0 && report.answer()!=null
            && !report.answer().isBlank() && report.answer().length()<=15000
            && report.summary()!=null && report.summary().length()<=6000,"请核对复盘月份与内容");
        var summary=mapper.readTree(report.summary());
        require(report.month().equals(summary.path("月份").asText()) && "月度财务复盘".equals(summary.path("任务").asText()),"复盘数据与月份不符");
        return save("report:"+report.month(),report.version(),Map.of("month",report.month(),"summary",report.summary(),
                "answer",report.answer(),"created",Instant.now().toString()));
    }

    @Transactional(rollbackFor=Exception.class)
    public int purchase(Purchase item) throws Exception {
        require(item.requestId()!=null && item.requestId().matches("[A-Za-z0-9_-]{12,64}") &&
                validMoney(item.amount()) && item.amount().signum()>0,"请核对付款金额");
        jdbc.update("INSERT INTO purchase_receipt(request_id) VALUES (?) ON DUPLICATE KEY UPDATE request_id=request_id",item.requestId());
        Integer existing=jdbc.queryForObject("SELECT flow_id FROM purchase_receipt WHERE request_id=? FOR UPDATE",Integer.class,item.requestId());
        if(existing!=null)return existing;
        if(item.planId()!=null){
            var pending=jdbc.queryForList("SELECT amount FROM budget_planned_expense WHERE id=? AND completed=FALSE AND flow_id IS NULL FOR UPDATE",BigDecimal.class,item.planId());
            require(!pending.isEmpty() && pending.get(0).compareTo(item.amount())==0,"计划已变化或已付款，请刷新");
        }
        int id;
        if(item.existingId()!=null){
            require(item.planId()!=null,"请选择待付计划");
            id=item.existingId();
            var records=jdbc.queryForList("SELECT action_id,money FROM flow WHERE id=? FOR UPDATE",id);
            require(!records.isEmpty() && new BigDecimal(records.get(0).get("money").toString()).compareTo(item.amount())==0
                    && actions.getAction(((Number)records.get(0).get("action_id")).intValue()).getHandle()==ContentValues.ACTION_SUB,
                    "仅可关联金额相同的支出流水");
            require(jdbc.queryForObject("SELECT COUNT(*) FROM budget_planned_expense WHERE flow_id=?",Integer.class,id)==0,"该流水已关联其他计划");
        }else{
            require(item.name()!=null && !item.name().isBlank() && item.name().length()<=80
                && item.date()!=null && !item.date().isAfter(LocalDate.now()) && item.typeId()!=null
                && item.actionId()!=null && actions.getAction(item.actionId()).getHandle()==ContentValues.ACTION_SUB,"请核对支出分类、名称和付款日期");
            FlowAddRequestDto dto=new FlowAddRequestDto();
            dto.setActionId(item.actionId()); dto.setAccountId(item.accountId()); dto.setTypeId(item.typeId());
            dto.setMoney(item.amount().toPlainString()); dto.setfDate(item.date().toString());
            dto.setNote(item.name().trim()); dto.setFrom("web");
            id=flows.doAddFlow(dto);
            require(id>0,"记账失败");
        }
        if(item.planId()!=null)require(jdbc.update("UPDATE budget_planned_expense SET flow_id=?,completed=TRUE WHERE id=? AND completed=FALSE",id,item.planId())==1,"计划已完成");
        jdbc.update("UPDATE purchase_receipt SET flow_id=? WHERE request_id=?",id,item.requestId());
        return id;
    }
}
