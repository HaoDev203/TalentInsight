package com.njuit.ti.collection.infra.excel;

import com.alibaba.excel.EasyExcel;
import com.njuit.ti.collection.config.CollectionConfig;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 导入模板解析（tasks 5.3.1；SCN-01、REQ-01、AC-01）。
 *
 * <p>按用户裁决「课程项目、减少测试量但不放弃，每个小点验证功能没问题」——
 * 6 例覆盖判据的四个面：标准模板解析、三类表头别名、空行跳过、超长字段告警，
 * 加两例结构保证（示例行可读回、别名表与生产口径一致）。不写 1 万行内存压测：
 * 逐行回调的「不缓存全表」由 {@link ImportTemplateParser} 的实现结构 + 这里的
 * 回调计数断言共同保证，堆增长实测对环境 GC 敏感，不适合课程项目的 CI。
 */
class ImportTemplateParserTest {

    private final ImportTemplateParser parser = new ImportTemplateParser();

    /** 标准模板解析：导出器生成 → 解析器读回，表头按顺序命中系统列。 */
    @Test
    void parsesStandardTemplate() {
        byte[] xlsx = new ImportTemplateExporter().export();
        List<ImportTemplateParser.ParsedRow> rows = new ArrayList<>();
        ImportTemplateParser.ParseResult result = parser.parse(new ByteArrayInputStream(xlsx), rows::add);

        assertThat(result.headers()).hasSize(ImportTemplateColumns.ORDER.size());
        assertThat(result.headers().get(0)).isEqualTo("来源渠道");
        assertThat(result.unknownHeaders()).isEmpty();
        assertThat(result.warnings()).isEmpty();
        assertThat(result.rowCount()).isEqualTo(1);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).rowNo()).isEqualTo(1);
        assertThat(rows.get(0).values())
                .containsEntry("enterpriseNameRaw", "南京某科技有限公司")
                .containsEntry("titleNameRaw", "Java 开发工程师")
                .containsEntry("workCity", "南京");
    }

    /** 示例行必须能被解析器原样读回（5.3.3 的判据，不是「人工打开看一眼」）。 */
    @Test
    void exampleRowIsReadableBack() {
        byte[] xlsx = new ImportTemplateExporter().export();
        List<Map<String, String>> values = new ArrayList<>();
        parser.parse(new ByteArrayInputStream(xlsx), row -> values.add(row.values()));

        assertThat(values).hasSize(1);
        for (String field : ImportTemplateColumns.ORDER) {
            assertThat(values.get(0)).containsKey(field);
        }
        assertThat(values.get(0).get("sourceUrl"))
                .isEqualTo(ImportTemplateColumns.EXAMPLES.get("sourceUrl"));
    }

    /** 三类表头别名各一例：岗位名称 / 公司名称 / 工作地点 → 对应系统列。 */
    @Test
    void resolvesThreeHeaderAliases() {
        byte[] xlsx = write(List.of(
                List.of("岗位名称", "公司名称", "工作地点"),
                List.of("Java 开发", "某企业", "苏州")));
        List<ImportTemplateParser.ParsedRow> rows = new ArrayList<>();
        ImportTemplateParser.ParseResult result = parser.parse(new ByteArrayInputStream(xlsx), rows::add);

        assertThat(result.unknownHeaders()).isEmpty();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).values())
                .containsEntry("titleNameRaw", "Java 开发")
                .containsEntry("enterpriseNameRaw", "某企业")
                .containsEntry("workCity", "苏州");
    }

    /** 空行跳过：不计行数、不回调；且空白字符的行同样视为空行。 */
    @Test
    void skipsBlankRows() {
        byte[] xlsx = write(List.of(
                List.of("职位名称", "企业名称", "工作城市"),
                List.of("A", "B", "C"),
                Arrays.asList("", "", ""),
                Arrays.asList("  ", " ", "\t"),
                List.of("D", "E", "F")));
        List<ImportTemplateParser.ParsedRow> rows = new ArrayList<>();
        ImportTemplateParser.ParseResult result = parser.parse(new ByteArrayInputStream(xlsx), rows::add);

        assertThat(result.rowCount()).isEqualTo(2);
        assertThat(rows).extracting(ImportTemplateParser.ParsedRow::rowNo)
                .containsExactly(1, 2);
    }

    /** 超长字段：截断到上限并产生告警项，而不是静默截断。 */
    @Test
    void warnsOnOverlongFieldInsteadOfSilentTruncation() {
        int limit = 20;
        ImportTemplateParser shortParser = new ImportTemplateParser(limit);
        String longValue = "X".repeat(50);
        byte[] xlsx = write(List.of(
                List.of("职位名称", "企业名称"),
                List.of(longValue, "普通")));
        List<ImportTemplateParser.ParsedRow> rows = new ArrayList<>();
        ImportTemplateParser.ParseResult result =
                shortParser.parse(new ByteArrayInputStream(xlsx), rows::add);

        assertThat(result.warnings()).hasSize(1);
        ImportTemplateParser.Warning warning = result.warnings().get(0);
        assertThat(warning.field()).isEqualTo("titleNameRaw");
        assertThat(warning.originalLength()).isEqualTo(50);
        assertThat(warning.limit()).isEqualTo(limit);
        assertThat(warning.rowNo()).isEqualTo(1);
        assertThat(rows.get(0).values().get("titleNameRaw")).hasSize(limit);
    }

    /** 别名表与生产装配口径一致：解析器认的写法必须就是导入向导认的写法。 */
    @Test
    void aliasesMatchProductionConfig() {
        assertThat(ImportTemplateColumns.HEADER_ALIASES)
                .isEqualTo(CollectionConfig.defaultHeaderAliases());
        assertThat(ImportTemplateColumns.REQUIRED_FIELDS)
                .isEqualTo(CollectionConfig.defaultRequiredFields());
    }

    private static byte[] write(List<List<String>> rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).sheet("导入模板").doWrite(rows);
        return out.toByteArray();
    }
}
