package com.deepblue.yd_jz.dto;

import com.deepblue.yd_jz.entity.Account;
import com.deepblue.yd_jz.entity.Action;
import lombok.Data;
import java.util.List;

@Data
public class FlowSingleResponseDto {
    private int id;
    private String money;
    private String fDate;
    private String occurredAt;
    private Action action;
    private Account account;
    private Account accountTo;
    private TypeListResponseDto type;
    private boolean isCollect;
    private String note;
    private boolean excludeFromBudget;
    private boolean excludeFromStatistics;
    private boolean reimbursable;
    private String counterparty;
    private String tags;
    private String financialDetails;
    private String from;
    private List<String> images;

}
