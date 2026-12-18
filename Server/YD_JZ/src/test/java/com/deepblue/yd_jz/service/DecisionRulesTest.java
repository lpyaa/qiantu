package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dto.DecisionDto;
import com.deepblue.yd_jz.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static com.deepblue.yd_jz.service.DecisionRules.*;
import static org.junit.jupiter.api.Assertions.*;

class DecisionRulesTest {
    DecisionDto post() {
        DecisionDto p = new DecisionDto(); p.owner="owner"; p.title="耳机"; p.item="耳机"; p.reason="工作需要";
        p.tags.add("数码"); p.price = new BigDecimal("200.00"); p.deadline=10000;
        return p;
    }
    void response(DecisionDto p, String member, String choice) { DecisionDto.Response r=new DecisionDto.Response();r.member=member;r.choice=choice;p.responses.add(r); }
    @Test void singleEndsAfterFirstResponse() { DecisionDto p=post(); assertFalse(closed(p,1)); response(p,"u1","NO"); assertTrue(closed(p,2)); assertEquals("已驳回",result(p,2)); assertThrows(BusinessException.class,()->canRespond(p,"u2","YES",3)); }
    @Test void quotaStopsAtThreshold() { DecisionDto p=post();p.rule="QUOTA";p.quota=3;response(p,"a","YES");response(p,"b","NO"); assertFalse(closed(p,1));response(p,"c","YES");assertTrue(closed(p,1));assertEquals("已通过",result(p,1)); }
    @Test void deadlineBoundaryAndTie() { DecisionDto p=post();p.rule="TIME";response(p,"a","YES");response(p,"b","NO");assertFalse(closed(p,9999));assertTrue(closed(p,10000));assertEquals("平票",result(p,10000)); }
    @Test void nobodyAndDraftDoNotBecomeApproval() { DecisionDto p=post();assertEquals("无人参与",result(p,10000));p.draft=true;assertFalse(closed(p,20000));assertEquals("草稿",result(p,20000)); }
    @Test void cannotVoteTwiceOrForOwnPost() { DecisionDto p=post();p.rule="TIME";assertThrows(BusinessException.class,()->canRespond(p,"owner","YES",1));response(p,"a","YES");assertThrows(BusinessException.class,()->canRespond(p,"a","NO",2));canRespond(p,"b","YES",2); }
    @Test void choiceMustExist() { DecisionDto p=post();p.type="POLL";p.rule="TIME";DecisionDto.Option a=new DecisionDto.Option();a.label="A";DecisionDto.Option b=new DecisionDto.Option();b.label="B";p.options=List.of(a,b);canRespond(p,"a","1",1);assertThrows(BusinessException.class,()->canRespond(p,"a","2",1));assertThrows(BusinessException.class,()->canRespond(p,"a","YES",1));response(p,"a","1");assertEquals("票选：B",result(p,10000)); }
    @Test void publicationRequiresReasonTagsAndPrice() { DecisionDto p=post();validate(p);p.reason=" ";assertThrows(BusinessException.class,()->validate(p));p.draft=true;validate(p);p.price=new BigDecimal("-1");assertThrows(BusinessException.class,()->validate(p)); }
    @Test void enforceLimitsAndUniqueOptions() { DecisionDto p=post();p.tags=List.of("生活","数码","食物","学习");assertThrows(BusinessException.class,()->validate(p));p.tags=List.of("数码");p.price=new BigDecimal("1.001");assertThrows(BusinessException.class,()->validate(p));p.price=BigDecimal.ONE;p.type="POLL";p.rule="TIME";DecisionDto.Option a=new DecisionDto.Option();a.label="同款";DecisionDto.Option b=new DecisionDto.Option();b.label=" 同款 ";p.options=List.of(a,b);assertThrows(BusinessException.class,()->validate(p)); }
}
