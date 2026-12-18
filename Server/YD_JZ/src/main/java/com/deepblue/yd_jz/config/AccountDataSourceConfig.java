package com.deepblue.yd_jz.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.AbstractDataSource;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/** Both JPA, MyBatis and JdbcTemplate use this same account-scoped connection pool. */
@Configuration
public class AccountDataSourceConfig {
    @Bean(destroyMethod = "close")
    @ConfigurationProperties("spring.datasource.hikari")
    public AccountDataSource dataSource(DataSourceProperties properties) {
        return new AccountDataSource(properties.initializeDataSourceBuilder().type(HikariDataSource.class).build());
    }

    public static class AccountDataSource extends AbstractDataSource implements AutoCloseable {
        private final HikariDataSource pool;
        private volatile String primaryCatalog;
        public AccountDataSource(HikariDataSource pool) { this.pool = pool; }
        public Connection primaryConnection() throws SQLException {
            Connection c = pool.getConnection();
            if (primaryCatalog == null) synchronized (this) {
                if (primaryCatalog == null) primaryCatalog = c.getCatalog();
            }
            c.setCatalog(primaryCatalog);
            return c;
        }
        @Override public Connection getConnection() throws SQLException {
            Connection c = primaryConnection();
            try {
                var auth = AccountContext.get();
                if (auth != null && auth.getCatalog() != null) c.setCatalog(auth.getCatalog());
                return c;
            } catch (SQLException e) { c.close(); throw e; }
        }
        @Override public Connection getConnection(String username, String password) throws SQLException { return getConnection(); }
        // Configuration binding delegates Hikari settings without exposing another DataSource bean.
        public void setMaximumPoolSize(int n) { pool.setMaximumPoolSize(n); }
        public void setMinimumIdle(int n) { pool.setMinimumIdle(n); }
        public void setMaxLifetime(long n) { pool.setMaxLifetime(n); }
        public void setKeepaliveTime(long n) { pool.setKeepaliveTime(n); }
        public void setConnectionTimeout(long n) { pool.setConnectionTimeout(n); }
        @Override public void close() { pool.close(); }
    }
}
