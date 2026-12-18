package com.deepblue.yd_jz.entity;

import lombok.Data;

@Data
public class Flow {
    private int id;
    private String fDate;
    private String money;
    private int typeId;
    private int actionId;
    private boolean exempt;
    private Integer accountId;
    private Integer accountToId;
    private String occurredAt;
    private String note;
    private boolean collect;
    private boolean excludeFromBudget;
    private boolean excludeFromStatistics;
    private boolean reimbursable;
    private String counterparty;
    private String tags;
    private String financialDetails;
    private String fCreateDate;
    private String from;

}
