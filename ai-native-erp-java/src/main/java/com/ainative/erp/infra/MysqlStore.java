package com.ainative.erp.infra;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MySQL 记录仓储实现。
 *
 * <p>把上层通用的 Map 表操作翻译成真实 SQL：强类型业务列 + extra JSON 扩展列。
 * 启动时自动执行 db/schema.sql；未配置数据源时由 StoreConfig 降级为 JsonStore。</p>
 */
public class MysqlStore implements RecordStore {

    private static final Logger log = LoggerFactory.getLogger(MysqlStore.class);
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final String EXTRA_COLUMN = "extra";

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    /** rows/find 返回的可追踪行；弱引用避免长期持有业务对象。 */
    private final Set<TrackableMap> tracked =
            Collections.synchronizedSet(Collections.newSetFromMap(
                    new java.util.WeakHashMap<TrackableMap, Boolean>()));

    public MysqlStore(DataSource dataSource, ObjectMapper mapper) {
        this.dataSource = dataSource;
        this.jdbc = new JdbcTemplate(dataSource);
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        this.mapper = mapper;
        this.mapper.findAndRegisterModules();
        initSchema();
    }

    /** 执行建表脚本（全部 CREATE TABLE IF NOT EXISTS，可重复执行）。 */
    private void initSchema() {
        String sql = readResource("db/schema.sql");
        if (sql == null) {
            log.warn("未找到 db/schema.sql，跳过自动建表；请手工初始化数据库");
            return;
        }
        int count = 0;
        for (String raw : sql.split(";")) {
            StringBuilder sb = new StringBuilder();
            for (String line : raw.split("\\r?\\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("--")) continue;
                sb.append(t).append(' ');
            }
            String stmt = sb.toString().trim();
            if (stmt.isEmpty()) continue;
            try {
                jdbc.execute(stmt);
                count++;
            } catch (RuntimeException e) {
                log.error("执行建表语句失败：{}", stmt, e);
                throw e;
            }
        }
        log.info("MySQL schema 初始化完成，执行 {} 条语句，逻辑表 {} 张", count, TableSpecs.names().size());
        migrateAuditColumns();
    }

    /**
     * 幂等迁移：同步 TableSpecs 声明的所有强类型列到历史表（MySQL 8 不支持 ADD COLUMN IF NOT EXISTS）。
     * 通过 INFORMATION_SCHEMA 判断列是否存在，缺列才 ALTER；这样新增业务字段无需手工改库。
     */
    private void migrateAuditColumns() {
        int added = 0;
        for (String logical : TableSpecs.names()) {
            TableSpec spec = TableSpecs.of(logical);
            String physical = spec.physical;
            for (TableSpec.Column col : spec.columns()) {
                String columnName = col.column;
                Integer exists = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                                "AND TABLE_NAME = ? AND COLUMN_NAME = ?", Integer.class, physical, columnName);
                if (exists != null && exists == 0) {
                    String sqlType = sqlTypeOf(col.kind);
                    jdbc.execute("ALTER TABLE `" + physical + "` ADD COLUMN `" + columnName + "` " + sqlType);
                    added++;
                }
            }
        }
        if (added > 0) log.info("表结构迁移完成，新增 {} 个列", added);
    }

    private static String sqlTypeOf(TableSpec.Kind kind) {
        switch (kind) {
            case NUMBER: return "BIGINT NOT NULL DEFAULT 0";
            case DATETIME:
            case DATE: return "DATETIME(3) NULL";
            case JSON: return "JSON NULL";
            case STRING:
            default: return "VARCHAR(256) NOT NULL DEFAULT ''";
        }
    }

    private static String readResource(String path) {
        InputStream in = MysqlStore.class.getClassLoader().getResourceAsStream(path);
        if (in == null) return null;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("读取资源失败：" + path, e);
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
    }

    @Override
    public void ensureTables(String... names) {
        for (String name : names) {
            if (!TableSpecs.has(name)) throw new IllegalArgumentException("未注册的逻辑表：" + name);
        }
    }

    @Override
    public List<Map<String, Object>> rows(String table) {
        final TableSpec spec = TableSpecs.of(table);
        String sql = "SELECT * FROM `" + spec.physical + "`";
        List<TrackableMap> list = jdbc.query(sql, rowMapper(spec));
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>(list);
        tracked.addAll(list);
        return result;
    }

    @Override
    public Map<String, Object> find(String table, String field, String value) {
        TableSpec spec = TableSpecs.of(table);
        String expr = spec.sqlColumn(field);
        if (expr == null) return null;
        Object param = value;
        TableSpec.Column col = spec.column(field);
        if (col != null && (col.kind == TableSpec.Kind.DATETIME || col.kind == TableSpec.Kind.DATE)) {
            param = parseTimestamp(value);
        }
        String sql = "SELECT * FROM `" + spec.physical + "` WHERE " + expr + " = ? LIMIT 1";
        List<TrackableMap> list = jdbc.query(sql, rowMapper(spec), param);
        if (list.isEmpty()) return null;
        TrackableMap map = list.get(0);
        tracked.add(map);
        return map;
    }

    private RowMapper<TrackableMap> rowMapper(final TableSpec spec) {
        return new RowMapper<TrackableMap>() {
            @Override
            public TrackableMap mapRow(ResultSet rs, int rowNum) throws SQLException {
                Map<String, Object> plain = new LinkedHashMap<String, Object>();
                for (TableSpec.Column c : spec.columns()) {
                    Object v = readColumn(rs, c);
                    if (v != null) plain.put(c.field, v);
                }
                Object extraRaw = rs.getObject(EXTRA_COLUMN);
                if (extraRaw != null) {
                    Map<String, Object> extra = parseObjectMap(extraRaw);
                    for (Map.Entry<String, Object> e : extra.entrySet()) {
                        if (!plain.containsKey(e.getKey())) plain.put(e.getKey(), e.getValue());
                    }
                }
                return new TrackableMap(spec.logical, spec.keyField, plain);
            }
        };
    }

    private Object readColumn(ResultSet rs, TableSpec.Column c) throws SQLException {
        Object raw = rs.getObject(c.column);
        if (raw == null) return null;
        switch (c.kind) {
            case STRING:
                return asString(raw);
            case NUMBER:
                return normalizeNumber(raw);
            case DATETIME:
                if (raw instanceof Timestamp) {
                    return ((Timestamp) raw).toLocalDateTime().format(ISO);
                }
                if (raw instanceof LocalDateTime) return ((LocalDateTime) raw).format(ISO);
                return asString(raw);
            case DATE:
                return asString(raw);
            case JSON:
                return parseJson(raw);
            default:
                return raw;
        }
    }

    @Override
    public void insert(String table, Map<String, Object> row) {
        TableSpec spec = TableSpecs.of(table);
        SqlStatement st = buildInsert(spec, row, false, null);
        jdbc.update(st.sql, st.args);
    }

    @Override
    public void upsert(String table, String keyField, Map<String, Object> row) {
        TableSpec spec = TableSpecs.of(table);
        SqlStatement st = buildInsert(spec, row, true, keyField);
        jdbc.update(st.sql, st.args);
    }

    private SqlStatement buildInsert(TableSpec spec, Map<String, Object> row, boolean upsert, String keyField) {
        // 审计字段自动填充：新建写入 created_by，任何写入都刷新 updated_by
        String auditUser = com.ainative.erp.security.AuthContext.userId();
        if (auditUser == null || auditUser.isEmpty()) auditUser = "U_SYSTEM";
        Object creator = row.get("created_by");
        if (creator == null || String.valueOf(creator).isEmpty()) row.put("created_by", auditUser);
        row.put("updated_by", auditUser);

        List<String> columns = new ArrayList<String>();
        List<Object> args = new ArrayList<Object>();
        Set<String> declared = new HashSet<String>();
        for (TableSpec.Column c : spec.columns()) {
            columns.add(c.column);
            declared.add(c.field);
            args.add(toDbValue(c.kind, row.get(c.field)));
        }
        columns.add(EXTRA_COLUMN);
        Map<String, Object> extra = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (!declared.contains(e.getKey()) && !e.getKey().equals(spec.autoColumn)) {
                extra.put(e.getKey(), e.getValue());
            }
        }
        args.add(extra.isEmpty() ? null : writeJson(extra));

        StringBuilder sql = new StringBuilder("INSERT INTO `").append(spec.physical).append("` (");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) sql.append(',');
            sql.append('`').append(columns.get(i)).append('`');
        }
        sql.append(") VALUES (");
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) sql.append(',');
            sql.append('?');
        }
        sql.append(')');
        if (upsert) {
            TableSpec.Column keyCol = spec.column(keyField);
            String keyColumn = keyCol == null ? null : keyCol.column;
            sql.append(" ON DUPLICATE KEY UPDATE ");
            boolean first = true;
            for (String c : columns) {
                if (c.equals(keyColumn) || "created_by".equals(c)) continue;
                if (!first) sql.append(',');
                first = false;
                sql.append('`').append(c).append("`=VALUES(`").append(c).append("`)");
            }
        }
        return new SqlStatement(sql.toString(), args.toArray());
    }

    @Override
    public boolean remove(String table, String keyField, String key) {
        TableSpec spec = TableSpecs.of(table);
        String expr = spec.sqlColumn(keyField);
        if (expr == null) return false;
        return jdbc.update("DELETE FROM `" + spec.physical + "` WHERE " + expr + " = ?", key) > 0;
    }

    @Override
    public void replaceAll(String table, final List<Map<String, Object>> data) {
        final TableSpec spec = TableSpecs.of(table);
        tx.execute(status -> {
            jdbc.update("DELETE FROM `" + spec.physical + "`");
            for (Map<String, Object> row : data) insert(table, row);
            return null;
        });
    }

    @Override
    public void reset() {
        tx.execute(status -> {
            for (String table : TableSpecs.names()) {
                jdbc.update("DELETE FROM `" + TableSpecs.of(table).physical + "`");
            }
            return null;
        });
        tracked.clear();
        log.info("MySQL 业务表已重置并重新注入种子数据");
    }

    @Override
    public void flush() {
        List<TrackableMap> snapshot;
        synchronized (tracked) {
            snapshot = new ArrayList<TrackableMap>(tracked);
        }
        for (TrackableMap map : snapshot) {
            if (!map.isDirty()) continue;
            if (!TableSpecs.has(map.table())) {
                map.clean();
                continue;
            }
            upsert(map.table(), map.keyField(), map);
            map.clean();
        }
    }

    @Override
    public Map<String, List<Map<String, Object>>> snapshot() {
        Map<String, List<Map<String, Object>>> snap = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : TableSpecs.names()) snap.put(table, rows(table));
        return snap;
    }

    @Override
    public ObjectMapper mapper() {
        return mapper;
    }

    // ------------------------- 值转换工具 -------------------------

    private Object toDbValue(TableSpec.Kind kind, Object value) {
        switch (kind) {
            case STRING:
                return value == null ? "" : asString(value);
            case NUMBER:
                return toNumber(value);
            case DATETIME:
            case DATE:
                return value == null ? null : parseTimestamp(value);
            case JSON:
                return value == null ? null : writeJson(value);
            default:
                return value;
        }
    }

    private static Number toNumber(Object value) {
        if (value == null) return 0L;
        if (value instanceof Number) return (Number) value;
        try {
            String s = String.valueOf(value).trim();
            return s.isEmpty() ? 0L : new BigDecimal(s).longValue();
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static Object normalizeNumber(Object raw) {
        if (raw instanceof BigDecimal) {
            BigDecimal d = (BigDecimal) raw;
            return d.scale() == 0 ? d.longValue() : d.doubleValue();
        }
        if (raw instanceof Double) {
            Double d = (Double) raw;
            return d == d.longValue() ? d.longValue() : d;
        }
        return raw;
    }

    private static Timestamp parseTimestamp(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp) return (Timestamp) value;
        if (value instanceof java.util.Date) return new Timestamp(((java.util.Date) value).getTime());
        if (value instanceof LocalDateTime) return Timestamp.valueOf((LocalDateTime) value);
        String s = String.valueOf(value).trim();
        if (s.isEmpty()) return null;
        s = s.replace(' ', 'T');
        try {
            return Timestamp.valueOf(LocalDateTime.parse(s, DateTimeFormatter.ISO_DATE_TIME));
        } catch (RuntimeException ignored) { }
        try {
            return Timestamp.valueOf(LocalDateTime.parse(s));
        } catch (RuntimeException ignored) { }
        try {
            return Timestamp.valueOf(s.replace('T', ' '));
        } catch (RuntimeException e) {
            log.warn("无法解析时间值：{}", value);
            return null;
        }
    }

    private static String asString(Object raw) {
        if (raw == null) return null;
        if (raw instanceof String) return (String) raw;
        if (raw instanceof byte[]) return new String((byte[]) raw, StandardCharsets.UTF_8);
        return String.valueOf(raw);
    }

    private String writeJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    private Object parseJson(Object raw) {
        String s = asString(raw);
        if (s == null || s.trim().isEmpty()) return null;
        try {
            return mapper.readValue(s, Object.class);
        } catch (Exception e) {
            return s;
        }
    }

    private Map<String, Object> parseObjectMap(Object raw) {
        String s = asString(raw);
        if (s == null || s.trim().isEmpty()) return Collections.emptyMap();
        try {
            return mapper.readValue(s, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            log.warn("扩展字段 JSON 解析失败：{}", s);
            return Collections.emptyMap();
        }
    }

    private static final class SqlStatement {
        final String sql;
        final Object[] args;

        SqlStatement(String sql, Object[] args) {
            this.sql = sql;
            this.args = args;
        }
    }
}
