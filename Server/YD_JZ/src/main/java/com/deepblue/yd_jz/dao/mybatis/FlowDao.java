package com.deepblue.yd_jz.dao.mybatis;

import com.deepblue.yd_jz.entity.Flow;
import com.deepblue.yd_jz.entity.FlowType;
import com.deepblue.yd_jz.entity.FlowYear;
import org.apache.ibatis.annotations.*;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public interface FlowDao {
    @Update("UPDATE budget_planned_expense SET flow_id=NULL,completed=FALSE WHERE flow_id=#{id}")
    void reopenLinkedPlan(@Param("id") int id);

    @Select("SELECT COUNT(*) FROM budget_planned_expense WHERE flow_id=#{id}")
    int linkedPlans(@Param("id") int id);


    @Insert("insert into flow (" +
            "f_date," +
            "occurred_at," +
            "money," +
            "type_id,action_id," +
            "exempt,note," +
            "f_create_date," +
            "account_id," +
            "account_to_id," +
            "exclude_from_budget,exclude_statistics,reimbursable,counterparty,tags,financial_details," +
            "collect," +
            "from_source) values (" +
            "#{flow.fDate}," +
            "#{flow.occurredAt}," +
            "#{flow.money}," +
            "#{flow.typeId},#{flow.actionId}," +
            "#{flow.exempt},#{flow.note}," +
            "#{flow.fCreateDate}," +
            "#{flow.accountId}," +
            "#{flow.accountToId}," +
            "#{flow.excludeFromBudget},#{flow.excludeFromStatistics},#{flow.reimbursable},#{flow.counterparty},#{flow.tags},#{flow.financialDetails}," +
            "#{flow.collect}," +
            "#{flow.from})")
    @Options(useGeneratedKeys = true, keyProperty = "flow.id")
    void addFlow(@Param("flow") Flow flow);

    @Select("select *, exclude_statistics as excludeFromStatistics, from_source as `from` from flow where id = #{id} ")
    List<Flow> queryFlowById(@Param("id") int id);

    @Update("update flow set f_date= #{flow.fDate}, occurred_at=#{flow.occurredAt}, " +
            "money = #{flow.money}," +
            "type_id = #{flow.typeId}, action_id = #{flow.actionId}, " +
            "exempt = #{flow.exempt} , note = #{flow.note}," +
            "f_create_date=#{flow.fCreateDate}," +
            "account_id=#{flow.accountId}," +
            "account_to_id = #{flow.accountToId}," +
            "exclude_from_budget=#{flow.excludeFromBudget},exclude_statistics=#{flow.excludeFromStatistics},reimbursable=#{flow.reimbursable},counterparty=#{flow.counterparty},tags=#{flow.tags},financial_details=#{flow.financialDetails}," +
            "collect =#{flow.collect}," +
            "from_source = #{flow.from}" +
            " where id = #{flow.id} ")
    void updateFlow(@Param("flow") Flow flow);
    @Update("update flow set collect =#{collect} where id = #{id}")
    void collectFlowById(@Param("id") int id,@Param("collect") int collect);

    @SelectProvider(type = FlowSelectProvider.class, method = "getFlowByMain")
    List<Map<String,Object>> getFlowByMain(@Param("handle") int handle,  int order, @Param("date") String date);

    @SelectProvider(type = FlowSelectProvider.class,method = "getFlowByScreen")
    List<Map<String,Object>> getFlowByScreen(int handle, int account, String startDate, String endDate, boolean isSingleMonth,boolean isCollect,String note);

    @Delete("delete from flow where id = #{id}")
    void deleteFlowById(@Param("id") int id);

    @Delete("update flow set collect = #{collect} where id = #{id} ")
    void updateFlowCollect(@Param("id") int id,@Param("collect") int collect);

    @SelectProvider(type = FlowSelectProvider.class, method = "getYearlySummary")
    FlowYear getYearlySummary(@Param("year")  int year);


    @Select("SELECT t.id, t.t_name, t.parent, SUM(CAST(f.money AS DECIMAL(10, 2))) AS money, tp.t_name as parentName " +
            "FROM flow f " +
            "JOIN type t ON f.type_id = t.id " +
            "LEFT JOIN type tp ON t.parent = tp.id " +  // 联接parent type
            "WHERE f.f_date LIKE #{datePattern} AND (f.account_to_id = 0 OR f.account_to_id IS NULL) AND COALESCE(f.exclude_statistics,0)=0 " +
            "GROUP BY t.id, t.t_name, t.parent, tp.t_name")
    List<FlowType> getFlowsByMonthAndType(@Param("datePattern") String datePattern);

    @SelectProvider(type = FlowSelectProvider.class, method = "getFlowsTypeByStartMonthAndEndMonth")
    List<FlowType> getFlowsTypeByStartMonthAndEndMonth(@Param("startMonth") String startMonth, @Param("endMonth") String endMonth);

}
