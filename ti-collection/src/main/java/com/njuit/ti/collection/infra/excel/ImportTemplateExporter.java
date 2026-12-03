package com.njuit.ti.collection.infra.excel;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 标准导入模板导出器（tasks 5.3.3；SCN-01、REQ-01、AC-01）。
 *
 * <p><b>两个 sheet</b>：
 * <ul>
 *   <li>{@code 导入模板}——第 1 行表头（标准写法）+ 第 2 行示例数据；
 *       示例行刻意满足 3.1.6 的来源三要素与必填，能直接被
 *       {@link ImportTemplateParser} 读回（5.3.3 的判据由测试实测，不靠人工打开看）。</li>
 *   <li>{@code 字段说明}——系统列 / 标准表头 / 是否必填 / 填写说明 / 示例值，
 *       与 {@link ImportTemplateColumns#ORDER} 一一对应，不增不减。</li>
 * </ul>
 *
 * <p><b>为什么说明单独一个 sheet 而不是写在表头下方</b>：说明行一旦混进数据区，
 * 解析器就得靠「跳过第 2 行」这种魔数区分说明与数据；而导入向导允许用户改表头顺序，
 * 魔数会随顺序漂移。分 sheet 后解析器只读数据 sheet，说明纯给人看。
 *
 * <p><b>零文件 IO</b>：产出 {@code byte[]} 交给上层（HTTP 下载或落盘由调用方决定），
 * 本类不假定运行目录可写。
 */
public final class ImportTemplateExporter {

    public static final String DATA_SHEET = "导入模板";
    public static final String DOC_SHEET = "字段说明";

    /** 生成标准模板的 xlsx 字节。 */
    public byte[] export() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ExcelWriter writer = EasyExcel.write(out).autoCloseStream(false).build();
        try {
            WriteSheet data = EasyExcel.writerSheet(0, DATA_SHEET).build();
            writer.write(dataRows(), data);

            WriteSheet doc = EasyExcel.writerSheet(1, DOC_SHEET).build();
            writer.write(descriptionRows(), doc);
        } finally {
            writer.finish();
        }
        return out.toByteArray();
    }

    /** 表头行 + 示例行（顺序与 {@link ImportTemplateColumns#ORDER} 一致）。 */
    private static List<List<String>> dataRows() {
        List<List<String>> rows = new ArrayList<>();
        List<String> header = new ArrayList<>();
        List<String> example = new ArrayList<>();
        for (String field : ImportTemplateColumns.ORDER) {
            header.add(ImportTemplateColumns.STANDARD_HEADERS.get(field));
            example.add(ImportTemplateColumns.EXAMPLES.getOrDefault(field, ""));
        }
        rows.add(header);
        rows.add(example);
        return rows;
    }

    /** 字段说明：系统列 / 标准表头 / 必填 / 说明 / 示例值。 */
    private static List<List<String>> descriptionRows() {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("系统列", "标准表头", "是否必填", "填写说明", "示例值"));
        for (String field : ImportTemplateColumns.ORDER) {
            rows.add(List.of(
                    field,
                    ImportTemplateColumns.STANDARD_HEADERS.get(field),
                    ImportTemplateColumns.REQUIRED_FIELDS.contains(field) ? "必填" : "选填",
                    ImportTemplateColumns.DESCRIPTIONS.getOrDefault(field, ""),
                    ImportTemplateColumns.EXAMPLES.getOrDefault(field, "")));
        }
        return rows;
    }
}
