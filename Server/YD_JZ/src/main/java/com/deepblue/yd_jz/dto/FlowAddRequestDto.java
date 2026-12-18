package com.deepblue.yd_jz.dto;

import java.util.List;

public class FlowAddRequestDto {

    private Boolean excludeFromBudget;
    public Boolean getExcludeFromBudget() { return excludeFromBudget; }
    public void setExcludeFromBudget(Boolean value) { excludeFromBudget = value; }
    private Boolean excludeFromStatistics;
    public Boolean getExcludeFromStatistics() { return excludeFromStatistics; }
    public void setExcludeFromStatistics(Boolean value) { excludeFromStatistics = value; }
    private Boolean reimbursable;
    public Boolean getReimbursable() { return reimbursable; }
    public void setReimbursable(Boolean value) { reimbursable = value; }
    private String counterparty;
    public String getCounterparty() { return counterparty; }
    public void setCounterparty(String value) { counterparty = value; }
    private String tags;
    public String getTags() { return tags; }
    public void setTags(String value) { tags = value; }

    private String financialDetails;
    public String getFinancialDetails() { return financialDetails; }
    public void setFinancialDetails(String value) { financialDetails = value; }

    private String money;
    private String fDate;
    private String createDate;
    private int actionId;
    private Integer accountId;
    private Integer accountToId;
    private String occurredAt;
    private int typeId;
    private boolean isCollect;
    private String note;
    private String from;
    private List<String> images;

    public String getMoney() {
        return money;
    }

    public void setMoney(String money) {
        this.money = money;
    }

    public String getfDate() {
        return fDate;
    }

    public void setfDate(String fDate) {
        this.fDate = fDate;
    }

    public String getCreateDate() {
        return createDate;
    }

    public void setCreateDate(String createDate) {
        this.createDate = createDate;
    }

    public int getActionId() {
        return actionId;
    }

    public void setActionId(int actionId) {
        this.actionId = actionId;
    }

    public Integer getAccountId() {
        return accountId;
    }

    public void setAccountId(Integer accountId) {
        this.accountId = accountId;
    }

    public Integer getAccountToId() {
        return accountToId;
    }

    public void setAccountToId(Integer accountToId) {
        this.accountToId = accountToId;
    }

    public String getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(String occurredAt) {
        this.occurredAt = occurredAt;
    }

    public int getTypeId() {
        return typeId;
    }

    public void setTypeId(int typeId) {
        this.typeId = typeId;
    }

    public boolean isCollect() {
        return isCollect;
    }

    public void setCollect(boolean collect) {
        isCollect = collect;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public List<String> getImages() {
        return images;
    }

    public void setImages(List<String> images) {
        this.images = images;
    }

    @Override
    public String toString() {
        return "FlowAddRequestDto{" +
                "money='" + money + '\'' +
                ", fDate='" + fDate + '\'' +
                ", createDate='" + createDate + '\'' +
                ", actionId=" + actionId +
                ", accountId=" + accountId +
                ", accountToId=" + accountToId +
                ", typeId=" + typeId +
                ", isCollect=" + isCollect +
                ", note='" + note + '\'' +
                ", from='" + from + '\'' +
                ", images=" + images +
                '}';
    }
}
