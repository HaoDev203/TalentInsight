package com.njuit.ti.report.infra.export;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.ReportExporter.Format;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * docx 报告渲染（tasks 5.3.5；SCN-08、REQ-31、AC-38、OI-06）。
 *
 * <p><b>模板外置</b>：{@code resources/templates/report.docx}，说明性中文段落全在模板里，
 * 本类只把 {@code {{...}}} 占位符换成快照值——代码中没有硬编码段落。
 * 模板必须含 styles part（{@code word/styles.xml} + 正确的 styles 关系），
 * 否则 5.3.6 的 PDF 转换会在 {@code XWPFDocument.getStyle()} 报
 * 「Expecting one Styles document part, but found 0」（实测踩过，已固化在模板里）。
 *
 * <p><b>不可计算显式</b>：{@code value == null} 的指标写「不可计算（原因）」，
 * 绝不写 0（BI-12）。三格式用同一个 {@link #formatMetricLines} 口径，
 * AC-38 的数值一致性不靠三处各写一遍格式化逻辑。
 */
final class DocxReportExporter implements ReportRenderer {

    static final String TEMPLATE = "/templates/report.docx";

    @Override
    public Format format() {
        return Format.DOCX;
    }

    @Override
    public String extension() {
        return "docx";
    }

    @Override
    public byte[] render(ReportSnapshot snapshot) throws IOException {
        try (InputStream in = getClass().getResourceAsStream(TEMPLATE)) {
            if (in == null) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                        "报告模板缺失：%s", TEMPLATE);
            }
            try (XWPFDocument doc = new XWPFDocument(in)) {
                Map<String, String> vars = variables(snapshot);
                for (XWPFParagraph paragraph : doc.getParagraphs()) {
                    replacePlaceholders(paragraph, vars);
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                doc.write(out);
                return out.toByteArray();
            }
        }
    }

    /** 模板占位符取值；标题、口径、指标行都来自快照，代码不写死叙述文字。 */
    private static Map<String, String> variables(ReportSnapshot snapshot) {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("{{title}}", titleOf(snapshot));
        vars.put("{{period}}", snapshot.dataStartMonth() + " 至 " + snapshot.dataEndMonth());
        vars.put("{{calculatorVersion}}", snapshot.calculatorVersion());
        vars.put("{{metricLines}}", formatMetricLines(snapshot));
        return vars;
    }

    static String titleOf(ReportSnapshot snapshot) {
        return snapshot.dataEndMonth().substring(0, 4) + " 年度专业人才需求分析报告";
    }

    /**
     * 指标行文本：三格式共用的数值口径。
     *
     * <p>用 {@code ; } 分隔成一行而非多段落：模板里只有一个 {@code {{metricLines}}} 占位符，
     * 一行文本能让 docx 与由它派生的 PDF 携带完全相同的数字串，测试可逐一比对。
     */
    static String formatMetricLines(ReportSnapshot snapshot) {
        StringBuilder sb = new StringBuilder();
        snapshot.metrics().forEach((code, metric) -> {
            if (sb.length() > 0) {
                sb.append(" ; ");
            }
            sb.append(code).append(" = ");
            if (metric.isUncomputable()) {
                sb.append("不可计算（").append(metric.reason()).append("）");
            } else {
                sb.append(ReportNumbers.text(metric.value()));
            }
        });
        return sb.toString();
    }

    private static void replacePlaceholders(XWPFParagraph paragraph, Map<String, String> vars) {
        for (XWPFRun run : paragraph.getRuns()) {
            String text = run.getText(0);
            if (text == null) {
                continue;
            }
            String replaced = text;
            for (Map.Entry<String, String> entry : vars.entrySet()) {
                replaced = replaced.replace(entry.getKey(), entry.getValue());
            }
            if (!replaced.equals(text)) {
                run.setText(replaced, 0);
            }
        }
    }
}
