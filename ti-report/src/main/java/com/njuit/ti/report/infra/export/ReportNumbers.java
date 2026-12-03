package com.njuit.ti.report.infra.export;

/**
 * 报告数值的文本/单元格格式化（tasks 5.3.4~5.3.7；AC-38、BI-12）。
 *
 * <p>三格式必须显示同一个数字串：{@code Double 1000.0} 写成 {@code 1000} 而不是
 * {@code 1000.0}，{@code 98.3} 原样保留。若 docx/pdf 各写一套格式化，
 * 「抽 3 个指标断言数值一致」会在小数位上假绿。
 */
final class ReportNumbers {

    private ReportNumbers() {
    }

    /** 数值 → 展示文本：整数不带小数点，小数保留有效位。 */
    static String text(double value) {
        if (value == Math.rint(value) && !Double.isInfinite(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }
}
