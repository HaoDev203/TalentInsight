package com.njuit.ti.analysis.infra.adapter;

import java.util.Map;

/**
 * Map 结果的取值工具：MySQL 返回的列标签大小写随驱动与别名漂移，
 * 按 equalsIgnoreCase 回退一次，避免把「查到了但 key 大小写不符」误判成「没数据」。
 */
final class SqlValues {

    private SqlValues() {
    }

    static Object raw(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value != null) {
            return value;
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    static long num(Map<String, Object> row, String key) {
        Object value = raw(row, key);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    /** 返回 null 表示「该聚合里所有帖都没标人数」，不得用 0 代填（DC-07）。 */
    static Integer intOrNull(Map<String, Object> row, String key) {
        Object value = raw(row, key);
        return value instanceof Number number ? number.intValue() : null;
    }

    static String str(Map<String, Object> row, String key) {
        Object value = raw(row, key);
        return value == null ? null : String.valueOf(value);
    }
}
