package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.exception.ErrorCode;
import com.deepblue.yd_jz.utils.AuthUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class FinanceReadingService {
    public record ArticleInfo(String key, String title, String source, String url) {}
    public record Note(String id, String blockKey, int startOffset, int endOffset, String quote, String note, String color, long createdAt) {}
    public record NoteInput(String blockKey, int startOffset, int endOffset, String quote, String note, String color) {}
    public record Comment(String id, String content, String author, boolean mine, long createdAt) {}
    public record State(boolean favorite, List<Note> notes, List<Comment> comments) {}
    public record Saved(ArticleInfo article, boolean favorite, int noteCount, long updatedAt) {}
    private static final Map<String,String> LESSONS = Map.of(
            "budget", "理财的第一步：看懂自己的收支", "emergency", "应急资金：给生活留一层缓冲",
            "compound", "单利、复利与年化收益率", "risk", "收益、风险和流动性，如何一起看",
            "fund", "基金入门：份额、净值与费用", "fraud", "识别“保本高收益”等常见陷阱");
    private final JdbcTemplate jdbc;
    private final FinanceNewsService news;
    private final AuthUtils auth;
    public FinanceReadingService(JdbcTemplate jdbc, FinanceNewsService news, AuthUtils auth) { this.jdbc=jdbc; this.news=news; this.auth=auth; }

    // 当前应用使用一个账本账户；基于账户名而非会轮换的登录 token 确定稳定归属。
    private String owner() {
        var account = auth.getAuth();
        String name = account == null ? "local-ledger" : "account:" + account.getUsername();
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new BusinessException(ErrorCode.PARAM_INVALID, message);
    }
    static void validateKey(String key) {
        require(key != null && (key.startsWith("local:") && LESSONS.containsKey(key.substring(6))
                || key.matches("external:[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")), "文章标识无效");
    }
    private ArticleInfo info(String key) {
        validateKey(key);
        List<ArticleInfo> saved = jdbc.query("SELECT article_key,title,source,url FROM finance_reading_article WHERE article_key=?",
                (r,i) -> new ArticleInfo(r.getString(1),r.getString(2),r.getString(3),r.getString(4)),key);
        if (!saved.isEmpty()) return saved.get(0);
        if (key.startsWith("local:")) return new ArticleInfo(key,LESSONS.get(key.substring(6)),"钱途 站内知识","");
        var article = news.getArticle(key.substring(9)).article();
        return new ArticleInfo(key,article.title(),article.source(),article.url());
    }
    private void lockArticle(ArticleInfo article) {
        jdbc.update("INSERT IGNORE INTO finance_reading_article(article_key,title,source,url,created_at) VALUES(?,?,?,?,?)",
                article.key(),article.title(),article.source(),article.url(),System.currentTimeMillis());
        jdbc.queryForObject("SELECT article_key FROM finance_reading_article WHERE article_key=? FOR UPDATE",String.class,article.key());
    }
    private void touch(String owner, String key) {
        jdbc.update("INSERT INTO finance_reading_save(owner,article_key,favorite,updated_at) VALUES(?,?,FALSE,?) ON DUPLICATE KEY UPDATE updated_at=VALUES(updated_at)",owner,key,System.currentTimeMillis());
    }
    public State state(String key) {
        validateKey(key); String me=owner();
        boolean favorite = !jdbc.queryForList("SELECT article_key FROM finance_reading_save WHERE owner=? AND article_key=? AND favorite=TRUE",String.class,me,key).isEmpty();
        var notes=jdbc.query("SELECT * FROM finance_reading_note WHERE owner=? AND article_key=? ORDER BY created_at,id",
                (r,i)->new Note(r.getString("id"),r.getString("block_key"),r.getInt("start_offset"),r.getInt("end_offset"),r.getString("quote"),r.getString("note"),r.getString("color"),r.getLong("created_at")),me,key);
        var comments=jdbc.query("SELECT * FROM finance_reading_comment WHERE article_key=? ORDER BY created_at DESC,id LIMIT 500",
                (r,i)->new Comment(r.getString("id"),r.getString("content"),"读者"+r.getString("owner").substring(0,6),me.equals(r.getString("owner")),r.getLong("created_at")),key);
        return new State(favorite,notes,comments);
    }
    public List<Saved> collection() {
        String me=owner();
        return jdbc.query("SELECT a.*,s.favorite,s.updated_at,(SELECT COUNT(*) FROM finance_reading_note n WHERE n.owner=s.owner AND n.article_key=s.article_key) AS note_count FROM finance_reading_save s JOIN finance_reading_article a ON a.article_key=s.article_key WHERE s.owner=? AND (s.favorite=TRUE OR EXISTS (SELECT 1 FROM finance_reading_note n WHERE n.owner=s.owner AND n.article_key=s.article_key)) ORDER BY s.updated_at DESC LIMIT 500",
                (r,i)->new Saved(new ArticleInfo(r.getString("article_key"),r.getString("title"),r.getString("source"),r.getString("url")),r.getBoolean("favorite"),r.getInt("note_count"),r.getLong("updated_at")),me);
    }
    @Transactional
    public void favorite(String key, boolean value) {
        ArticleInfo article=info(key); String me=owner(); lockArticle(article); touch(me,key);
        jdbc.update("UPDATE finance_reading_save SET favorite=? WHERE owner=? AND article_key=?",value,me,key);
    }
    static void validateNote(NoteInput input) {
        require(input != null && input.blockKey()!=null && input.blockKey().matches("(?:external|local)-[0-9]{1,4}"),"请在正文段落内选择文字");
        require(input.quote()!=null && !input.quote().isBlank() && input.quote().length()<=2000,"每条高亮需为 1 至 2000 字");
        require(input.startOffset()>=0 && input.endOffset()>input.startOffset() && input.endOffset()<=100000
                && input.endOffset()-input.startOffset()==input.quote().length(),"高亮位置无效，请重新选择文字");
        require(input.note()!=null && input.note().length()<=2000,"笔记最多 2000 字");
        require(input.color()!=null && Set.of("yellow","green","blue").contains(input.color()),"高亮颜色无效");
    }
    @Transactional
    public void saveNote(String key, NoteInput input, String id) {
        validateKey(key); validateNote(input); ArticleInfo article=info(key); String me=owner();
        if (key.startsWith("external:")) {
            var blocks=news.getArticle(key.substring(9)).blocks();
            require(input.blockKey().startsWith("external-"),"高亮位置无效");
            int index=Integer.parseInt(input.blockKey().substring(9));
            require(index<blocks.size() && !blocks.get(index).type().equals("image"),"高亮段落已变化，请刷新正文");
            String text=blocks.get(index).text();
            require(input.endOffset()<=text.length() && text.substring(input.startOffset(),input.endOffset()).equals(input.quote()),"原文已变化，请重新选择文字");
        } else require(input.blockKey().startsWith("local-"),"高亮位置无效");
        lockArticle(article);
        if (id==null) {
            require(jdbc.queryForObject("SELECT COUNT(*) FROM finance_reading_note WHERE owner=? AND article_key=?",Integer.class,me,key)<200,"每篇文章最多保存 200 条高亮笔记");
            jdbc.update("INSERT INTO finance_reading_note(id,owner,article_key,block_key,start_offset,end_offset,quote,note,color,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    UUID.randomUUID().toString(),me,key,input.blockKey(),input.startOffset(),input.endOffset(),input.quote(),input.note().strip(),input.color(),System.currentTimeMillis(),System.currentTimeMillis());
        } else {
            require(jdbc.update("UPDATE finance_reading_note SET note=?,color=?,updated_at=? WHERE id=? AND owner=? AND article_key=? AND block_key=? AND start_offset=? AND end_offset=? AND quote=?",
                    input.note().strip(),input.color(),System.currentTimeMillis(),id,me,key,input.blockKey(),input.startOffset(),input.endOffset(),input.quote())==1,"只能修改自己的笔记，原文位置不可更改");
        }
        touch(me,key);
    }
    @Transactional
    public void deleteNote(String key,String id) {
        validateKey(key);String me=owner();
        require(jdbc.update("DELETE FROM finance_reading_note WHERE id=? AND owner=? AND article_key=?",id,me,key)==1,"笔记不存在或不属于当前账户");
        touch(me,key);
    }
    @Transactional
    public void comment(String key,String content) {
        require(content!=null && !content.isBlank() && content.strip().length()<=1000,"评论需为 1 至 1000 字");
        ArticleInfo article=info(key);String me=owner();lockArticle(article);
        require(jdbc.queryForObject("SELECT COUNT(*) FROM finance_reading_comment WHERE article_key=?",Integer.class,key)<500,"该文章评论已达 500 条上限");
        jdbc.update("INSERT INTO finance_reading_comment(id,owner,article_key,content,created_at) VALUES(?,?,?,?,?)",UUID.randomUUID().toString(),me,key,content.strip(),System.currentTimeMillis());
    }
    @Transactional
    public void deleteComment(String key,String id) {
        validateKey(key);
        require(jdbc.update("DELETE FROM finance_reading_comment WHERE id=? AND owner=? AND article_key=?",id,owner(),key)==1,"只能删除自己发表的评论");
    }
}
