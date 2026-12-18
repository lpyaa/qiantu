package com.deepblue.yd_jz.config;

import com.deepblue.yd_jz.entity.Auth;
import java.io.File;

/** Request/job identity. Always cleared in a finally block, never inherited by worker threads. */
public final class AccountContext {
    private static final ThreadLocal<Auth> CURRENT = new ThreadLocal<>();
    private AccountContext() {}
    public static Auth get() { return CURRENT.get(); }
    public static void set(Auth auth) { if (auth == null) CURRENT.remove(); else CURRENT.set(auth); }
    public static void clear() { CURRENT.remove(); }
    public static String folder(String base) {
        Auth auth = get();
        File directory = auth == null || auth.getCatalog() == null
                ? new File(base) : new File(base, auth.getCatalog());
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IllegalStateException("无法创建账户文件目录");
        return directory.getAbsolutePath() + File.separator;
    }
}
