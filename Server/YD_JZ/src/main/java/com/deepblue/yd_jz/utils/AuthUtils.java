package com.deepblue.yd_jz.utils;

import com.deepblue.yd_jz.config.AccountContext;
import com.deepblue.yd_jz.entity.Auth;
import com.deepblue.yd_jz.service.AuthConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Stream;

@Component
public class AuthUtils {
    private static final Object FILE_LOCK = new Object();
    @Value("${auth.folder}") private String authFolder;
    @Autowired private AuthConfigService authConfigService;
    public Auth getAuth() { return AccountContext.get() != null ? AccountContext.get() : read(Path.of(authFolder, "secret.key")); }
    public Auth getAuth(String username) {
        return allAccounts().stream().filter(a -> Objects.equals(a.getUsername(), username)).findFirst().orElse(null);
    }
    public List<Auth> allAccounts() {
        synchronized (FILE_LOCK) {
            List<Auth> accounts = new ArrayList<>();
            Auth legacy = read(Path.of(authFolder, "secret.key"));
            if (legacy != null) accounts.add(legacy);
            Path users = Path.of(authFolder, "users");
            if (Files.isDirectory(users)) try (Stream<Path> files = Files.list(users)) {
                files.filter(p -> p.getFileName().toString().endsWith(".key")).forEach(p -> {
                    Auth a = read(p);
                    if (a != null) accounts.add(a);
                });
            } catch (Exception e) { throw new IllegalStateException("读取账户列表失败", e); }
            return accounts;
        }
    }
    private Auth read(Path path) {
        if (!Files.exists(path)) return null;
        try {
            Auth a = Auth.decode(Files.readString(path, StandardCharsets.UTF_8).trim());
            if (a == null || a.getUsername() == null) throw new IllegalStateException("认证文件内容无效");
            return a;
        } catch (Exception e) { throw new IllegalStateException("读取认证文件失败，请检查文件内容和权限", e); }
    }
    public Auth findByToken(String token) {
        if (token == null || token.isBlank()) return null;
        return allAccounts().stream().filter(a -> token.equals(a.getToken()) && a.getExpireTime() > System.currentTimeMillis()).findFirst().orElse(null);
    }
    public int isAuth(String token) {
        Auth a = findByToken(token);
        if (a == null) return allAccounts().isEmpty() ? 418 : 401;
        long duration = authConfigService.getTokenExpiredMinutes() * 60_000L;
        if (a.getExpireTime() - System.currentTimeMillis() < duration / 2) {
            synchronized (FILE_LOCK) {
                Auth current = getAuth(a.getUsername());
                if (current == null || !Objects.equals(current.getToken(), token)) return 401;
                current.setExpireTime(System.currentTimeMillis() + duration);
                saveAuth(current);
            }
        }
        return 200;
    }
    public void saveAuth(Auth auth) {
        synchronized (FILE_LOCK) {
            try {
                Path target = auth.getCatalog() == null ? Path.of(authFolder, "secret.key")
                        : Path.of(authFolder, "users", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(auth.getUsername().getBytes(StandardCharsets.UTF_8))) + ".key");
                Files.createDirectories(target.getParent());
                Path temporary = Files.createTempFile(target.getParent(), "auth-", ".tmp");
                try {
                    Files.writeString(temporary, auth.encode(), StandardCharsets.UTF_8);
                    try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                    catch (AtomicMoveNotSupportedException e) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
                } finally { Files.deleteIfExists(temporary); }
            } catch (Exception e) { throw new IllegalStateException("保存账户失败，请检查认证目录写入权限", e); }
        }
    }
}
