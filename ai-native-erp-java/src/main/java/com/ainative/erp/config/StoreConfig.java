package com.ainative.erp.config;

import com.ainative.erp.infra.JsonStore;
import com.ainative.erp.infra.MysqlStore;
import com.ainative.erp.infra.RecordStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 存储模式切换：
 * <ul>
 *   <li>auto（默认）：检测到可用数据源则使用 MySQL，否则降级为 JSON 文件快照；</li>
 *   <li>mysql：强制 MySQL，连接失败直接报错，便于生产环境 fail-fast；</li>
 *   <li>file：强制 JSON 文件快照，保持原有零依赖演示模式。</li>
 * </ul>
 */
@Configuration
public class StoreConfig {

    private static final Logger log = LoggerFactory.getLogger(StoreConfig.class);

    /** 仅当显式配置了 spring.datasource.url 时才创建连接池，file 模式保持零依赖。 */
    @Bean
    @ConditionalOnProperty(name = "spring.datasource.url")
    public DataSource dataSource(@Value("${spring.datasource.url}") String url,
                                 @Value("${spring.datasource.username:root}") String username,
                                 @Value("${spring.datasource.password:}") String password,
                                 @Value("${spring.datasource.driver-class-name:com.mysql.cj.jdbc.Driver}") String driver,
                                 @Value("${spring.datasource.hikari.maximum-pool-size:10}") int maxPool,
                                 @Value("${spring.datasource.hikari.minimum-idle:2}") int minIdle,
                                 @Value("${spring.datasource.hikari.connection-timeout:3000}") long timeout) {
        // 目标库可能尚未创建：先用无库名的地址连接并 CREATE DATABASE IF NOT EXISTS，保证开箱即跑。
        ensureDatabase(url, username, password);
        HikariConfig config = new HikariConfig();
        config.setPoolName("ErpMySqlPool");
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setDriverClassName(driver);
        config.setMaximumPoolSize(maxPool);
        config.setMinimumIdle(minIdle);
        config.setConnectionTimeout(timeout);
        return new HikariDataSource(config);
    }

    @Bean
    @Primary
    public RecordStore recordStore(Environment env, ObjectProvider<DataSource> dataSourceProvider,
                                   ObjectMapper objectMapper) {
        String mode = env.getProperty("erp.store.type", "auto").trim().toLowerCase();
        DataSource dataSource = dataSourceProvider.getIfAvailable();

        if ("file".equals(mode)) {
            log.info("存储模式：file（JSON 快照，data/erp.json）");
            return new JsonStore();
        }
        if ("mysql".equals(mode)) {
            if (dataSource == null) throw new IllegalStateException("erp.store.type=mysql 但未配置 spring.datasource");
            log.info("存储模式：mysql（强制）");
            return new MysqlStore(dataSource, objectMapper);
        }
        if (dataSource != null && reachable(dataSource)) {
            log.info("存储模式：mysql（自动检测到数据源）");
            return new MysqlStore(dataSource, objectMapper);
        }
        log.info("存储模式：file（未检测到可用 MySQL，自动降级；配置 spring.datasource 后自动切换）");
        return new JsonStore();
    }

    /**
     * 从 JDBC URL 中解析库名，若不存在则创建。空库是全新部署的常见场景。
     * URL 形如 jdbc:mysql://host:port/dbname?params；去掉 /dbname 部分作为服务器地址。
     */
    private static void ensureDatabase(String url, String username, String password) {
        Matcher m = Pattern.compile("^(jdbc:mysql://[^/]+)/([^?]+)(\\?.*)?$").matcher(url);
        if (!m.matches()) {
            log.info("JDBC URL 未包含库名，跳过自动建库：{}", url);
            return;
        }
        String serverUrl = m.group(1);
        String dbName = m.group(2);
        String baseUrl = serverUrl + "/?useSSL=false&connectTimeout=3000&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
        try (Connection c = DriverManager.getConnection(baseUrl, username, password);
             Statement s = c.createStatement()) {
            s.executeUpdate("CREATE DATABASE IF NOT EXISTS `" + dbName + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
            log.info("数据库已就绪：{}", dbName);
        } catch (Exception e) {
            log.warn("自动建库检查失败（将由后续连接报出更明确错误）：{}", e.getMessage());
        }
    }

    private static boolean reachable(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(3);
        } catch (Exception e) {
            log.warn("MySQL 连接不可用，将使用文件存储：{}", e.getMessage());
            return false;
        }
    }
}
