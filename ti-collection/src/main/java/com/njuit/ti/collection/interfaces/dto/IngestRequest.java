package com.njuit.ti.collection.interfaces.dto;

import java.util.List;
import java.util.Map;

/**
 * 接口接入报文（`POST /posts:ingest`；tasks 4.2.4，plan 6.2 未列该路由，登记 P-59）。
 *
 * <p>{@code values} 是「系统列名 → 单元格文本」，与模板导入的行结构**同构**——
 * 两条入口必须落到同一个 {@code RowValidator}，否则同一份脏数据会一条被拒、一条放行
 * （3.1.11 的判据正是「逐字相同的拒收原因」）。
 *
 * @param taskId  所属导入任务（须处于「入库中」；接口接入边解析边入库）
 * @param records 记录批次
 */
public record IngestRequest(long taskId, List<Record> records) {

    public IngestRequest {
        records = records == null ? List.of() : List.copyOf(records);
    }

    /** @param rowNo 行号从 1 起，用于逐行留痕（AC-09） */
    public record Record(int rowNo, long jobTitleId, Map<String, String> values) {
        public Record {
            values = values == null ? Map.of() : Map.copyOf(values);
        }
    }
}
