package com.ainative.erp.infra;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/**
 * 统一记录仓储接口。
 *
 * <p>领域层只依赖该接口，不感知底层是 JSON 快照还是 MySQL。
 * 两种实现遵循同一套语义：</p>
 * <ul>
 *   <li>rows / find 返回的行对象可被直接修改，修改在 {@link #flush()} 时统一落盘；</li>
 *   <li>insert / upsert / remove 立即生效；</li>
 *   <li>reset 清空全部业务表（不删 schema 元数据）。</li>
 * </ul>
 */
public interface RecordStore {

    void ensureTables(String... names);

    List<Map<String, Object>> rows(String table);

    Map<String, Object> find(String table, String field, String value);

    void insert(String table, Map<String, Object> row);

    void upsert(String table, String keyField, Map<String, Object> row);

    boolean remove(String table, String keyField, String key);

    void replaceAll(String table, List<Map<String, Object>> data);

    void reset();

    /** 把 rows/find 返回对象上的修改同步到底层存储。 */
    void flush();

    Map<String, List<Map<String, Object>>> snapshot();

    ObjectMapper mapper();
}
