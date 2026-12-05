package com.ainative.erp.common;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicLong;

/** 分布式风格 ID 生成器：前缀 + 时间戳 + 自增序列。 */
public final class Ids {
    private static final AtomicLong SEQ = new AtomicLong(0);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private Ids() {}

    public static String next(String prefix) {
        long s = SEQ.incrementAndGet() % 10000;
        return prefix + LocalDateTime.now().format(TS) + String.format("%04d", s);
    }

    public static String nowIso() {
        return LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }
}
