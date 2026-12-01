package com.njuit.ti.report.domain.repository;

import com.njuit.ti.report.domain.AnnualReport;

import java.util.Optional;

/**
 * 年度报告仓储端口（`annual_report` 聚合根；REQ-30~32、D-17、UK-31）。
 *
 * <p>调用点：3.8.2 `ReportGenerateService`（生成 / 重新生成）、3.8.4 `ReportQueryService`
 * （按年度查历史）。两个方法够用：**按年度取**、**整体回写**。
 *
 * <p>**没有「按 id 取」**：报告的对外入口是「哪一年」，`report_year` 是唯一键（D-17 一年一份），
 * 而 id 是自增实现细节。多开一个 `findById`，接口层就有可能用 id 拼出「同一年两份」的入口。
 *
 * <p>**重新生成不新增行**：AC-37 判据是「二次生成后报告表行数不变」，所以 `save` 对已存在
 * 的年度必须是更新（版本 +1 由聚合的 `reissue` 完成），实现侧不应改成 insert。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface AnnualReportRepository {

    /** 调用方：tasks 3.8.2（生成前查同年是否存在）、3.8.4（历史报告查询）。 */
    Optional<AnnualReport> findByYear(int reportYear);

    /**
     * 新建或整体回写（同一年度只一行，主键为空即新建，实现侧回填 id）。
     *
     * <p>调用方：tasks 3.8.2（生成 / 重新生成 / 落格式路径 / 归档）。
     */
    AnnualReport save(AnnualReport report);
}
