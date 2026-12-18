package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.config.AccountContext;
import com.deepblue.yd_jz.utils.AuthUtils;
import org.springframework.stereotype.Service;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.slf4j.LoggerFactory;

@Service
public class AccountJobs implements ApplicationRunner {
    private final AuthUtils auth;
    private final AccountDatabaseService databases;
    public AccountJobs(AuthUtils auth, AccountDatabaseService databases) { this.auth = auth; this.databases = databases; }
    @Override public void run(ApplicationArguments args) {
        for (var account : auth.allAccounts()) if (account.getCatalog() != null) databases.migrate(account.getCatalog());
    }
    public void forEach(Runnable action) {
        var previous = AccountContext.get();
        try {
            var accounts = auth.allAccounts();
            if (accounts.isEmpty()) { AccountContext.clear(); action.run(); }
            for (var account : accounts) {
                AccountContext.set(account);
                try { action.run(); }
                catch (Exception e) { LoggerFactory.getLogger(AccountJobs.class).error("账户任务执行失败", e); }
            }
        } finally { AccountContext.set(previous); }
    }
}
