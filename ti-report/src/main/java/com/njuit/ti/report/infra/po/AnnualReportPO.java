package com.njuit.ti.report.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * annual_report 的持久化对象（tasks 5.1.5）。
 *
 * <p>本表**没有 is_deleted / created_at / updated_at**：列清单严格照 db-design §6.2.6，
 * 报告生命周期由 {@code generated_at} / {@code archived_at} / {@code report_version} 表达。
 * 因此 PO 也不声明 isDeleted——全局逻辑删除只作用于「声明了该属性的实体」。
 *
 * <p>{@code snapshotMeta} 是 JSON 列，以字符串写入/读出：MySQL 接受合法 JSON 文本，
 * 用 String 可以避免为一个字段引入 JSON 类型处理器（口径与数值都在这一列里，
 * 结构由 {@code AnnualReportRepositoryImpl} 一处负责，不再散落到各适配器）。
 */
@TableName("annual_report")
public class AnnualReportPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Integer reportYear;
    public String title;
    public Integer reportVersion;
    public String dataStartMonth;
    public String dataEndMonth;
    /** JSON 文本：{calculatorVersion, paramValues, metrics} */
    public String snapshotMeta;
    public String docxPath;
    public String pdfPath;
    public String xlsxPath;
    /** ReportState.code() */
    public String status;
    public Long generatedBy;
    public LocalDateTime generatedAt;
    public LocalDateTime archivedAt;
}
