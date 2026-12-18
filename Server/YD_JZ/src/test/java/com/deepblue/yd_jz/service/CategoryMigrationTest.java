package com.deepblue.yd_jz.service;

import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CategoryMigrationTest {
    /** 只在随机创建的临时库验证升级，不接触现有账本，结束后删除临时库。 */
    @Test @EnabledIfSystemProperty(named="bookkeeping.migration.integration", matches="true")
    void initializesIconsAndDefaultsWithoutDuplicatesOrRestoringDisabledCategories() throws Exception {
        Properties config = new Properties();
        try (var input = Files.newInputStream(Path.of("src/main/resources/application-local.properties"))) { config.load(input); }
        String catalog = "ea_category_test_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(config.getProperty("spring.datasource.url"), config.getProperty("spring.datasource.username"), config.getProperty("spring.datasource.password"))) {
            String originalCatalog = connection.getCatalog();
            var statement = connection.createStatement();
            statement.execute("CREATE DATABASE `" + catalog + "` CHARACTER SET utf8mb4");
            try {
                connection.setCatalog(catalog);
                var dataSource = new SingleConnectionDataSource(connection, true);
                var jdbc = new JdbcTemplate(dataSource);
                jdbc.execute("CREATE TABLE action (id INT PRIMARY KEY, handle INT, exempt BOOLEAN, a_disable BOOLEAN)");
                jdbc.execute("CREATE TABLE type (id INT AUTO_INCREMENT PRIMARY KEY, t_name VARCHAR(50), parent INT DEFAULT -1, action_id INT, analysis_disable BOOLEAN, archive BOOLEAN, t_disable BOOLEAN, has_child BOOLEAN)");
                jdbc.update("INSERT INTO action VALUES (15,0,0,0),(16,1,0,0),(17,2,0,0)");
                jdbc.update("INSERT INTO type(t_name,parent,action_id,t_disable,archive) VALUES ('餐饮',-1,16,0,0),('住房',-1,16,1,0)");
                var migration = new SpringLiquibase();
                migration.setDataSource(dataSource);
                migration.setChangeLog("classpath:/db/changelog/category-icons.yaml");
                migration.afterPropertiesSet();
                int count = jdbc.queryForObject("SELECT COUNT(*) FROM type", Integer.class);
                assertTrue(count > 50);
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM type WHERE t_name='餐饮' AND parent=-1", Integer.class));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM type WHERE parent=2", Integer.class));
                assertEquals("🍱", jdbc.queryForObject("SELECT icon FROM type WHERE t_name='午餐'", String.class));
                assertEquals(16, jdbc.queryForObject("SELECT action_id FROM type WHERE t_name='午餐'", Integer.class));
                ScriptUtils.executeSqlScript(connection, new EncodedResource(new ClassPathResource("db/changelog/category-defaults.sql"), StandardCharsets.UTF_8));
                assertEquals(count, jdbc.queryForObject("SELECT COUNT(*) FROM type", Integer.class));
                migration.afterPropertiesSet();
                assertEquals(count, jdbc.queryForObject("SELECT COUNT(*) FROM type", Integer.class));
            } finally {
                if (!catalog.matches("ea_category_test_[a-f0-9]{32}")) throw new IllegalStateException("Invalid test catalog");
                connection.setCatalog(originalCatalog);
                try (var cleanup = connection.createStatement()) { cleanup.execute("DROP DATABASE `" + catalog + "`"); }
            }
        }
    }
}
