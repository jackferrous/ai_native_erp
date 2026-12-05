package com.ainative.erp.infra;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 可追踪修改的行对象。
 *
 * <p>原有 JsonStore 返回的是内部 Map 引用，业务代码直接 put 后调用 flush() 即可落盘。
 * MySQL 实现需要保持同样语义：这里记录脏标记，flush() 时统一 upsert 回数据库。</p>
 */
public final class TrackableMap extends LinkedHashMap<String, Object> {

    private final String table;
    private final String keyField;
    private boolean dirty;

    public TrackableMap(String table, String keyField, Map<String, Object> source) {
        super(source);
        this.table = table;
        this.keyField = keyField;
    }

    public String table() {
        return table;
    }

    public String keyField() {
        return keyField;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void clean() {
        dirty = false;
    }

    @Override
    public Object put(String key, Object value) {
        Object old = super.put(key, value);
        if (old != value && (old == null || !old.equals(value))) dirty = true;
        return old;
    }

    @Override
    public void putAll(Map<? extends String, ? extends Object> m) {
        super.putAll(m);
        if (!m.isEmpty()) dirty = true;
    }

    @Override
    public Object remove(Object key) {
        Object old = super.remove(key);
        if (old != null) dirty = true;
        return old;
    }

    /** 行内容会变化，必须用对象身份参与集合运算，否则 HashSet 会失效。 */
    @Override
    public boolean equals(Object o) {
        return this == o;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
