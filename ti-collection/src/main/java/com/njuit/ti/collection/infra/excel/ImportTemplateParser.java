package com.njuit.ti.collection.infra.excel;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.event.AnalysisEventListener;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 导入模板解析器（tasks 5.3.2；SCN-01、REQ-01、AC-01、plan 5.1）。
 *
 * <p><b>逐行回调、不缓存全表</b>：{@link #parse} 接收 {@code Consumer<ParsedRow>}，
 * 每读到一行就交出去，本类只累计行数与<b>稀疏的</b>告警项。1 万行导入时堆增长与行数无关
 * （唯一的 {@code List} 是 warnings，只在超长字段出现时才有元素）——若把行收进 List，
 * 「1 万行 < 100MB」这条判据就变成对 GC 时机下注，且大文件必然 OOM。
 *
 * <p><b>表头别名</b>：模板里「岗位名称 / 公司名称 / 工作地点」都要映射到系统列
 * （{@link ImportTemplateColumns#HEADER_ALIASES}），标准表头与别名走同一条匹配路径。
 * 无法识别的列不阻断导入，只记录到 {@link ParseResult#unknownHeaders()} 供向导提示。
 *
 * <p><b>空行跳过</b>：整行单元格 trim 后全空即跳过，不计入行数、不回调。
 * EasyExcel 自身也会跳过全空行，但这里仍显式判断——依赖库行为会让「一个空格的行」
 * 变成一条字段全空的数据，而那种行在界面上看起来就是空的。
 *
 * <p><b>超长字段：截断 + 告警，不静默</b>：超过
 * {@link ImportTemplateColumns#MAX_CELL_LENGTH} 的单元格截到上限并产生一条
 * {@link Warning}（带行号、列名、原长度）。静默截断会让用户以为数据完整入库。
 */
public final class ImportTemplateParser {

    private final int maxCellLength;

    public ImportTemplateParser() {
        this(ImportTemplateColumns.MAX_CELL_LENGTH);
    }

    /** @param maxCellLength 单元格文本上限；用于测试构造超长场景，生产走默认值 */
    public ImportTemplateParser(int maxCellLength) {
        if (maxCellLength <= 0) {
            throw new IllegalArgumentException("单元格长度上限必须为正数");
        }
        this.maxCellLength = maxCellLength;
    }

    /**
     * 解析标准模板。
     *
     * @param input 模板 xlsx 输入流（调用方负责关闭）
     * @param sink  逐行回调；不能为 null
     */
    public ParseResult parse(InputStream input, Consumer<ParsedRow> sink) {
        Objects.requireNonNull(input, "模板输入流不能为空");
        Objects.requireNonNull(sink, "逐行回调不能为空");
        Listener listener = new Listener(sink, maxCellLength);
        EasyExcel.read(input, listener).sheet().doRead();
        return listener.result();
    }

    /**
     * 只取表头（T-05 字段映射建议的输入）。
     *
     * <p>仍然走 {@link #parse}：EasyExcel 的表头回调只在下发数据行之前触发，
     * 「只读表头」的省事写法要靠 `AnalysisContext#interrupt()` 中断读取，
     * 那是把异常流当控制流用。这里改为扫一遍再取 {@code headers}——
     * 文件上限 20MB（5.4.2），且该端点每次导入只调一次，代价可接受。
     */
    public List<String> readHeaders(InputStream input) {
        Objects.requireNonNull(input, "模板输入流不能为空");
        Listener listener = new Listener(row -> { }, maxCellLength);
        EasyExcel.read(input, listener).sheet().doRead();
        return listener.result().headers();
    }

    /** 一条已解析的数据行：{@code rowNo} 从 1 起（表头不计），与 {@code imp_row_result.row_no} 同口径。 */
    public record ParsedRow(int rowNo, Map<String, String> values) {
        public ParsedRow {
            values = values == null ? Map.of() : Map.copyOf(values);
        }
    }

    /** 超长字段告警项。 */
    public record Warning(int rowNo, String field, int originalLength, int limit) {
    }

    /** 解析汇总：不含行数据（行已逐条回调出去）。 */
    public record ParseResult(int rowCount, List<String> headers,
                              List<String> unknownHeaders, List<Warning> warnings) {
        public ParseResult {
            headers = List.copyOf(headers);
            unknownHeaders = List.copyOf(unknownHeaders);
            warnings = List.copyOf(warnings);
        }
    }

    private static final class Listener extends AnalysisEventListener<Map<Integer, String>> {

        private final Consumer<ParsedRow> sink;
        private final int maxCellLength;
        /** 列序号 → 系统列；只存映射，不存行。 */
        private final Map<Integer, String> columnByIndex = new LinkedHashMap<>();
        private final List<String> headers = new ArrayList<>();
        private final List<String> unknownHeaders = new ArrayList<>();
        private final List<Warning> warnings = new ArrayList<>();
        private int rowCount;

        private Listener(Consumer<ParsedRow> sink, int maxCellLength) {
            this.sink = sink;
            this.maxCellLength = maxCellLength;
        }

        @Override
        public void invokeHeadMap(Map<Integer, String> headMap, AnalysisContext context) {
            columnByIndex.clear();
            headers.clear();
            unknownHeaders.clear();
            for (Map.Entry<Integer, String> entry : headMap.entrySet()) {
                String text = entry.getValue() == null ? "" : entry.getValue().trim();
                headers.add(text);
                String systemField = resolve(text);
                if (systemField == null) {
                    if (!text.isEmpty()) {
                        unknownHeaders.add(text);
                    }
                } else {
                    columnByIndex.put(entry.getKey(), systemField);
                }
            }
        }

        @Override
        public void invoke(Map<Integer, String> data, AnalysisContext context) {
            Map<String, String> values = new HashMap<>();
            boolean blank = true;
            for (Map.Entry<Integer, String> column : columnByIndex.entrySet()) {
                String raw = data.get(column.getKey());
                String text = raw == null ? "" : raw;
                if (!text.trim().isEmpty()) {
                    blank = false;
                }
                if (text.length() > maxCellLength) {
                    warnings.add(new Warning(rowCount + 1, column.getValue(),
                            text.length(), maxCellLength));
                    text = text.substring(0, maxCellLength);
                }
                values.put(column.getValue(), text);
            }
            if (blank) {
                return;  // 空行跳过，不计行号
            }
            rowCount++;
            sink.accept(new ParsedRow(rowCount, values));
        }

        @Override
        public void doAfterAllAnalysed(AnalysisContext context) {
            // 无全表缓存，无需收尾
        }

        private ParseResult result() {
            return new ParseResult(rowCount, headers, unknownHeaders, warnings);
        }

        /** 表头文本 → 系统列：先认标准表头，再认别名（同一列多个别名只取首个命中）。 */
        private static String resolve(String header) {
            if (header.isEmpty()) {
                return null;
            }
            for (Map.Entry<String, String> e : ImportTemplateColumns.STANDARD_HEADERS.entrySet()) {
                if (e.getValue().equals(header)) {
                    return e.getKey();
                }
            }
            for (Map.Entry<String, List<String>> e : ImportTemplateColumns.HEADER_ALIASES.entrySet()) {
                for (String alias : e.getValue()) {
                    if (alias.equals(header)) {
                        return e.getKey();
                    }
                }
            }
            return null;
        }
    }
}
