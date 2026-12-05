package com.ainative.erp.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.util.concurrent.TimeUnit;

/**
 * 前后端分离跨域配置。默认放行所有来源（令牌未启用的演示阶段）；
 * 接入鉴权后应把 allowedOriginPatterns 收紧到实际前端域名。
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("X-Request-Id", "Content-Type")
                .allowCredentials(false)
                .maxAge(3600);
    }

    /**
     * 3D 工厂等静态资源禁用强缓存：历史版本曾因浏览器缓存旧 factory.js
     * 导致「切换产线仍显示默认 Line B」。改为每次协商校验，保证改动即时生效。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.maxAge(0, TimeUnit.SECONDS)
                        .mustRevalidate().cachePublic());
    }
}
