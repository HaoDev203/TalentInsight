package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.resource.domain.ProjectCase;

import java.util.List;
import java.util.Optional;

/**
 * 项目案例仓储端口（`project_case` 聚合根；D-30 独立实体多对多、AC-30/AC-60、D-32）。
 *
 * <p>调用点：3.6.6 `ProjectCaseService`（上传 / 跨课程检索 / 下载鉴权）、3.6.7/3.6.8
 * `CoverageService`（分子 = 已关联且**可下载**的案例，经 2.4.14 判定）。
 *
 * <p>**下载鉴权不在本端口**：短时令牌与文件卷由 Phase 5 的 `FileStorage` 承担（3.6.6 判据
 * 「下载经 5.4.2 的 `FileStorage` 与短时令牌，不裸链」）。端口若暴露「取文件流」的方法，
 * 鉴权就会被实现侧顺手绕开——那正是 BI-08 想避免的那类越权。
 *
 * <p>`findAll` 返回**全部案例**（含不可下载的）：`countable()` 的判定在 2.2.17/2.4.14，
 * 端口先按 `storagePath`/`sizeBytes` 过滤会让「无文件不计覆盖」这条规则出现第二处实现。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface ProjectCaseRepository {

    /** 调用方：tasks 3.6.6（下载前取元数据）。 */
    Optional<ProjectCase> findById(long caseId);

    /** 调用方：tasks 3.6.7 `CoverageService`（覆盖率分子原材料）。 */
    List<ProjectCase> findAll();

    /**
     * 按技能点取关联案例（跨课程检索的命中集）。
     *
     * <p>调用方：tasks 3.6.5/3.6.6（AC-30「跨课程检索命中并可下载」）。
     */
    List<ProjectCase> findByKnowledgePoint(long knowledgePointId);

    /**
     * 新建或整体回写，连同多对多关联一起落（主键为空即新建）。
     *
     * <p>调用方：tasks 3.6.6（上传 / 编辑关联）。
     */
    ProjectCase save(ProjectCase projectCase);
}
