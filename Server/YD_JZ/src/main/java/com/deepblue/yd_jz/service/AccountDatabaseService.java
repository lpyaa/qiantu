package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.config.AccountDataSourceConfig.AccountDataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Service;
import java.sql.Connection;
import java.util.UUID;

@Service
public class AccountDatabaseService {
    private final AccountDataSource dataSource;
    public AccountDatabaseService(AccountDataSource dataSource) { this.dataSource = dataSource; }
    public String create() {
        String catalog = "ea_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection c = dataSource.primaryConnection()) {
            c.createStatement().execute("CREATE DATABASE `" + catalog + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
            c.setCatalog(catalog);
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db/account-baseline.sql"), StandardCharsets.UTF_8));
            migrate(c);
            return catalog;
        } catch (Exception e) {
            // An incomplete schema is never published in the account registry.
            throw new IllegalStateException("创建独立账本失败，请检查数据库建库权限", e);
        }
    }
    public void migrate(String catalog) {
        if (!catalog.matches("ea_[a-f0-9]{32}")) throw new IllegalArgumentException("账户数据库标识无效");
        try (Connection c = dataSource.primaryConnection()) {
            c.setCatalog(catalog);
            migrate(c);
        } catch (Exception e) { throw new IllegalStateException("账户账本升级失败", e); }
    }
    private void migrate(Connection c) throws Exception {
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(new SingleConnectionDataSource(c, true));
        migration.setChangeLog("classpath:/db/changelog/db.changelog-master.yaml");
        migration.afterPropertiesSet();
    }
}
