package com.deepblue.yd_jz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;
import static com.deepblue.yd_jz.service.DecisionRules.require;

// 使用与账本相同的账号数据源。每次仅合并被操作的字段，不提交整份设备缓存。
@Service
public class AccountHistoryService {
    private final PlanningService planning;
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    public AccountHistoryService(PlanningService planning,JdbcTemplate db,ObjectMapper mapper){
        this.planning=planning;this.db=db;this.mapper=mapper;
    }
    public record Alert(String key,String title,String detail){}
    public record Health(String id,String generatedAt,int score,LocalDate cycleStart,LocalDate cycleEnd,BigDecimal spent,BigDecimal budget){}
    public record Snapshot(int id,List<String> lines,String created){}
    public record Patch(Integer hours,Boolean auto,List<String> seen,List<String> unseen,List<String> hide,List<String> restore,
                        List<Alert> alerts,List<Health> health,Boolean claim,Boolean seed){}
    public static class State {
        public int hours=24;
        public boolean auto=true;
        public long last=0;
        public Set<String> seen=new LinkedHashSet<>(),hidden=new LinkedHashSet<>();
        public List<Alert> alerts=new ArrayList<>();
        public List<Health> health=new ArrayList<>();
    }
    public record Result(long version,State state,boolean notifyNow){}
    private static <T> List<T> values(List<T> list,int max){
        require(list==null||list.size()<=max,"同步条目过多");
        return list==null?List.of():list;
    }
    private static void change(Set<String> set,List<String> ids,boolean add){
        for(String id:values(ids,500)){
            require(id!=null&&!id.isBlank()&&id.length()<=220,"无效提醒");
            set.remove(id);
            if(add)set.add(id);
        }
        while(set.size()>200)set.remove(set.iterator().next());
    }
    @Transactional(rollbackFor=Exception.class)
    public Result sync(Patch patch) throws Exception {
        var doc=planning.locked("sync:state");
        State s=mapper.treeToValue(doc.value(),State.class);
        if(Boolean.TRUE.equals(patch.seed())&&doc.version()>0)return new Result(doc.version(),s,false);
        String previous=mapper.writeValueAsString(s);
        if(patch.hours()!=null){
            require(Set.of(0,1,24,168).contains(patch.hours()),"提醒频率无效");
            if(s.hours!=patch.hours())s.last=0;
            s.hours=patch.hours();
        }
        if(patch.auto()!=null)s.auto=patch.auto();
        change(s.seen,patch.seen(),true);change(s.seen,patch.unseen(),false);
        change(s.hidden,patch.hide(),true);change(s.hidden,patch.restore(),false);
        List<Alert> alerts=values(patch.alerts(),100);
        for(Alert a:alerts){
            require(a!=null&&a.key()!=null&&a.key().length()<=220&&a.title()!=null&&a.title().length()<=140
                &&a.detail()!=null&&a.detail().length()<=350,"提醒摘要无效");
            if(s.alerts.stream().anyMatch(x->x.equals(a)))continue;
            s.alerts.removeIf(x->x.key().equals(a.key()));
            s.alerts.add(0,a);
        }
        if(s.alerts.size()>80)s.alerts.subList(80,s.alerts.size()).clear();
        for(Health h:values(patch.health(),12)){
            require(h!=null&&h.score()>=0&&h.score()<=100&&h.cycleStart()!=null&&h.cycleEnd()!=null
                &&(h.cycleStart()+"-"+h.cycleEnd()).equals(h.id())&&h.generatedAt()!=null&&h.generatedAt().length()<=40
                &&h.spent()!=null&&h.budget()!=null&&h.spent().precision()<=18&&h.budget().precision()<=18,"报告摘要无效");
            Instant time=Instant.parse(h.generatedAt());
            if(s.health.stream().anyMatch(x->x.id().equals(h.id())&&!time.isAfter(Instant.parse(x.generatedAt()))))continue;
            s.health.removeIf(x->x.id().equals(h.id()));s.health.add(h);
        }
        s.health.sort(Comparator.comparing(Health::cycleStart).reversed());
        if(s.health.size()>12)s.health.subList(12,s.health.size()).clear();
        long now=System.currentTimeMillis();
        boolean notify=Boolean.TRUE.equals(patch.claim())&&s.hours>0&&now-s.last>=s.hours*3600000L
                &&alerts.stream().anyMatch(a->!s.hidden.contains(a.key())&&!s.seen.contains(a.key()));
        if(notify)s.last=now;
        long version=doc.version();
        if(version==0||!previous.equals(mapper.writeValueAsString(s)))version=planning.save(doc.key(),version,s);
        return new Result(version,s,notify);
    }
    public List<Snapshot> snapshots(Integer id){
        String sql="SELECT p.payload FROM planning_record p JOIN flow f ON p.record_key=CONCAT('sync:r:',f.id) WHERE p.record_key LIKE 'sync:r:%' AND p.version>0";
        if(id!=null)sql+=" AND f.id=?";
        return db.query(sql+" ORDER BY f.id DESC LIMIT 100",(rs,i)->{
            try{return mapper.readValue(rs.getString(1),Snapshot.class);}
            catch(Exception ex){throw new IllegalStateException(ex);}
        },id==null?new Object[0]:new Object[]{id});
    }
    @Transactional(rollbackFor=Exception.class)
    public Snapshot capture(Snapshot input)throws Exception{
        require(input.id()>0&&input.lines()!=null&&!input.lines().isEmpty()&&input.lines().size()<=6
                &&input.lines().stream().allMatch(l->l!=null&&!l.isBlank()&&l.length()<=400),"记账快照无效");
        require(db.queryForObject("SELECT COUNT(*) FROM flow WHERE id=?",Integer.class,input.id())==1,"流水不存在");
        var doc=planning.locked("sync:r:"+input.id());
        if(doc.version()>0)return mapper.treeToValue(doc.value(),Snapshot.class);
        Snapshot result=new Snapshot(input.id(),input.lines(),Instant.now().toString());
        planning.save(doc.key(),0,result);
        return result;
    }
}
