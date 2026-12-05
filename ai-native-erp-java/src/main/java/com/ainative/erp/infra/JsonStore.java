package com.ainative.erp.infra;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 轻量 JSON 持久化仓储：内存 Map + 文件快照。
 * 领域表以表名分区，所有写操作后异步落盘（此处同步落盘保证一致性）。
 */
public class JsonStore implements RecordStore {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Path dataDir = Paths.get(System.getProperty("user.dir"), "data");
    private final Path dbFile = dataDir.resolve("erp.json");
    private final Map<String, List<Map<String, Object>>> tables = new ConcurrentHashMap<String, List<Map<String, Object>>>();

    @SuppressWarnings("unchecked")
    public JsonStore() {
        mapper.findAndRegisterModules();
        try {
            Files.createDirectories(dataDir);
            if (Files.exists(dbFile) && Files.size(dbFile) > 0) {
                Map<String, Object> loaded = mapper.readValue(dbFile.toFile(), new TypeReference<Map<String, Object>>() {});
                for (Map.Entry<String, Object> e : loaded.entrySet()) {
                    if (e.getValue() instanceof List) {
                        tables.put(e.getKey(), new ArrayList<Map<String, Object>>((List<Map<String, Object>>) e.getValue()));
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("加载数据文件失败", e);
        }
        ensureTables("customers", "products", "stock", "stock_movements", "sales_orders", "work_orders",
                "purchase_orders", "ars", "aps", "employees", "tickets", "returns", "events", "processed_events",
                "sagas", "dead_letters", "tasks", "pipelines", "devices", "device_events", "flywheel", "agent_traces");
    }

    public void ensureTables(String... names) {
        for (String n : names) {
            tables.putIfAbsent(n, new ArrayList<Map<String, Object>>());
        }
    }

    public List<Map<String, Object>> rows(String table) {
        return tables.computeIfAbsent(table, k -> new ArrayList<Map<String, Object>>());
    }

    public Map<String, Object> find(String table, String field, String value) {
        for (Map<String, Object> row : rows(table)) {
            if (value.equals(String.valueOf(row.get(field)))) return row;
        }
        return null;
    }

    public synchronized void insert(String table, Map<String, Object> row) {
        stampAudit(row);
        rows(table).add(row);
        flush();
    }

    /** 与 MysqlStore 一致：新建写 created_by，任何写入刷新 updated_by。 */
    private static void stampAudit(Map<String, Object> row) {
        String user = com.ainative.erp.security.AuthContext.userId();
        if (user == null || user.isEmpty()) user = "U_SYSTEM";
        if (row.get("created_by") == null || String.valueOf(row.get("created_by")).isEmpty()) {
            row.put("created_by", user);
        }
        row.put("updated_by", user);
    }

    public synchronized void upsert(String table, String keyField, Map<String, Object> row) {
        stampAudit(row);
        List<Map<String, Object>> list = rows(table);
        Object key = row.get(keyField);
        for (int i = 0; i < list.size(); i++) {
            if (String.valueOf(key).equals(String.valueOf(list.get(i).get(keyField)))) {
                list.set(i, row);
                flush();
                return;
            }
        }
        list.add(row);
        flush();
    }

    public synchronized boolean remove(String table, String keyField, String key) {
        boolean removed = rows(table).removeIf(r -> key.equals(String.valueOf(r.get(keyField))));
        if (removed) flush();
        return removed;
    }

    public synchronized void replaceAll(String table, List<Map<String, Object>> data) {
        tables.put(table, new ArrayList<Map<String, Object>>(data));
        flush();
    }

    public synchronized void reset() {
        tables.clear();
        ensureTables("customers", "products", "stock", "stock_movements", "sales_orders", "work_orders",
                "purchase_orders", "ars", "aps", "employees", "tickets", "returns", "events", "processed_events",
                "sagas", "dead_letters", "tasks", "pipelines", "devices", "device_events", "flywheel", "agent_traces");
        flush();
    }

    public synchronized void flush() {
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(dbFile.toFile(), tables);
        } catch (IOException e) {
            throw new IllegalStateException("持久化数据失败", e);
        }
    }

    public Map<String, List<Map<String, Object>>> snapshot() {
        Map<String, List<Map<String, Object>>> snap = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (Map.Entry<String, List<Map<String, Object>>> e : tables.entrySet()) {
            snap.put(e.getKey(), new ArrayList<Map<String, Object>>(e.getValue()));
        }
        return snap;
    }

    public ObjectMapper mapper() {
        return mapper;
    }
}
