package com.ainative.erp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;

/**
 * 排除 Boot 默认数据源自动配置：未配置 spring.datasource.url 时不应强制创建 DataSource，
 * 保证 file 模式零依赖启动；MySQL 数据源由 StoreConfig 按配置条件创建。
 */
@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
public class ErpApplication {
    public static void main(String[] args) {
        SpringApplication.run(ErpApplication.class, args);
    }
}
