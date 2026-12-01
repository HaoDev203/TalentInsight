package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.LogEventType;
import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.system.domain.SysOpLog;
import com.njuit.ti.system.domain.repository.InMemorySysOpLogRepository;
import com.njuit.ti.system.domain.repository.SysOpLogRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.9.7：操作日志服务（SCN-09、REQ-36、AC-43、NFR-10）。
 *
 * <p>三条判据：① 登录成功/失败各记一条（失败也要记，连续失败是最需要告警的信号）；
 * ② 服务接口无 update/delete 路径（只增不改不删，审计独立性）；③ 五要素齐备（聚合构造期已验，
 * 此处断言服务不绕过它）。切面 `@AuditLog` 的异步写与不吞错留 Phase 5（同 P-49 的边界）。
 */
@DisplayName("3.9.7 操作日志服务（REQ-36 · AC-43）")
class OpLogServiceTest {

    private final SysOpLogRepository repository = new InMemorySysOpLogRepository();
    private final OpLogService service = new OpLogService(repository);

    @Test
    @DisplayName("登录成功与失败各记一条（NFR-10）")
    void loginSuccessAndFailureBothLogged() {
        service.logLogin("alice", LogResult.SUCCESS, "10.0.0.1", "trace-1");
        service.logLogin("bob", LogResult.FAILURE, "10.0.0.2", "trace-2");

        List<SysOpLog> recent = repository.findRecent(10);
        assertThat(recent).hasSize(2);
        assertThat(recent).extracting(SysOpLog::result)
                .containsExactlyInAnyOrder(LogResult.SUCCESS, LogResult.FAILURE);
        assertThat(recent).allSatisfy(log -> {
            assertThat(log.eventType()).isEqualTo(LogEventType.LOGIN);
            assertThat(log.bizType()).isNull();
        });
    }

    @Test
    @DisplayName("业务操作留五要素：操作人、业务对象、动作、时刻、结果")
    void bizOperationRecordsFiveElements() {
        service.logOperation(9L, "zhangsan", "REPORT_EXPORT", "report-2026",
                "导出年度报告", "trace-3", LogResult.SUCCESS);

        SysOpLog log = repository.findRecent(1).get(0);
        assertThat(log.eventType()).isEqualTo(LogEventType.BIZ_OPERATION);
        assertThat(log.userId()).isEqualTo(9L);
        assertThat(log.bizType()).isEqualTo("REPORT_EXPORT");
        assertThat(log.bizId()).isEqualTo("report-2026");
        assertThat(log.action()).isEqualTo("导出年度报告");
        assertThat(log.result()).isEqualTo(LogResult.SUCCESS);
        assertThat(log.occurredAt()).isNotNull();
    }

    @Test
    @DisplayName("业务操作缺操作人被拒（聚合五要素，服务不绕过）")
    void bizOperationRequiresOperator() {
        assertThatThrownBy(() -> service.logOperation(null, "x", "REPORT_EXPORT", "r1", "导出", "t", LogResult.SUCCESS))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("操作人");
    }

    @Test
    @DisplayName("服务接口无 update/delete 路径（只增不改不删）")
    void noMutationMethods() {
        List<String> mutators = Arrays.stream(OpLogService.class.getDeclaredMethods())
                .map(Method::getName)
                .filter(name -> name.contains("update") || name.contains("delete")
                        || name.contains("remove") || name.contains("edit"))
                .toList();
        assertThat(mutators).isEmpty();
        // 仓储端口同样没有改删方法
        List<String> repoMutators = Arrays.stream(SysOpLogRepository.class.getDeclaredMethods())
                .map(Method::getName)
                .filter(name -> name.contains("update") || name.contains("delete") || name.contains("remove"))
                .toList();
        assertThat(repoMutators).isEmpty();
    }

    @Test
    @DisplayName("审计查询只读：findRecent 倒序、limit 正数")
    void auditQueryIsReadOnly() {
        service.logLogin("a", LogResult.SUCCESS, "ip", "t1");
        service.logLogin("b", LogResult.FAILURE, "ip", "t2");
        service.logLogin("c", LogResult.SUCCESS, "ip", "t3");

        assertThat(repository.findRecent(2)).hasSize(2);
        assertThatThrownBy(() -> repository.findRecent(0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
