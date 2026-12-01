package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.application.OpLogService;
import com.njuit.ti.system.domain.SysOpLog;
import com.njuit.ti.system.interfaces.dto.OpLogVO;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 审计日志接口（tasks 4.7.4；SCN-09、REQ-36、AC-43、NFR-10、plan 7.4、6.2）。
 *
 * <p><b>只有 GET</b>：日志「只增不改不删」，所以本类没有 `PUT`/`DELETE`，也没有任何写入口——
 * 日志一旦可改，审计结论就只剩「系统说它没错」。数据库账号对该表同样只有 INSERT/SELECT。
 * 反向判据由用例断言：`PUT /op-logs/1` 必须 404/405。
 *
 * <p><b>导出不接受排序参数</b>（4.7.4 判据）：顺序固定为「发生时间倒序」，`sort`/`order` 一律
 * 不声明。所谓「防注入」在这里不是靠转义，而是**根本没有把排序字段拼进语句的通道**；
 * 一旦支持 `?sort=`，第一版实现十有八九是字符串拼接。
 *
 * <p>权限按 spec 4.4「审计日志查询与导出」行：只给审计员 ●（只读），其余五角色皆 —。
 * 五种非审计员逐一断言 `40301` 由用例覆盖。
 */
@RestController
@RequestMapping("/api/v1/system/op-logs")
public class AuditController {

    private static final RoleCode[] AUDITORS = {RoleCode.AUDITOR};
    /** 导出上限：与 `findRecent` 的取数语义一致，避免一次导出把整表拉进内存。 */
    private static final int MAX_EXPORT_ROWS = 1000;
    private static final int DEFAULT_ROWS = 200;

    private final OpLogService opLogService;

    public AuditController(OpLogService opLogService) {
        this.opLogService = opLogService;
    }

    /** 审计查询（默认最近 200 条；`limit` 超上限夹取，语义是「这次最多看多少」）。 */
    @GetMapping
    public ApiResponse<List<OpLogVO>> list(AuthContext auth,
                                           @RequestParam(value = "limit", required = false) Integer limit) {
        auth.requireAnyRole(AUDITORS);
        return ApiResponse.ok(toVOs(opLogService.findRecent(clamp(limit, DEFAULT_ROWS))));
    }

    /**
     * 导出为 CSV（只读流）。
     *
     * <p>行数上限 1000，故一次性构造字节即可；**不套 `ApiResponse` 信封**——CSV 里包一层 JSON，
     * 表格软件会把它当成一行乱码。
     */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(AuthContext auth,
                                         @RequestParam(value = "limit", required = false) Integer limit) {
        auth.requireAnyRole(AUDITORS);
        byte[] body = csv(toVOs(opLogService.findRecent(clamp(limit, MAX_EXPORT_ROWS))))
                .getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("op-logs.csv", StandardCharsets.UTF_8).build().toString())
                .body(body);
    }

    /**
     * limit 归一：缺省 200，上限 1000，非正数 `40001`。
     *
     * <p>给大了按上限做，而不是拒绝——「这次最多看多少」是个数量意图，不是格式错误；
     * 但 0 与负数是语义错误（要看 0 条的人不会点导出）。
     */
    private static int clamp(Integer limit, int defaultLimit) {
        if (limit == null) {
            return defaultLimit;
        }
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "limit 必须为正整数：%s", limit);
        }
        return Math.min(limit, MAX_EXPORT_ROWS);
    }

    private static List<OpLogVO> toVOs(List<SysOpLog> logs) {
        List<OpLogVO> rows = new ArrayList<>(logs.size());
        for (SysOpLog log : logs) {
            rows.add(new OpLogVO(log.id(), log.eventType().name(), log.userId(), log.username(),
                    log.action(), log.module(), log.bizType(), log.bizId(), log.occurredAt(),
                    log.result().code(), log.traceId()));
        }
        return rows;
    }

    /**
     * CSV 序列化。
     *
     * <p>每个字段都过一遍 {@link #cell}：日志里的 `action` 来自用户输入（如「驳回：含逗号,的理由」），
     * 不转义会把一行拆成两列，导出的台账就对不上了。
     */
    private static String csv(List<OpLogVO> rows) {
        StringBuilder sb = new StringBuilder("序号,事件类型,操作人,动作,业务类型,业务ID,发生时间,结果,traceId\n");
        for (OpLogVO row : rows) {
            sb.append(String.join(",",
                    cell(row.id() == null ? null : String.valueOf(row.id())),
                    cell(row.eventType()),
                    cell(row.username()),
                    cell(row.action()),
                    cell(row.bizType()),
                    cell(row.bizId()),
                    cell(row.occurredAt() == null ? null : row.occurredAt().toString()),
                    cell(row.result()),
                    cell(row.traceId()))).append('\n');
        }
        return sb.toString();
    }

    /** 含逗号/引号/换行的字段加引号并转义；null 写成空单元格（不是 "null"）。 */
    private static String cell(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        if (raw.indexOf(',') >= 0 || raw.indexOf('"') >= 0 || raw.indexOf('\n') >= 0) {
            return "\"" + raw.replace("\"", "\"\"") + "\"";
        }
        return raw;
    }
}
