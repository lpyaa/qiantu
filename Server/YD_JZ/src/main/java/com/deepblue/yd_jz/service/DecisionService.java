package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dto.DecisionDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.deepblue.yd_jz.service.DecisionRules.*;

@Service
public class DecisionService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ProfileService profiles;
    public DecisionService(JdbcTemplate jdbc, ObjectMapper json, ProfileService profiles) {
        this.jdbc = jdbc; this.json = json; this.profiles = profiles;
    }
    private String nickname(String id) {
        return jdbc.queryForObject("SELECT nickname FROM account_profile WHERE member_id=?", String.class, id);
    }
    private DecisionDto decode(String payload) {
        try { return json.readValue(payload, DecisionDto.class); }
        catch (Exception e) { throw new IllegalStateException("广场数据读取失败", e); }
    }
    private String encode(DecisionDto p) {
        try { return json.writeValueAsString(p); }
        catch (Exception e) { throw new IllegalStateException("广场数据保存失败", e); }
    }
    private DecisionDto get(String id, boolean lock) {
        List<String> rows = jdbc.queryForList("SELECT payload FROM decision_post WHERE id=?" + (lock ? " FOR UPDATE" : ""), String.class, id);
        require(!rows.isEmpty(), "决策不存在");
        return decode(rows.get(0));
    }
    private void write(DecisionDto p) { jdbc.update("UPDATE decision_post SET draft=?,payload=? WHERE id=?", p.draft, encode(p), p.id); }
    public List<Map<String, Object>> list() {
        String me = profiles.member();
        return jdbc.queryForList("SELECT payload FROM decision_post WHERE draft=FALSE OR owner=? ORDER BY created_at DESC LIMIT 200", String.class, me).stream().map(this::decode).map(p -> view(p, me)).toList();
    }
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> save(DecisionDto input, String id) {
        String me = profiles.member();
        validate(input);
        DecisionDto p;
        if (id == null) { p = new DecisionDto(); p.id = UUID.randomUUID().toString(); p.owner = me; p.author = nickname(me); p.createdAt = System.currentTimeMillis(); }
        else { p = get(id, true); require(me.equals(p.owner) && p.draft, "只能修改自己的草稿"); }
        p.title = input.title.trim(); p.type = input.type; p.item = input.item.trim(); p.price = input.price; p.currency = input.currency;
        p.reason = input.reason.trim(); p.alternative = input.alternative.trim(); p.tags = input.tags; p.images = input.images; p.options = input.options;
        p.rule = input.rule; p.quota = input.quota; p.hours = input.hours; p.draft = input.draft;
        if ("SINGLE".equals(p.rule)) p.hours = 24;
        p.deadline = System.currentTimeMillis() + p.hours * 3600000L;
        if (!p.draft) p.createdAt = System.currentTimeMillis();
        if (id == null) jdbc.update("INSERT INTO decision_post(id,owner,draft,created_at,payload) VALUES(?,?,?,?,?)", p.id, me, p.draft, p.createdAt, encode(p));
        else { write(p); jdbc.update("UPDATE decision_post SET created_at=? WHERE id=?", p.createdAt, p.id); }
        return view(p, me);
    }
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> respond(String id, String choice, String note) {
        String me = profiles.member();
        DecisionDto p = get(id, true);
        canRespond(p, me, choice, System.currentTimeMillis());
        require(note != null && note.length() <= 300, "审批意见最多 300 字");
        DecisionDto.Response r = new DecisionDto.Response(); r.member = me; r.author = nickname(me); r.choice = choice; r.note = note.trim(); r.time = System.currentTimeMillis();
        p.responses.add(r); write(p);
        return view(p, me);
    }
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> comment(String id, String text) {
        String me = profiles.member();
        require(text != null && !text.isBlank() && text.trim().length() <= 500, "评论需为 1 至 500 字");
        DecisionDto p = get(id, true); require(!p.draft, "草稿不能评论"); require(p.comments.size() < 1000, "评论已达上限");
        DecisionDto.Comment c = new DecisionDto.Comment(); c.member = me; c.author = nickname(me); c.text = text.trim(); c.time = System.currentTimeMillis();
        p.comments.add(c); write(p); return view(p, me);
    }
    @Transactional(rollbackFor = Exception.class)
    public void delete(String id) {
        String me = profiles.member(); DecisionDto p = get(id, true);
        require(me.equals(p.owner) && p.draft, "只能删除自己的草稿");
        jdbc.update("DELETE FROM decision_post WHERE id=?", id);
    }
    private Map<String, Object> view(DecisionDto p, String me) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", p.id); v.put("mine", me.equals(p.owner)); v.put("author", p.author); v.put("title", p.title); v.put("item", p.item);
        v.put("type", p.type); v.put("price", p.price); v.put("currency", p.currency); v.put("reason", p.reason); v.put("alternative", p.alternative);
        v.put("tags", p.tags); v.put("images", p.images); v.put("options", p.options); v.put("rule", p.rule); v.put("hours", p.hours); v.put("quota", p.quota);
        v.put("createdAt", p.createdAt); v.put("deadline", p.deadline); v.put("draft", p.draft); v.put("closed", closed(p, System.currentTimeMillis()));
        v.put("result", result(p, System.currentTimeMillis())); v.put("comments", p.comments.stream().map(c ->
            Map.of("author", c.author, "mine", me.equals(c.member), "text", c.text, "time", c.time)).toList());
        v.put("myChoice", p.responses.stream().filter(r -> me.equals(r.member)).map(r -> r.choice).findFirst().orElse(""));
        v.put("responses", p.responses.stream().map(r -> Map.of("author", r.author, "mine", me.equals(r.member), "choice", r.choice, "note", r.note, "time", r.time)).toList());
        return v;
    }
}
