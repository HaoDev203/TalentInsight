package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.TimeGranularity;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

/**
 * HTTP 查询参数 → {@link MetricFilter} 的统一装配（tasks 4.4.4 判据「两 Controller 共用组装逻辑」）。
 *
 * <p><b>为什么单独一个类。</b>看板、趋势、缺口分析三个入口收的是同一组参数（区域 + 时间窗 +
 * 岗位/技能），各写一遍的后果不是「重复」，而是**口径漂移**：某天趋势接口把 `region` 当成了省、
 * 看板当成了市，同一块区域在两张图上数字不同，而两边都不报错。装配只写一次，改也只改一处。
 *
 * <p><b>时间窗必填且不默认。</b>{@link MetricFilter} 的构造器已经拒空，这里只负责把字符串解析成
 * {@link MonthPeriod} 并把解析失败翻成 40001——AC-13 禁止「缺省即全量查询」，所以缺参不是
 * 「查全部」，是一个明确的错。
 *
 * <p><b>`region` 怎么拆成省/市。</b>上游只给了一个 `region`：命中 {@link Province} 的按**省**处理，
 * 否则按**市**处理（市名没有枚举可比，只能这样判）。这条规则写在注释里而不是散在三个控制器里，
 * 是为了让「为什么 `region=南京` 走的是 city」有一个可查的出处。
 */
final class AnalysisFilters {

    private AnalysisFilters() {
    }

    /**
     * 装配筛选条件。
     *
     * @param from       起始月，`yyyy-MM`，必填
     * @param to         结束月，`yyyy-MM`，必填
     * @param region     区域：命中省名则按省筛选，否则按市筛选；空 = 不限
     * @param positionId 标准岗位；空 = 不限
     * @param tagId      技能标签；空 = 不限
     * @throws BusinessException 40001 当月份缺失/格式错，或 id 非正
     */
    static MetricFilter filter(String from, String to, String region, Long positionId, Long tagId) {
        return filter(from, to, region, null, positionId, tagId);
    }

    /**
     * 装配筛选条件（含企业维度，供 REQ-10 的五维组合使用）。
     *
     * <p>五维里只有「企业」是汇总端点独有的：看板卡片（REQ-37~46）不按企业切，
     * 把它们合成一个方法会让看板端点也接受 `enterpriseId`，而那个参数在卡片上没有意义。
     * 故保留 5 参重载给看板与缺口分析，6 参给多维查询。
     *
     * @param enterpriseId 企业；空 = 不限
     */
    static MetricFilter filter(String from, String to, String region, Long enterpriseId,
                              Long positionId, Long tagId) {
        MonthPeriod fromMonth = month(from, "from");
        MonthPeriod toMonth = month(to, "to");
        String scope = trimToNull(region);
        String province = null;
        String city = null;
        if (scope != null) {
            if (isProvince(scope)) {
                province = scope;
            } else {
                city = scope;
            }
        }
        try {
            return new MetricFilter(fromMonth, toMonth, province, city, enterpriseId, positionId, tagId);
        } catch (IllegalArgumentException e) {
            // 「起始月晚于结束月」「id 非正」由类型守；接口层翻成 40001，别让它变成 50000
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
    }

    /**
     * 解析折线粒度：接受中文码（季度/年度）或枚举名（QUARTER/YEAR）。
     *
     * <p><b>不设默认值。</b>粒度决定点的密度与横轴含义（季度=按天、年度=按月），
     * 猜一个默认值意味着界面上的折线可能是另一种读法，而用户以为自己选的就是它。
     * 缺参是明确的错，与 AC-13 对时间窗的处理同一条理由。
     */
    static TimeGranularity granularity(String text) {
        String value = trimToNull(text);
        if (value == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "粒度必填：季度（按天）或年度（按月）");
        }
        for (TimeGranularity candidate : TimeGranularity.values()) {
            if (candidate.code().equals(value) || candidate.name().equalsIgnoreCase(value)) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.PARAM_INVALID,
                "未知粒度：%s（可选 季度/年度）", text);
    }

    /**
     * 判断 `region` 是否为省名。
     *
     * <p>`Province.of` 的设计语义是「不是中国大陆省级行政区就直接拒绝」，抛异常而非返 null——
     * 那是写入侧的约束。查询侧不能沿用：用户传 `region=南京` 是**正常**的市级下钻，
     * 不是非法省份。故这里只借它的枚举比对能力，把异常当作「不是省」吞掉，
     * 不上抛（否则每个市级查询都会变成 40001）。
     */
    private static boolean isProvince(String scope) {
        try {
            Province.of(scope);
            return true;
        } catch (IllegalArgumentException notAProvince) {
            return false;
        }
    }

    static MonthPeriod month(String text, String field) {
        String value = trimToNull(text);
        if (value == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "时间窗必填：%s 缺失时不得退化为全量查询（AC-13）", field);
        }
        try {
            return MonthPeriod.parse(value);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "月份格式应为 yyyy-MM：%s=%s", field, text);
        }
    }

    static long positive(Long id, String field) {
        if (id == null || id <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s 必须为正整数：%s", field, id);
        }
        return id;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
