package com.ainative.erp.api.v1;

import com.ainative.erp.common.Maps;
import com.ainative.erp.common.RequestIdFilter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** /api/v1 统一响应封装：code / message / request_id / data / meta。 */
public final class V1Response {

    private V1Response() {}

    public static final class Code {
        public static final String OK = "0";
        public static final String BAD_REQUEST = "40001";
        public static final String NOT_FOUND = "40002";
        public static final String CONFLICT = "40003";
        public static final String UNPROCESSABLE = "40004";
        public static final String UNAUTHORIZED = "40101";
        public static final String FORBIDDEN = "40301";
        public static final String RATE_LIMITED = "42901";
        public static final String INTERNAL = "50001";

        private Code() {}
    }

    public static Map<String, Object> ok(Object data) {
        return ok(data, null);
    }

    public static Map<String, Object> ok(Object data, Map<String, Object> meta) {
        Map<String, Object> body = Maps.of("code", Code.OK, "message", "ok",
                "request_id", RequestIdFilter.current(), "data", data == null ? Maps.of() : data);
        if (meta != null) body.put("meta", meta);
        return body;
    }

    public static Map<String, Object> paged(List<Map<String, Object>> all, int page, int pageSize) {
        return paged(all, page, pageSize, null, null, null);
    }

    /**
     * 统一分页 + 排序 + 关键词搜索。
     *
     * <p>默认按 created_at 倒序；指定 sort_by 时未传 sort_order 默认升序。
     * keyword 对 searchFields 做包含匹配；未指定字段时扫描所有标量字段。</p>
     */
    public static Map<String, Object> paged(List<Map<String, Object>> all, int page, int pageSize,
                                            String sortBy, String sortOrder, String keyword,
                                            String... searchFields) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>(all);
        rows = search(rows, keyword, searchFields);
        String effectiveSortField = sort(rows, sortBy, sortOrder);
        int size = Math.max(1, Math.min(pageSize, 200));
        int index = Math.max(1, page);
        int total = rows.size();
        int totalPages = (total + size - 1) / size;
        // 用 long 计算偏移并钳制页码上界，避免极大 page 时 int 溢出导致 subList 抛错 500
        long rawOffset = ((long) index - 1L) * size;
        int from = (int) Math.min(rawOffset, (long) total);
        int to = Math.min(from + size, total);
        Map<String, Object> meta = Maps.of("page", index, "page_size", size, "total", total,
                "total_pages", totalPages,
                "sort_by", effectiveSortField,
                "sort_order", resolveOrder(sortBy, sortOrder),
                "keyword", keyword == null ? "" : keyword);
        Map<String, Object> data = Maps.of("items", new ArrayList<Map<String, Object>>(rows.subList(from, to)));
        return ok(data, meta);
    }

    private static String resolveOrder(String sortBy, String sortOrder) {
        if (sortOrder != null && !sortOrder.trim().isEmpty()) {
            return "asc".equalsIgnoreCase(sortOrder) ? "asc" : "desc";
        }
        return sortBy == null || sortBy.isEmpty() ? "desc" : "asc";
    }

    private static List<Map<String, Object>> search(List<Map<String, Object>> rows, String keyword,
                                                    String... fields) {
        if (keyword == null || keyword.trim().isEmpty()) return rows;
        final String kw = keyword.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            boolean hit = false;
            if (fields != null && fields.length > 0) {
                for (String f : fields) {
                    if (String.valueOf(row.get(f)).toLowerCase().contains(kw)) { hit = true; break; }
                }
            } else {
                for (Object v : row.values()) {
                    if (v instanceof Map || v instanceof List) continue;
                    if (v != null && String.valueOf(v).toLowerCase().contains(kw)) { hit = true; break; }
                }
            }
            if (hit) out.add(row);
        }
        return out;
    }

    /** 执行排序并返回实际采用的排序字段（供 meta.sort_by 回填，避免元信息与实际不一致）。 */
    private static String sort(List<Map<String, Object>> rows, String sortBy, String sortOrder) {
        String field = sortBy == null || sortBy.trim().isEmpty() ? "created_at" : sortBy;
        // 部分表的时间字段叫 recorded_at / occurred_at / at；默认排序时自动回退，保证“默认时间倒序”
        if ((sortBy == null || sortBy.trim().isEmpty()) && !rows.isEmpty()) {
            String[] timeCandidates = {"created_at", "recorded_at", "occurred_at", "at"};
            for (String candidate : timeCandidates) {
                if (rows.get(0).containsKey(candidate)) { field = candidate; break; }
            }
        }
        final String sortField = field;
        final boolean asc = "asc".equals(resolveOrder(sortBy, sortOrder));
        rows.sort(new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                Object va = a.get(sortField);
                Object vb = b.get(sortField);
                if (va == null && vb == null) return 0;
                if (va == null) return asc ? -1 : 1;
                if (vb == null) return asc ? 1 : -1;
                int cmp;
                if (va instanceof Number && vb instanceof Number) {
                    cmp = Double.compare(((Number) va).doubleValue(), ((Number) vb).doubleValue());
                } else if (va instanceof Boolean && vb instanceof Boolean) {
                    cmp = Boolean.compare((Boolean) va, (Boolean) vb);
                } else {
                    cmp = String.valueOf(va).compareToIgnoreCase(String.valueOf(vb));
                }
                return asc ? cmp : -cmp;
            }
        });
        return field;
    }

    public static Map<String, Object> error(String code, String message) {
        return Maps.of("code", code, "message", message, "request_id", RequestIdFilter.current(),
                "data", null);
    }
}
