package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.system.application.DataScopeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.9.9：数据范围服务（SCN-09、REQ-33、AC-13、BI-08、plan 7.3）。
 *
 * <p>2.4.19/2.4.20 只验了「约束解析」（教师 internalOnly=true、聚合剔三字段），本类验的是
 * **把约束应用到数据**：① 教师查校外企业明细返回空集合（不是报错、不是 null）；
 * ② 聚合结果三类字段逐一剔除；③ 专业负责人不受企业过滤。约束来源只从 AuthContext 取（BI-08）。
 */
@DisplayName("3.9.9 数据范围服务（REQ-33 · AC-13 · BI-08）")
class DataScopeServiceTest {

    private final DataScopeService service = new DataScopeService();

    @Test
    @DisplayName("教师查明细：校外企业被过滤，只留校内（返回空集合而非报错）")
    void teacherDetailFiltersOutsideEnterprises() {
        List<DataScopeService.ScopedRow> rows = List.of(
                row(true, "校内企业A"), row(false, "校外企业B"), row(false, "校外企业C"));

        List<DataScopeService.ScopedRow> filtered = service.filterDetails(teacher(), rows);

        assertThat(filtered).hasSize(1);
        assertThat(filtered.get(0).payload().get("enterpriseName")).isEqualTo("校内企业A");
    }

    @Test
    @DisplayName("教师查明细：全是校外企业时返回空集合，不是 null")
    void teacherDetailAllOutsideReturnsEmptyList() {
        List<DataScopeService.ScopedRow> rows = List.of(row(false, "校外A"), row(false, "校外B"));

        List<DataScopeService.ScopedRow> filtered = service.filterDetails(teacher(), rows);

        assertThat(filtered).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("聚合结果：教师不出现企业名/帖子链接/企业标识三类字段（AC-13）")
    void teacherAggregateHidesEnterpriseFields() {
        Map<String, Object> aggregate = new LinkedHashMap<>();
        aggregate.put("total", 347);
        aggregate.put("enterpriseName", "某企业");
        aggregate.put("postUrl", "https://example.com/job/1");
        aggregate.put("enterpriseId", 9001L);
        aggregate.put("headcount", 100);

        Map<String, Object> sanitized = service.sanitizeAggregate(teacher(), aggregate);

        assertThat(sanitized).containsEntry("total", 347).containsEntry("headcount", 100);
        assertThat(sanitized).doesNotContainKeys("enterpriseName", "postUrl", "enterpriseId");
    }

    @Test
    @DisplayName("专业负责人：明细不过滤、聚合不剔字段")
    void majorLeaderNotFiltered() {
        List<DataScopeService.ScopedRow> rows = List.of(row(true, "校内"), row(false, "校外"));
        Map<String, Object> aggregate = Map.of("enterpriseName", "某企业", "total", 10);

        assertThat(service.filterDetails(majorLeader(), rows)).hasSize(2);
        assertThat(service.sanitizeAggregate(majorLeader(), aggregate)).containsKey("enterpriseName");
    }

    @Test
    @DisplayName("系统管理员查业务数据：40301，与 Resolver 一致（BI-08）")
    void sysAdminDenied() {
        assertThatThrownBy(() -> service.filterDetails(sysAdmin(), List.of(row(true, "x"))))
                .hasMessageContaining("管理员");
        assertThatThrownBy(() -> service.sanitizeAggregate(sysAdmin(), Map.of("total", 1)))
                .hasMessageContaining("管理员");
    }

    @Test
    @DisplayName("sanitize 不改原 map（防御性复制）")
    void sanitizeDoesNotMutateInput() {
        Map<String, Object> aggregate = new LinkedHashMap<>();
        aggregate.put("total", 1);
        aggregate.put("enterpriseName", "某企业");

        service.sanitizeAggregate(teacher(), aggregate);

        assertThat(aggregate).containsKey("enterpriseName");
    }

    private static DataScopeService.ScopedRow row(boolean internal, String name) {
        return new DataScopeService.ScopedRow(internal, Map.of("enterpriseName", name));
    }

    private static AuthContext teacher() {
        return new AuthContext(2001L, Set.of(RoleCode.TEACHER),
                DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE);
    }

    private static AuthContext majorLeader() {
        return new AuthContext(2002L, Set.of(RoleCode.MAJOR_LEADER), DataScope.SCHOOL_AND_REGION);
    }

    private static AuthContext sysAdmin() {
        return new AuthContext(2004L, Set.of(RoleCode.SYS_ADMIN), DataScope.ALL);
    }
}
