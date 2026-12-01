package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.LogEventType;
import com.njuit.ti.common.enums.LogResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.15：只增不删、五要素（操作人 / 业务对象 / 动作 / 时刻 / 结果）齐、含 traceId。
 *
 * <p>五要素用**表列名**表达（{@code bizType/bizId}、{@code userId/username}、{@code action}、
 * {@code occurredAt}、{@code result}），不用 {@code targetType/operator} 这类同义词——
 * 术语与 DDL 不一致时，「这个字段到底填什么」要靠翻文档才能确定（v4.16 的 C6 订正）。
 *
 * <p>登录/登出行的 {@code bizType} 必须为空：它们没有业务对象。允许给登录行挂业务类型，
 * 「按业务对象查操作历史」就会混进一堆登录记录。
 */
@DisplayName("2.3.15 操作日志（sys_op_log · CK-81 · REQ-36 · NFR-10）")
class SysOpLogTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 9, 30);

    @Test
    @DisplayName("业务操作行的五要素缺一不可构造")
    void fiveElementsAreMandatory() {
        assertThatThrownBy(() -> bizLog(null, null))                       // 缺业务对象类型
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SysOpLog(null, LogEventType.BIZ_OPERATION, null, null,
                "导出报告", null, "报告导出", "2026", null, null, null, "trace-1", LogResult.SUCCESS, AT))
                .isInstanceOf(IllegalArgumentException.class);              // 缺操作人
        assertThatThrownBy(() -> new SysOpLog(null, LogEventType.BIZ_OPERATION, 1L, "zhang",
                "  ", null, "报告导出", "2026", null, null, null, "trace-1", LogResult.SUCCESS, AT))
                .isInstanceOf(IllegalArgumentException.class);              // 缺动作
        assertThatThrownBy(() -> new SysOpLog(null, LogEventType.BIZ_OPERATION, 1L, "zhang",
                "导出报告", null, "报告导出", "2026", null, null, null, "trace-1", null, AT))
                .isInstanceOf(IllegalArgumentException.class);              // 缺结果
        assertThatThrownBy(() -> new SysOpLog(null, LogEventType.BIZ_OPERATION, 1L, "zhang",
                "导出报告", null, "报告导出", "2026", null, null, null, "trace-1", LogResult.SUCCESS, null))
                .isInstanceOf(IllegalArgumentException.class);              // 缺时刻

        SysOpLog log = bizLog("报告导出", "2026");
        assertThat(log.result()).isEqualTo(LogResult.SUCCESS);
        assertThat(log.traceId()).isEqualTo("trace-op-1");
    }

    @Test
    @DisplayName("登录/登出行的 bizType 必须为空，业务操作行反之")
    void eventTypeDrivesBizType() {
        SysOpLog login = new SysOpLog(null, LogEventType.LOGIN, null, "zhang",
                "登录", "auth", null, null, null, "10.0.0.1", "UA", "trace-login",
                LogResult.SUCCESS, AT);
        assertThat(login.bizType()).isNull();
        // 登录失败时 userId 可空（还没认出是谁），只留用户名
        assertThat(login.userId()).isNull();

        assertThatThrownBy(() -> new SysOpLog(null, LogEventType.LOGIN, 1L, "zhang",
                "登录", "auth", "角色授权", null, null, null, null, "trace", LogResult.SUCCESS, AT))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new SysOpLog(null, LogEventType.BIZ_OPERATION, 1L, "zhang",
                "导出报告", null, null, null, null, null, null, "trace", LogResult.SUCCESS, AT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("只增不删：无 delete/remove，且无可变字段入口")
    void appendOnly() {
        assertThat(Arrays.stream(SysOpLog.class.getMethods()).map(Method::getName)
                .filter(n -> n.equals("delete") || n.equals("remove")))
                .isEmpty();
        assertThat(Arrays.stream(SysOpLog.class.getMethods())
                .filter(m -> m.getParameterCount() == 1)
                .map(Method::getName)
                .filter(n -> n.startsWith("set") && n.length() > 3
                        && Character.isUpperCase(n.charAt(3))))
                .isEmpty();
    }

    @Test
    @DisplayName("traceId 由构造入参注入（不内部取 MDC，便于单测与回放）")
    void traceIdIsInjected() {
        SysOpLog log = bizLog("报告导出", "2026");
        assertThat(log.traceId()).isEqualTo("trace-op-1");
        new SysOpLog(null, LogEventType.BIZ_OPERATION, 1L, "zhang", "导出报告", null,
                "报告导出", "2026", null, null, null, null, LogResult.SUCCESS, AT);
    }

    private static SysOpLog bizLog(String bizType, String bizId) {
        return new SysOpLog(null, LogEventType.BIZ_OPERATION, 1L, "zhang", "导出报告", "report",
                bizType, bizId, "{\"format\":\"pdf\"}", "10.0.0.1", "UA", "trace-op-1",
                LogResult.SUCCESS, AT);
    }
}
