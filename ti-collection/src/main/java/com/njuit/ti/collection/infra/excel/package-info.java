/**
 * 采集域 Excel 导入模板（tasks 5.3.1~5.3.3）。
 *
 * <p>列定义、解析器、导出器三件套：{@link ImportTemplateColumns} 是唯一事实来源，
 * {@link ImportTemplateParser} 用 EasyExcel 逐行回调读回，{@link ImportTemplateExporter}
 * 生成含字段说明与示例行的标准模板。属 infra 层对文件格式的适配，不进 domain。
 *
 * <p>对应 SCN-01 / REQ-01 / AC-01；S-01（domain 不依赖本包）。
 */
package com.njuit.ti.collection.infra.excel;
