package com.njuit.ti.governance.interfaces.dto;

import java.util.List;
import java.util.Map;

/**
 * 执行清洗规则请求（`POST /cleaning-rules/{id}/execute`；tasks 4.3.4、P-59 ②）。
 *
 * <p>报文是**数据行**而不是筛选条件：规则的作用域由调用方决定（导入批次 / 手工选中 / 巡检样本），
 * 服务端不猜「应该洗哪批」。行用「列名 → 文本」表达，与 `dq_rule.condition_expr` 里的列名同源
 * （`PostRecord.asRow()` 的键），否则同一个字段会有两套叫法，规则「看起来配好了」却永不命中。
 *
 * <p>**留痕列在入口被拒**（`rawName` / `sourceUrl` 等，见 `CleaningRuleService.TRACE_FIELDS`）：
 * 那是服务层的闸门，本 DTO 不做判断——把不可改字段白名单放进 DTO，改口径就要同时改两处。
 *
 * @param rows 待清洗的数据行；空列表合法（返回 0 命中），`null` 由服务层拒
 */
public record CleaningExecuteRequest(List<Map<String, String>> rows) {
}
