package com.ainative.erp.security;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;

/**
 * 可重复读取请求体的 HttpServletRequest 包装器。
 *
 * <p>Servlet 的 InputStream 只能读一次：认证过滤器若先从 body 提取 token，
 * 后面 Controller 的 @RequestBody 就读不到内容。本包装器在构造时把 body
 * 完整读入内存，之后每次 getInputStream/getReader 都返回新的流，
 * 让过滤器和 Controller 都能读到同一份请求体。</p>
 *
 * <p>仅对中小型 JSON 请求体使用（本系统请求体都很小）；超大 body 会在构造时
 * 一次性读入内存，若未来支持文件上传需排除 multipart 请求。</p>
 */
public class CachedBodyRequestWrapper extends HttpServletRequestWrapper {

    private final byte[] body;

    public CachedBodyRequestWrapper(HttpServletRequest request) throws IOException {
        super(request);
        InputStream in = request.getInputStream();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int len;
        while ((len = in.read(buf)) != -1) {
            out.write(buf, 0, len);
        }
        this.body = out.toByteArray();
    }

    /** 以 UTF-8 返回请求体字符串。 */
    public String bodyAsString() {
        return new String(body, Charset.forName("UTF-8"));
    }

    @Override
    public ServletInputStream getInputStream() {
        final ByteArrayInputStream bais = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            @Override
            public int read() {
                return bais.read();
            }

            @Override
            public boolean isFinished() {
                return bais.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                // 同步读取，不需要异步监听
            }
        };
    }

    @Override
    public BufferedReader getReader() {
        return new BufferedReader(new InputStreamReader(new ByteArrayInputStream(body), Charset.forName("UTF-8")));
    }

    @Override
    public int getContentLength() {
        return body.length;
    }

    @Override
    public long getContentLengthLong() {
        return body.length;
    }
}
