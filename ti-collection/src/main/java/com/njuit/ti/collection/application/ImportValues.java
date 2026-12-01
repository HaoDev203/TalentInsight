package com.njuit.ti.collection.application;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * 导入行的取值与解析工具（包内共用）。
 *
 * <p>抽出来是因为**两条入口必须用同一套解析**：模板导入（3.1.6 校验 → 3.1.8 入库）、
 * 接口接入（3.1.12）、手工补录（3.1.10）都要把「单元格文本」变成时间/整数/枚举。
 * 若各写一份，第一处偏差会以「同一条数据从接口进能过、从模板进被拒」的形式出现，
 * 而这种不一致在用例里几乎测不出来。
 *
 * <p>解析失败一律返回 {@code null}，由调用方决定是拒收还是取默认值——
 * **不在这里静默兜底**，兜底会让「采集时间填了下周三」变成「采集时间 = 今天」。
 */
final class ImportValues {

    private static final List<DateTimeFormatter> DATE_TIME_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ISO_LOCAL_DATE_TIME);

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd"));

    private ImportValues() {
    }

    /** 取去空白后的文本；缺失与空串等价，都返回 {@code null}。 */
    static String text(Map<String, String> values, String key) {
        if (values == null) {
            return null;
        }
        String value = values.get(key);
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static Integer parseInt(String text) {
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 支持 `yyyy-MM-dd HH:mm[:ss]`、ISO 与本系统常见的纯日期（按当日 00:00）。 */
    static LocalDateTime parseDateTime(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        for (DateTimeFormatter formatter : DATE_TIME_FORMATS) {
            try {
                return LocalDateTime.parse(trimmed, formatter);
            } catch (DateTimeParseException ignored) {
                // 换下一种格式
            }
        }
        for (DateTimeFormatter formatter : DATE_FORMATS) {
            try {
                return LocalDate.parse(trimmed, formatter).atStartOfDay();
            } catch (DateTimeParseException ignored) {
                // 全部失败返回 null
            }
        }
        return null;
    }
}
