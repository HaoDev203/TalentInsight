/**
 * 报告域三格式导出（tasks 5.3.4~5.3.7；SCN-08、REQ-31、AC-38）。
 *
 * <p>{@link com.njuit.ti.report.infra.export.FileReportExporter} 实现 domain 端口
 * {@code ReportExporter}，按格式分发给三个渲染器；docx 用外置模板做占位替换，
 * pdf 由同一份 docx 转换，xlsx 写数值单元格。渲染器只产字节，不碰 Spring 与文件 IO。
 *
 * <p>对应 S-01（domain 不依赖本包）、BI-11（口径只在 analysis 实现一次，报告不回算）。
 */
package com.njuit.ti.report.infra.export;
