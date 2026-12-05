package com.ainative.erp.config;

import com.ainative.erp.domain.DomainService;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 启动时注册领域事件处理器。 */
@Configuration
public class DomainConfig {
    @Bean
    public ApplicationRunner registerHandlers(DomainService domain) {
        return args -> domain.registerEventHandlers();
    }
}
