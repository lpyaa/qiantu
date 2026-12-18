package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.config.AccountContext;
import com.deepblue.yd_jz.dto.AuthDto;
import com.deepblue.yd_jz.entity.Auth;
import com.deepblue.yd_jz.utils.AuthUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;

@Service
public class AuthService {
    @Autowired private AuthUtils authUtils;
    @Autowired private AuthConfigService authConfigService;
    @Autowired private AccountDatabaseService databases;
    public boolean verfiyAuthFiles() { return !authUtils.allAccounts().isEmpty(); }
    public synchronized AuthDto login(String username, String password) {
        Auth auth = authUtils.getAuth(username);
        if (auth == null || password == null || !matches(auth, password)) return null;
        Auth previous = AccountContext.get();
        AccountContext.set(auth);
        try {
            long minutes = authConfigService.getTokenExpiredMinutes();
            if (!authConfigService.isSingleLogin() && auth.getExpireTime() > System.currentTimeMillis())
                auth.setExpireTime(System.currentTimeMillis() + minutes * 60_000L);
            else auth.refreshToken(minutes);
            if (auth.getPasswordHash() == null) { auth.setPasswordHash(hash(password)); auth.setPasswordMD5(null); }
            authUtils.saveAuth(auth);
            return result(auth);
        } finally { AccountContext.set(previous); }
    }
    public synchronized AuthDto register(String username, String password) {
        if (username == null || !username.equals(username.trim()) || username.length() < 3 || username.length() > 10
                || username.chars().anyMatch(Character::isWhitespace))
            throw new IllegalArgumentException("用户名需为 3 至 10 位，且不能包含空格");
        if (password == null || !password.matches("[a-fA-F0-9]{32}"))
            throw new IllegalArgumentException("密码参数无效，请使用注册页面提交");
        if (authUtils.getAuth(username) != null) return null;
        Auth auth = new Auth();
        auth.setUsername(username);
        auth.setPasswordHash(hash(password));
        auth.setCatalog(databases.create());
        auth.refreshToken(30);
        authUtils.saveAuth(auth);
        return result(auth);
    }
    private AuthDto result(Auth auth) {
        AuthDto dto = new AuthDto();
        dto.setToken(auth.getToken());
        dto.setUsername(auth.getUsername());
        dto.setUserId(auth.getCatalog() == null ? "user_67ce21d6-a11c-4340-851b-7a8949906aa3" : auth.getCatalog());
        return dto;
    }
    public AuthDto current() { return result(Objects.requireNonNull(AccountContext.get())); }
    private boolean matches(Auth auth, String password) {
        if (auth.getPasswordHash() == null) return Objects.equals(auth.getPasswordMD5(), password);
        try {
            String[] parts = auth.getPasswordHash().split(":");
            return MessageDigest.isEqual(Base64.getDecoder().decode(parts[1]), derive(password, Base64.getDecoder().decode(parts[0])));
        } catch (Exception e) { return false; }
    }
    private String hash(String password) {
        byte[] salt = new byte[16]; new SecureRandom().nextBytes(salt);
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(derive(password, salt));
    }
    private byte[] derive(String password, byte[] salt) {
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(password.toCharArray(), salt, 210000, 256)).getEncoded(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
}
