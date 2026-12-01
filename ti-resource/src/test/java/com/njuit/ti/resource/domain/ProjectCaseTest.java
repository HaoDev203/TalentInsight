package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.ProjectResourceType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.17：至少关联 1 个技能点（DC-09）、可关联跨课程多技能点、
 * 无资源文件不得计入覆盖率（D-32）。
 *
 * <p>「可下载」的判定按 DB 四列：{@code storagePath} 非空**且** {@code sizeBytes > 0}。
 * 不用单一 {@code fileUrl} 字段——{@code resource_file} 已由 DB-CUT-10 裁撤，
 * 文件元信息下沉为 {@code file_name / storage_path / content_type / size_bytes} 四列，
 * 只判路径会漏掉「路径有值但文件是 0 字节」这种上传中断的情形。
 *
 * <p>多对多用 {@link CaseKnowledgePoint} 关联实体表达，不落 JSON 数组：
 * 数组无法被外键约束、无法建唯一索引，也无法反查「某个知识点被哪些案例复用」。
 */
@DisplayName("2.2.17 项目案例（spec B.7 · DC-09 · D-32）")
class ProjectCaseTest {

    private static final LocalDateTime UPLOADED_AT = LocalDateTime.of(2026, 11, 30, 8, 0);

    @Test
    @DisplayName("零关联技能点被拒（DC-09）")
    void zeroKnowledgePointIsRejected() {
        assertThatThrownBy(() -> projectCase(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> projectCase(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("一个案例可关联跨课程多个技能点（D-30）")
    void caseMayCoverKnowledgePointsAcrossCourses() {
        ProjectCase projectCase = projectCase(List.of(
                new CaseKnowledgePoint(null, 1L, 501L),
                new CaseKnowledgePoint(null, 1L, 502L)));

        assertThat(projectCase.knowledgePointLinks()).hasSize(2);
        assertThat(projectCase.knowledgePointLinks())
                .extracting(CaseKnowledgePoint::knowledgePointId)
                .containsExactly(501L, 502L);
    }

    @Test
    @DisplayName("可下载 = storagePath 非空 且 sizeBytes > 0（D-32）")
    void countableRequiresPathAndPositiveSize() {
        assertThat(projectCaseWith("cases/a.zip", 1024L).countable()).isTrue();
        // 路径为空
        assertThat(projectCaseWith("  ", 1024L).countable()).isFalse();
        // 0 字节（上传中断）
        assertThat(projectCaseWith("cases/a.zip", 0L).countable()).isFalse();
    }

    @Test
    @DisplayName("资源类型恰 4 值（DICT-04）")
    void resourceTypeHasFourValues() {
        assertThat(Arrays.stream(ProjectResourceType.values()).map(ProjectResourceType::code).toList())
                .containsExactly("案例文档", "数据集", "代码工程", "实验指导");
    }

    @Test
    @DisplayName("关联实体自身校验：案例与技能点标识均不可为空")
    void linkRequiresBothEnds() {
        assertThatThrownBy(() -> new CaseKnowledgePoint(null, null, 501L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CaseKnowledgePoint(null, 1L, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ProjectCase projectCase(List<CaseKnowledgePoint> links) {
        return new ProjectCase(1L, "电商后台重构", ProjectResourceType.CODE_PROJECT,
                "case.zip", "cases/case.zip", "application/zip", 2048L,
                "电商订单履约", 9L, UPLOADED_AT, links);
    }

    private static ProjectCase projectCaseWith(String storagePath, long sizeBytes) {
        return new ProjectCase(1L, "电商后台重构", ProjectResourceType.CODE_PROJECT,
                "case.zip", storagePath, "application/zip", sizeBytes,
                "电商订单履约", 9L, UPLOADED_AT,
                List.of(new CaseKnowledgePoint(null, 1L, 501L)));
    }
}
