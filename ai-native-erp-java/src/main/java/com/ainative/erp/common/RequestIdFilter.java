package com.ainative.erp.common;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 为每个请求生成 request_id，贯穿日志、统一响应与 Agent trace；
 * 同时写入 X-Request-Id 响应头，便于前端与网关串联链路。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter implements Filter {

    public static final String ATTRIBUTE = "erp.request_id";
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<String>();

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String incoming = request instanceof HttpServletRequest
                ? ((HttpServletRequest) request).getHeader("X-Request-Id") : null;
        String id = incoming == null || incoming.isEmpty() ? Ids.next("REQ") : incoming;
        if (request instanceof HttpServletRequest) ((HttpServletRequest) request).setAttribute(ATTRIBUTE, id);
        if (response instanceof HttpServletResponse) ((HttpServletResponse) response).setHeader("X-Request-Id", id);
        CURRENT.set(id);
        try {
            chain.doFilter(request, response);
        } finally {
            CURRENT.remove();
        }
    }

    public static String current() {
        String id = CURRENT.get();
        return id == null || id.isEmpty() ? Ids.next("REQ") : id;
    }
}
