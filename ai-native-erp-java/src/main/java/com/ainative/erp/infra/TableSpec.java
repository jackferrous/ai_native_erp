package com.ainative.erp.infra;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 逻辑表 -> MySQL 物理表的列映射元数据。
 *
 * <p>没有在 columns 中声明的字段统一存入 extra JSON 列，读回时展开为顶层字段，
 * 因此领域层看到的仍是原来的 Map 结构。</p>
 */
public final class TableSpec {

    public enum Kind { STRING, NUMBER, DATETIME, DATE, JSON }

    public static final class Column {
        public final String field;
        public final String column;
        public final Kind kind;

        public Column(String field, String column, Kind kind) {
            this.field = field;
            this.column = column;
            this.kind = kind;
        }
    }

    public final String logical;
    public final String physical;
    /** 业务主键字段名（Map 的 key），upsert / remove 使用。 */
    public final String keyField;
    /** AUTO_INCREMENT 列对应的物理列名，非自增表为 null。 */
    public final String autoColumn;
    private final List<Column> columns;
    private final Map<String, Column> byField;

    public TableSpec(String logical, String physical, String keyField, String autoColumn, List<Column> columns) {
        this.logical = logical;
        this.physical = physical;
        this.keyField = keyField;
        this.autoColumn = autoColumn;
        this.columns = Collections.unmodifiableList(new ArrayList<Column>(columns));
        Map<String, Column> map = new LinkedHashMap<String, Column>();
        for (Column c : columns) map.put(c.field, c);
        this.byField = Collections.unmodifiableMap(map);
    }

    public List<Column> columns() {
        return columns;
    }

    public Column column(String field) {
        return byField.get(field);
    }

    /** 把逻辑字段解析为 SQL 表达式；未声明的字段落到 extra JSON。 */
    public String sqlColumn(String field) {
        Column c = column(field);
        if (c != null) return c.column;
        if (field == null || !field.matches("[A-Za-z_][A-Za-z0-9_]*")) return null;
        return "JSON_UNQUOTE(JSON_EXTRACT(extra, '$.\"" + field + "\"'))";
    }

    public static Column col(String field, Kind kind) {
        return new Column(field, field, kind);
    }

    public static Column col(String field, String column, Kind kind) {
        return new Column(field, column, kind);
    }

    public static Column str(String field) {
        return col(field, Kind.STRING);
    }

    public static Column str(String field, String column) {
        return col(field, column, Kind.STRING);
    }

    public static Column num(String field) {
        return col(field, Kind.NUMBER);
    }

    public static Column num(String field, String column) {
        return col(field, column, Kind.NUMBER);
    }

    public static Column time(String field) {
        return col(field, Kind.DATETIME);
    }

    public static Column time(String field, String column) {
        return col(field, column, Kind.DATETIME);
    }

    public static Column json(String field) {
        return col(field, Kind.JSON);
    }
}
