package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.config.AccountContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.deepblue.yd_jz.service.DecisionRules.require;

@Service
public class ProfileService {
    public record Profile(String nickname, String avatar, String bio, String goal) {}
    private final JdbcTemplate jdbc;
    public ProfileService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private String key() {
        var auth = AccountContext.get();
        require(auth != null, "请先登录");
        return Objects.requireNonNullElse(auth.getCatalog(), "legacy");
    }

    public String member() {
        return jdbc.queryForObject("SELECT member_id FROM account_profile WHERE account_key=?", String.class, key());
    }

    private Profile read() {
        return jdbc.queryForObject("SELECT nickname,avatar,bio,goal FROM account_profile WHERE account_key=?",
                (rs,i) -> new Profile(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4)), key());
    }

    // Only the first initialization may adopt a browser identity from this account's ledger.
    @Transactional
    public Profile current(String legacyToken) {
        String account = key();
        if (jdbc.queryForObject("SELECT COUNT(*) FROM account_profile WHERE account_key=?", Integer.class, account) > 0)
            return read();
        String id = UUID.randomUUID().toString();
        String name = AccountContext.get().getUsername();
        if (legacyToken != null && legacyToken.matches("[a-f0-9]{64}")) {
            String old;
            try {
                old = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(legacyToken.getBytes(StandardCharsets.UTF_8)));
            } catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
            var names = jdbc.queryForList("SELECT nickname FROM decision_member WHERE id=?", String.class, old);
            if (!names.isEmpty()) {
                id = old;
                if (!names.get(0).equals("理性消费者" + old.substring(0,6))) name = names.get(0);
            }
        }
        jdbc.update("INSERT INTO account_profile(account_key,member_id,nickname,avatar,bio,goal) VALUES(?,?,?,'','','') ON DUPLICATE KEY UPDATE account_key=account_key", account,id,name);
        return jdbc.queryForObject("SELECT nickname,avatar,bio,goal FROM account_profile WHERE account_key=? FOR UPDATE",
                (rs,i) -> new Profile(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4)), account);
    }

    static Profile validate(Profile p) {
        require(p != null && p.nickname()!=null && !p.nickname().isBlank() && p.nickname().strip().length()<=24, "昵称需为 1 至 24 个字符");
        require(p.bio()!=null && p.bio().length()<=100 && p.goal()!=null && p.goal().length()<=80, "个人资料过长");
        String image = p.avatar();
        require(image!=null && (image.isEmpty() || (image.length()<=90000 && image.startsWith("data:image/jpeg;base64,/9j/") &&
                image.substring(23).matches("[a-zA-Z0-9+/]+={0,2}"))), "头像格式或大小不正确");
        return new Profile(p.nickname().strip(), image, p.bio().strip(), p.goal().strip());
    }

    @Transactional
    public Profile save(Profile input) {
        var p = validate(input);
        jdbc.update("UPDATE account_profile SET nickname=?,avatar=?,bio=?,goal=? WHERE account_key=?",
                p.nickname(),p.avatar(),p.bio(),p.goal(),key());
        return read();
    }
}
