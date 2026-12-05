package com.ainative.erp.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;

/**
 * 认证过滤器：从 X-Api-Key（外部集成长期凭证）或 X-Auth-Token（人工登录令牌）解析用户并写入 {@link AuthContext}。
 *
 * <p>登录与健康检查端点放行；其他请求必须携带有效凭证，否则返回 401。</p>
 */
@Component
public class AuthFilter extends OncePerRequestFilter {

    private final AuthService authService;
    private final ApiKeyService apiKeyService;
    private final ObjectMapper mapper;

    public AuthFilter(AuthService authService, ApiKeyService apiKeyService, ObjectMapper mapper) {
        this.authService = authService;
        this.apiKeyService = apiKeyService;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        if (path == null || path.isEmpty()) path = request.getRequestURI();
        return path.endsWith("/auth/login") || path.endsWith("/health") || path.startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        try {
            if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
                chain.doFilter(request, response);
                return;
            }

            // 为从 JSON body 提取凭证，先包装请求体使其可重复读取；
            // 包装后的 request 必须传给 chain，否则 Controller 的 @RequestBody 读不到内容。
            HttpServletRequest effective = request;
            Map<String, Object> bodyClaims = null;
            String contentType = request.getContentType();
            if (contentType != null && contentType.toLowerCase().contains("json")) {
                try {
                    CachedBodyRequestWrapper wrapped = new CachedBodyRequestWrapper(request);
                    effective = wrapped;
                    bodyClaims = parseClaims(wrapped.bodyAsString());
                } catch (Exception e) {
                    // body 读取失败不阻断，继续用 header/query 解析
                    bodyClaims = null;
                }
            }

            // 凭证解析优先级：header > body > query。
            // body 字段：api_key（长期 Key）/ auth_token、token（登录令牌）。
            String apiKey = request.getHeader("X-Api-Key");
            if (blank(apiKey)) apiKey = claim(bodyClaims, "api_key");
            if (blank(apiKey)) apiKey = request.getParameter("api_key");

            Map<String, Object> user = null;
            if (!blank(apiKey)) {
                user = apiKeyService.userByApiKey(apiKey);
            }
            if (user == null) {
                String token = request.getHeader("X-Auth-Token");
                if (blank(token)) token = claim(bodyClaims, "auth_token");
                if (blank(token)) token = claim(bodyClaims, "token");
                if (blank(token)) token = request.getParameter("auth_token");
                user = authService.userByToken(token);
            }
            if (user == null) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"code\":401,\"message\":\"未登录或令牌无效\"}");
                return;
            }
            AuthContext.set(user);
            chain.doFilter(effective, response);
        } finally {
            AuthContext.clear();
        }
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** 从 body JSON 里取字符串凭证字段；解析失败返回 null。 */
    private String claim(Map<String, Object> claims, String key) {
        if (claims == null) return null;
        Object v = claims.get(key);
        return v == null ? null : String.valueOf(v);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseClaims(String body) {
        if (body == null || body.trim().isEmpty()) return null;
        try {
            return mapper.readValue(body, Map.class);
        } catch (Exception e) {
            return null;
        }
    }
}
