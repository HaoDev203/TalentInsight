package com.njuit.ti.report.infra.export;

import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.ReportExporter.Format;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

/**
 * xlsx 报告渲染（tasks 5.3.7；SCN-08、REQ-31、AC-38）。
 *
 * <p><b>明细数据 + 数值单元格为数字类型</b>：一行一个指标，B 列用
 * {@link Cell#setCellValue(double)} 写入，POI 落的是 {@code NUMERIC} 单元格，
 * 不是把数字转成字符串塞进去（后者在 Excel 里无法求和/排序，是导出的常见假绿）。
 *
 * <p><b>不可计算不写 0</b>（BI-12）：{@code value == null} 时 B 列留空、
 * C 列写原因。行数与快照的指标数严格一致（不含表头），测试逐行比对。
 */
final class XlsxReportExporter implements ReportRenderer {

    @Override
    public Format format() {
        return Format.XLSX;
    }

    @Override
    public String extension() {
        return "xlsx";
    }

    @Override
    public byte[] render(ReportSnapshot snapshot) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet sheet = workbook.createSheet("指标明细");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("指标编码");
            header.createCell(1).setCellValue("指标值");
            header.createCell(2).setCellValue("说明");

            int rowIndex = 1;
            for (Map.Entry<String, ReportMetric> entry : snapshot.metrics().entrySet()) {
                Row row = sheet.createRow(rowIndex++);
                row.createCell(0).setCellValue(entry.getKey());
                ReportMetric metric = entry.getValue();
                Cell valueCell = row.createCell(1, CellType.BLANK);
                if (metric.isUncomputable()) {
                    row.createCell(2).setCellValue(metric.reason());
                } else {
                    valueCell.setCellValue(metric.value());
                    row.createCell(2).setCellValue("");
                }
            }
            sheet.autoSizeColumn(0);
            sheet.autoSizeColumn(1);
            sheet.autoSizeColumn(2);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        }
    }
}
