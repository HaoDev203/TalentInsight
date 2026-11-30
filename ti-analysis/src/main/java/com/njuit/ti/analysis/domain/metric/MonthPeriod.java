package com.njuit.ti.analysis.domain.metric;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自然月值对象（{@code YYYY-MM}），粒度推导的<b>唯一实现点</b>。
 *
 * <p>口径依据 spec MET-01（:352）「折线时间粒度：选季度则按天、选年度则按月」。
 * 年度固定 1~12 月；季度为连续 3 个自然月（Q1 1-3、Q2 4-6、Q3 7-9、Q4 10-12）。
 * 天数按日历推导（闰年 2 月 29 天），不写死 30/31。</p>
 *
 * <p>对应 tasks 2.1.9 / 2.1.10；判据要求服务层不得重复拼日期，故所有日期推导收敛在本类。</p>
 */
public record MonthPeriod(int year, int month) {

    private static final Pattern FORMAT = Pattern.compile("^(\\d{4})-(\\d{2})$");

    public MonthPeriod {
        if (year < 1970 || year > 9999) {
            throw new IllegalArgumentException("year 超出支持范围: " + year);
        }
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("month 必须在 1~12: " + month);
        }
    }

    public static MonthPeriod of(int year, int month) {
        return new MonthPeriod(year, month);
    }

    /**
     * 解析 {@code YYYY-MM}。年份必须 4 位、月份必须 2 位；不接受 {@code 2026-1} / {@code 2026/07}。
     */
    public static MonthPeriod parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("月份文本不能为 null");
        }
        Matcher matcher = FORMAT.matcher(text);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("月份格式必须为 YYYY-MM: " + text);
        }
        return of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
    }

    public LocalDate startDate() {
        return LocalDate.of(year, month, 1);
    }

    public LocalDate endDate() {
        return YearMonth.of(year, month).atEndOfMonth();
    }

    public List<LocalDate> days() {
        int length = YearMonth.of(year, month).lengthOfMonth();
        List<LocalDate> days = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            days.add(startDate().plusDays(i));
        }
        return days;
    }

    /**
     * 把一个锚点月按粒度展开成月份序列。
     *
     * @param granularity 季度 → 该月所在季度的 3 个月；年度 → 该年 12 个月
     * @return 按时间升序的月份列表
     */
    public List<MonthPeriod> expandBy(TimeGranularity granularity) {
        if (granularity == null) {
            throw new IllegalArgumentException("粒度不能为 null");
        }
        List<MonthPeriod> months = new ArrayList<>(granularity == TimeGranularity.YEAR ? 12 : 3);
        if (granularity == TimeGranularity.YEAR) {
            for (int m = 1; m <= 12; m++) {
                months.add(of(year, m));
            }
        } else {
            int firstMonthOfQuarter = ((month - 1) / 3) * 3 + 1;
            for (int i = 0; i < 3; i++) {
                months.add(of(year, firstMonthOfQuarter + i));
            }
        }
        return months;
    }

    /** 规范文本 {@code YYYY-MM}。 */
    public String text() {
        return "%04d-%02d".formatted(year, month);
    }

    @Override
    public String toString() {
        return text();
    }
}
