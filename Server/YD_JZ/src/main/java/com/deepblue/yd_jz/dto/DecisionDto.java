package com.deepblue.yd_jz.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 广场数据；参与者标识仅保存在服务端，返回视图时脱敏。 */
public class DecisionDto {
    public String id, owner, author, title = "", item = "", reason = "", alternative = "";
    public String type = "APPROVAL", rule = "SINGLE", currency = "CNY";
    public BigDecimal price;
    public int hours = 24, quota = 5;
    public long createdAt, deadline;
    public boolean draft;
    public List<String> tags = new ArrayList<>(), images = new ArrayList<>();
    public List<Option> options = new ArrayList<>();
    public List<Response> responses = new ArrayList<>();
    public List<Comment> comments = new ArrayList<>();
    public static class Option { public String label = ""; public BigDecimal price; }
    public static class Response { public String member, choice, note, author; public long time; }
    public static class Comment { public String member, author, text; public long time; }
}
