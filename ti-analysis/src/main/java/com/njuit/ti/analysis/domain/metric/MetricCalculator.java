package com.njuit.ti.analysis.domain.metric;

import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.Track;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 指标计算器（tasks 2.4.6 起 · REQ-37/REQ-40 · plan 4.4 / 5.4）。
 *
 * <p><b>本类不含 SQL，也不接收查询对象。</b>入参是 SQL 已经聚合好的「本期／同期／上期」基础值——
 * 这是 plan 4.4 第 1 条的分工：SQL 只负责取三档聚合，派生值全部在应用层算。这样做是为了让
 * 「口径只写一次」（BI-11）成立：口径若散在多条 SQL 里，同一指标会因筛选条件不同算出两个值，
 * 而差异在任何一个数字上都看不出来。
 *
 * <p><b>一个可展示数值一个方法</b>，方法各返回一个 {@link MetricValue}。MET-01 的同比与环比、
 * MET-04 的主体数与覆盖城市数都是界面上并列的数字，故各占一个方法。
 *
 * <p><b>{@code delta} 的量纲随指标变</b>：MET-01 是百分比，MET-04 的季度新增是**绝对家数**
 * （AC-57 要求显示 416，不是 +1.49%）。同一个字段承载两种量纲是 spec :352/:355 的口径本身决定的，
 * 调用方必须结合指标编码与 {@code deltaType} 解读，不能一律当百分比渲染。
 *
 * <p>对应 tasks 2.4.6 / 2.4.8 / 2.4.10：已落 MET-01（同比／环比／企业主体／覆盖城市）、MET-02（标签总数／季度与年度新增／紧缺数）、
 * MET-03（AI 协同占比 + PP／未判定数）、MET-04（赛道分布／目标企业占比）、MET-08（极差／倍数）、
 * MET-06（月度总量 + 环比／分类总量 + 同比）、MET-10（数据质量）。
 * <b>尚未落地</b>：MET-10 的「覆盖」（无计算对象，见 tasks P-20）。
 * 本类不预留空方法——未实现的指标在类型上就不存在，避免「有方法但返回 null」被误用。
 *
 * <p><b>赛道分布走记录、占比走 MetricValue</b>：分布是六个数（四类 + 其他 + 未判定），一个
 * {@link MetricValue} 只承载一个可展示数值，故 {@link TrackBreakdown} 单独成形——这不是对
 * 「一个数值一个方法」的例外，而是同一原则在多值指标上的必然结果。
 *
 * <p><b>MET-06 与 MET-08 只做派生值，不做分组与判定</b>：MET-06 的入参已是「按 (月份, 分类) 聚合」的数，
 * 分类判定属归一环节（tasks P-21）；MET-08 的城市列表来自 SQL 的 {@code GROUP BY city}。本类若自己分组，
 * 同一口径就会在两处实现（BI-11）。
 */
public final class MetricCalculator {

    /**
     * 口径版本（BI-11）。plan 6.2 规定版本的对外出口是 {@code MetricCatalog} 常量类；
     * 该类尚未落地，故此处先给单一版本号，待 2.x 落地 {@code MetricCatalog} 后改为按指标取版本。
     */
    public static final String CALCULATOR_VERSION = "v1";

    /** 「基数为 0」的原因文本，与 plan 10.2 表 2 的 {@code reason=基数为0} 逐字一致。 */
    static final String REASON_ZERO_BASE = "基数为0";

    /**
     * MET-03 当期没有任何已判定岗位：占比缺分母。
     *
     * <p>与 {@link #REASON_ZERO_BASE} 分开命名不是措辞洁癖：「今年一条都没判定」说明采集或判定
     * 未跑，应去看任务状态；「去年没有已判定」只影响 PP，当期占比照常可读。两者同文案会让
     * 排障时找错方向。</p>
     */
    static final String REASON_NO_JUDGED = "无已判定样本";

    /**
     * 比率类指标的分母为 0 时的原因。
     *
     * <p>MET-08 的倍数分母是「城市最小岗位数」，与同比/环比的「基期值」不是同一个量，
     * 故单列一条文案：看到「最小值为0」应当去查是不是某个城市一条岗位都没有，
     * 而不是去查去年或上季度的数据。</p>
     */
    static final String REASON_ZERO_MIN = "最小值为0";

    /**
     * 没有任何可比较的数据（MET-08 的城市列表为空）。
     *
     * <p>与 {@link #REASON_ZERO_MIN} 区分：没有城市是**数据没到**，最小值为 0 是**数据到了但该城市为空**，
     * 两者的排查方向完全不同（一个看采集/筛选条件，一个看该城市的需求量）。</p>
     */
    static final String REASON_NO_DATA = "无数据";

    /**
     * MET-04 目标企业占比：有企业，但赛道<b>一个都没判</b>（{@code track IS NULL} 覆盖全部）。
     *
     * <p>与 {@link #REASON_ZERO_BASE} 区分：赛道判定（T-04）没跑，占比缺的是分母而不是基数；
     * 与 {@link #REASON_NO_JUDGED} 也区分——后者查的是 AI 协同判定，这里查的是企业赛道判定。
     * 三种情形落在不同的表、不同的任务上，共用一条文案会把排障引向错误方向。</p>
     */
    static final String REASON_NO_JUDGED_TRACK = "赛道无已判定企业";

    /**
     * MET-01 的三档聚合值。
     *
     * @param current            本期去重岗位数
     * @param samePeriodLastYear 去年同期（同比基数）
     * @param previousPeriod     上一期（环比基数）
     */
    public record PositionCounts(long current, long samePeriodLastYear, long previousPeriod) {

        public PositionCounts {
            requireNonNegative(current, "本期岗位数");
            requireNonNegative(samePeriodLastYear, "同期岗位数");
            requireNonNegative(previousPeriod, "上期岗位数");
        }
    }

    /**
     * MET-04 的两档聚合值。
     *
     * @param current        本季度去重企业主体数
     * @param previousPeriod 上季度去重企业主体数（季度新增 = current − previousPeriod）
     */
    public record EnterpriseCounts(long current, long previousPeriod) {

        public EnterpriseCounts {
            requireNonNegative(current, "本期企业数");
            requireNonNegative(previousPeriod, "上期企业数");
        }
    }

    /**
     * MET-01 同比：(本期 − 同期) / 同期 × 100%（spec :352）。
     *
     * @return 同期为 0 时 {@code delta=null} + 原因「基数为0」，{@code value} 照常返回
     */
    public MetricValue calcPositionCount(PositionCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-01 的聚合值不能为空");
        }
        return ratio(counts.current(), counts.samePeriodLastYear(), DeltaType.YOY);
    }

    /**
     * MET-01 环比：(本期 − 上期) / 上期 × 100%（spec :352）。
     *
     * <p>与同比分成两个方法而不是塞进一个：{@link MetricValue} 只有一个 {@code delta}，
     * 而 AC-44 要求「显示同比值，同时给出环比值」——两个变化量必须各自成形，否则其中一个会被覆盖。
     *
     * @return 上期为 0 时 {@code delta=null} + 原因「基数为0」
     */
    public MetricValue calcPositionCountChain(PositionCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-01 的聚合值不能为空");
        }
        return ratio(counts.current(), counts.previousPeriod(), DeltaType.CHAIN);
    }

    /**
     * MET-04 企业主体数 + 季度新增（spec :355、AC-57）。
     *
     * <p>{@code delta} 是<b>绝对家数</b>，不是百分比：AC-57 的验收原文是「显示总数 28416、季度新增 416」。
     * 因此上季度为 0 时增量等于本期数，**仍然可算**——绝对增量不以基数为分母，不套「基数为0」。
     *
     * @return {@code value}=本期企业数，{@code delta}=季度新增（可为负）
     */
    public MetricValue calcEnterpriseCount(EnterpriseCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-04 的聚合值不能为空");
        }
        double added = counts.current() - counts.previousPeriod();
        return new MetricValue((double) counts.current(), added, DeltaType.CHAIN,
                null, CALCULATOR_VERSION);
    }

    /**
     * MET-04 覆盖城市数 = 时间范围内企业分布的城市数量（spec :355）。
     *
     * <p>该口径没有同比/环比，故 {@code delta} 与 {@code deltaType} 均为空——<b>不是</b>「不可计算」，
     * 所以不能借 {@code reason} 占位。
     *
     * @param cityCount 已由 SQL 去重统计的城市数
     */
    public MetricValue calcCityCount(long cityCount) {
        requireNonNegative(cityCount, "覆盖城市数");
        return new MetricValue((double) cityCount, null, null, null, CALCULATOR_VERSION);
    }

    /**
     * MET-03 的两期聚合值（AI 协同数 / 已判定数 / 未判定数）。
     *
     * <p>分子分母都只收「已判定」口径的数字，未判定单列一列——这是 D-35 三态在类型上的落点：
     * {@code is_ai_related} 为 NULL 的岗位既不进分子也不进分母，只经 {@code currentUndetermined}
     * 单独展示。若把它并进分母（当「否」）会压低占比，并进分子（当「是」）会抬高占比，
     * 两种错法都不报错（db-design §964：分子 {@code = 1}、分母 {@code IS NOT NULL}）。</p>
     *
     * @param currentAi           当期 AI 协同岗位数（{@code is_ai_related = 1}）
     * @param currentJudged       当期已判定岗位数（{@code is_ai_related IS NOT NULL}）
     * @param currentUndetermined 当期未判定岗位数（{@code is_ai_related IS NULL}）
     * @param baseAi              去年同期 AI 协同岗位数
     * @param baseJudged          去年同期已判定岗位数
     */
    public record AiRatioCounts(
            long currentAi, long currentJudged, long currentUndetermined,
            long baseAi, long baseJudged) {

        public AiRatioCounts {
            requireNonNegative(currentAi, "当期 AI 协同岗位数");
            requireNonNegative(currentJudged, "当期已判定岗位数");
            requireNonNegative(currentUndetermined, "当期未判定岗位数");
            requireNonNegative(baseAi, "去年同期 AI 协同岗位数");
            requireNonNegative(baseJudged, "去年同期已判定岗位数");
            if (currentAi > currentJudged) {
                throw new IllegalArgumentException(
                        "AI 协同岗位数不能大于已判定岗位数: " + currentAi + " > " + currentJudged);
            }
            if (baseAi > baseJudged) {
                throw new IllegalArgumentException(
                        "去年同期 AI 协同岗位数不能大于已判定岗位数: " + baseAi + " > " + baseJudged);
            }
        }
    }

    /**
     * MET-03 AI 协同岗位占比 + PP 差值（spec :354、AC-47）。
     *
     * <p><b>PP 是两个占比直接相减，不是增长率</b>（spec :91）：34.7% − 28.5% = 6.2 PP。
     * 若误用增长率口径会得 (34.7−28.5)/28.5×100 = 21.75%，界面上两者都可能写成「+6.2%」，
     * 但一个回答「多了几个百分点」、一个回答「比去年多了两成」，完全不是一回事。</p>
     *
     * <p><b>两种不可计算严格区分</b>：当期已判定为 0 → {@code value=null} +「无已判定样本」；
     * 去年已判定为 0 → 当期占比照常返回，只有 {@code delta=null} +「基数为0」（BI-12）。</p>
     */
    public MetricValue calcAiPositionRatio(AiRatioCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-03 的聚合值不能为空");
        }
        if (counts.currentJudged() == 0) {
            return new MetricValue(null, null, DeltaType.PP, REASON_NO_JUDGED, CALCULATOR_VERSION);
        }
        double currentRatio = round2(counts.currentAi() * 100.0 / counts.currentJudged());
        if (counts.baseJudged() == 0) {
            return new MetricValue(currentRatio, null, DeltaType.PP, REASON_ZERO_BASE, CALCULATOR_VERSION);
        }
        double baseRatio = round2(counts.baseAi() * 100.0 / counts.baseJudged());
        return new MetricValue(currentRatio, round2(currentRatio - baseRatio), DeltaType.PP,
                null, CALCULATOR_VERSION);
    }

    /**
     * MET-03 未判定岗位数：单列展示，不参与占比计算（D-35、DC-07）。
     *
     * <p>它没有同比/环比口径，{@code delta} 与 {@code deltaType} 均为空；未判定为 0 时返回
     * {@code 0.0}——「一个都没漏判」是可计算的真实值，不能与「不可计算」混同。</p>
     */
    public MetricValue calcAiUndetermined(AiRatioCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-03 的聚合值不能为空");
        }
        return new MetricValue((double) counts.currentUndetermined(), null, null, null, CALCULATOR_VERSION);
    }

    /**
     * MET-02 的三档聚合值（+ 紧缺数）。
     *
     * <p>四个数同源于 {@code skill_tag} 一次扫描，故放在同一个 record 里：若拆成多个入参对象，
     * 调用方要自己保证它们来自同一次查询，而这个约束在类型上看不出来。</p>
     *
     * @param current            当期外部技能标签去重数
     * @param previousQuarter    上季度外部技能标签去重数（季度新增 = current − previousQuarter）
     * @param samePeriodLastYear 去年同期外部技能标签去重数（年度新增 = current − samePeriodLastYear）
     * @param unmapped           其中 {@code mapped_to_id IS NULL} 的数量——未映射到任何课程标签，计入紧缺
     */
    public record SkillTagCounts(long current, long previousQuarter, long samePeriodLastYear, long unmapped) {

        public SkillTagCounts {
            requireNonNegative(current, "当期标签数");
            requireNonNegative(previousQuarter, "上季度标签数");
            requireNonNegative(samePeriodLastYear, "去年同期标签数");
            requireNonNegative(unmapped, "未映射标签数");
            if (unmapped > current) {
                throw new IllegalArgumentException(
                        "未映射标签数不能大于标签总数: " + unmapped + " > " + current);
            }
        }
    }

    /**
     * MET-02 去重后外部技能标签数量 + 季度新增（spec :353、AC-46、OI-14）。
     *
     * <p>总数只含<b>外部</b>标签：AC-46 的原文是「外部技能标签 326 个，其中 40 个未映射」，
     * 课程技能标签本身就是映射目标，混进来会让「未映射占比」失去意义（OI-14 裁「按外部标签去重数」）。
     * 去重由 {@code uk_tag_name_norm} 保证（一词一行），SQL 侧用 {@code COUNT(*)} 即可，不必套 DISTINCT。</p>
     *
     * <p>{@code delta} 是<b>绝对家数</b>而不是百分比（沿用 MET-04 口径）：上季度为 0 时新增量
     * 等于本期数，仍然可算，不套「基数为0」。</p>
     */
    public MetricValue calcSkillTagCount(SkillTagCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-02 的聚合值不能为空");
        }
        double added = counts.current() - counts.previousQuarter();
        return new MetricValue((double) counts.current(), added, DeltaType.CHAIN,
                null, CALCULATOR_VERSION);
    }

    /**
     * MET-02 年度新增 = 本期 − 上年同期（spec :353「年度比上年年度的新增量」）。
     *
     * <p>与季度新增分成两个方法而不是叠进同一个 {@code delta}：{@link MetricValue} 只有一个变化量，
     * 而 REQ-38 要求季度与年度两个新增量并存，靠 {@code deltaType}（CHAIN / YOY）区分。</p>
     */
    public MetricValue calcSkillTagAddedYearly(SkillTagCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-02 的聚合值不能为空");
        }
        double added = counts.current() - counts.samePeriodLastYear();
        return new MetricValue((double) counts.current(), added, DeltaType.YOY,
                null, CALCULATOR_VERSION);
    }

    /**
     * MET-02 紧缺数 = 未被映射到任何课程技能标签的外部标签数量（spec :353、AC-46）。
     *
     * <p>口径落在 {@code skill_tag.mapped_to_id IS NULL}——db-design §5.1 的列说明即「NULL=未映射，
     * 计入紧缺」（BI-10）。该口径没有同比/环比，故 {@code delta} 与 {@code deltaType} 均为空；
     * 这<b>不是</b>「不可计算」，所以不能借 {@code reason} 占位。</p>
     */
    public MetricValue calcSkillShortage(SkillTagCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-02 的聚合值不能为空");
        }
        return new MetricValue((double) counts.unmapped(), null, null, null, CALCULATOR_VERSION);
    }

    /**
     * MET-10 数据质量的聚合值。
     *
     * @param importedTotal   时间范围内导入的全部岗位条数（分母）
     * @param softwareRelated 其中被判定为软件相关行业的条数（分子）
     */
    public record DataQualityCounts(long importedTotal, long softwareRelated) {

        public DataQualityCounts {
            requireNonNegative(importedTotal, "导入总数");
            requireNonNegative(softwareRelated, "软件相关条数");
            if (softwareRelated > importedTotal) {
                throw new IllegalArgumentException(
                        "软件相关条数不能大于导入总数: " + softwareRelated + " > " + importedTotal);
            }
        }
    }

    /**
     * MET-10 数据质量 = 软件相关岗位 ÷ 导入数据总量（spec :362、AC-53）。
     *
     * <p><b>分母只统计导入数据</b>（spec :362「覆盖与质量仅统计导入数据」）：外部采集帖不参与，
     * 否则「导入质量」会混进采集侧的口径。</p>
     *
     * <p><b>两种零严格区分</b>（BI-12）：未导入任何数据 → 分母为 0，{@code value=null} +「基数为0」，
     * 此时质量无从谈起；导入了但没有一条软件相关 → {@code 0.0}，这是真实的 0%，照常展示。</p>
     *
     * <p><b>「覆盖」不在本方法内</b>：spec 只给了「仅统计导入数据」这一定语，没有定义计算对象
     * （岗位数／企业数／导入条数），见 tasks P-20 待裁决。</p>
     */
    public MetricValue calcDataQuality(DataQualityCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-10 的聚合值不能为空");
        }
        if (counts.importedTotal() == 0) {
            return new MetricValue(null, null, null, REASON_ZERO_BASE, CALCULATOR_VERSION);
        }
        double quality = round2(counts.softwareRelated() * 100.0 / counts.importedTotal());
        return new MetricValue(quality, null, null, null, CALCULATOR_VERSION);
    }

    /**
     * MET-08 的区域聚合行（一个城市及其岗位数）。
     *
     * @param city  城市名（非空——空城市会让区域对比失去维度）
     * @param count 该城市岗位数
     */
    public record CityCount(String city, long count) {

        public CityCount {
            if (city == null || city.isBlank()) {
                throw new IllegalArgumentException("城市名不能为空");
            }
            requireNonNegative(count, "城市岗位数");
        }
    }

    /**
     * MET-08 极差 = 最大值 − 最小值（spec :358 有明文算式）。
     *
     * <p>极差是<b>减法</b>，最小值是 0 也照算（27/12/0 的极差就是 27）；只有「一个城市都没有」时
     * 才不可计算——此时不是 0，而是「无数据」（BI-12）。</p>
     */
    public MetricValue calcRegionRange(List<CityCount> cities) {
        if (cities == null) {
            throw new IllegalArgumentException("MET-08 的城市列表不能为空");
        }
        if (cities.isEmpty()) {
            return new MetricValue(null, null, null, REASON_NO_DATA, CALCULATOR_VERSION);
        }
        long max = Long.MIN_VALUE;
        long min = Long.MAX_VALUE;
        for (CityCount city : cities) {
            max = Math.max(max, city.count());
            min = Math.min(min, city.count());
        }
        return new MetricValue((double) (max - min), null, null, null, CALCULATOR_VERSION);
    }

    /**
     * MET-08 倍数 = <b>最大值 ÷ 最小值</b>（spec 只给极差算式，「另给倍数」取本口径，见 tasks P-22）。
     *
     * <p>不是 {@code (max − min) ÷ min}：27 城 vs 3 城时前者是 9.0 倍（「杭州是苏州的 9 倍」），
     * 后者是 8.0 倍（「比苏州多 8 倍」）。两种读法都成立，但界面上只写「9 倍」时无法分辨，
     * 故口径必须固定在用例里。</p>
     *
     * <p>最小值为 0 时不可计算（除零，BI-12）；单城市 {@code max = min} 时倍数为 <b>1.0</b>，
     * 是真实值而非不可计算。</p>
     */
    public MetricValue calcRegionRatio(List<CityCount> cities) {
        if (cities == null) {
            throw new IllegalArgumentException("MET-08 的城市列表不能为空");
        }
        if (cities.isEmpty()) {
            return new MetricValue(null, null, null, REASON_NO_DATA, CALCULATOR_VERSION);
        }
        long max = Long.MIN_VALUE;
        long min = Long.MAX_VALUE;
        for (CityCount city : cities) {
            max = Math.max(max, city.count());
            min = Math.min(min, city.count());
        }
        if (min == 0) {
            return new MetricValue(null, null, null, REASON_ZERO_MIN, CALCULATOR_VERSION);
        }
        return new MetricValue(round2(max * 1.0 / min), null, null, null, CALCULATOR_VERSION);
    }

    /**
     * MET-06 的月度聚合值（当月新增有效职位数 + 上月数）。
     *
     * @param current        当月新增数（有效职位，计数口径见 OI-10）
     * @param previousPeriod 上月新增数（环比基数）
     */
    public record MonthlyIndustryCounts(long current, long previousPeriod) {

        public MonthlyIndustryCounts {
            requireNonNegative(current, "当月新增职位数");
            requireNonNegative(previousPeriod, "上月新增职位数");
        }
    }

    /**
     * MET-06 当月新增总量 + 环比（spec :356「横轴月份、纵轴当月新增有效职位数量；悬浮显示环比」）。
     *
     * <p><b>不判定分类、不做分组</b>：入参是 SQL 已按 (月份, 分类) 聚合好的数，本类只算派生值。
     * 分类的判定（标题/JD → 三类）属归一环节，见 tasks P-21。</p>
     */
    public MetricValue calcIndustryMonthlyCount(MonthlyIndustryCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-06 的聚合值不能为空");
        }
        return ratio(counts.current(), counts.previousPeriod(), DeltaType.CHAIN);
    }

    /**
     * MET-06 的单个分类聚合值。
     *
     * <p>{@code category} 不参与算术，但必须存在：每个数都要能回溯到三分类之一，
     * 否则「底部给分类总量」就分不清是哪一类。AS-06 明确「不设其他类」，故不接受 null。</p>
     *
     * @param category           分类（软件研发 / 数据与 AI / 测试运维）
     * @param current            该类当月新增数
     * @param samePeriodLastYear 该类去年同期数（同比基数）
     */
    public record IndustryCategoryCounts(
            PositionCategory category, long current, long samePeriodLastYear) {

        public IndustryCategoryCounts {
            if (category == null) {
                throw new IllegalArgumentException("MET-06 的分类不能为空");
            }
            requireNonNegative(current, "分类当月新增职位数");
            requireNonNegative(samePeriodLastYear, "分类同期职位数");
        }
    }

    /**
     * MET-06 分类总量 + 同比（spec :356「底部给分类总量与同比增速」）。
     *
     * <p><b>三类各用各的基数</b>：调用方逐类调用，本方法只认传入的这一类的数。若实现把三类合并算
     * 一个 {@code delta}，三条用例（+20% / +50% / −25%）会同时红——那是最容易犯的错，
     * 因为三类的绝对值加起来正好是当月总量，看起来「一起算」也说得通。</p>
     */
    public MetricValue calcIndustryCategoryRatio(IndustryCategoryCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-06 的聚合值不能为空");
        }
        return ratio(counts.current(), counts.samePeriodLastYear(), DeltaType.YOY);
    }

    /**
     * MET-04 的赛道聚合值（五类分桶 + 未判定 + 企业总数）。
     *
     * <p><b>为什么多一个 {@code totalEnterprises}</b>：只给分桶，{@code sum(byTrack) + undetermined}
     * 天然等于总数，任何漏算都看不出来。把总数一并传入并在构造期比对，才能抓住「SQL 漏了某一类」
     * 或「未判定被重复计数」——这两类错都会让看板上的分布图与总数对不上，却没有任何报错。</p>
     *
     * <p><b>未判定不走 {@code byTrack}</b>：{@link Track} 的五个枚举值是「判过」的五类，
     * 未判定是 {@code track IS NULL}，用 {@link #undetermined} 单列。混进 Map 会让
     * 「分子四类之和」与「分母已判定数」都算错，而错法不显眼（db-design §8.3 第 17 行）。</p>
     *
     * @param byTrack          各赛道企业数；缺失的类按 0 补齐（看板图例需要五类齐全）
     * @param undetermined     赛道未判定的企业数（{@code track IS NULL}）
     * @param totalEnterprises 时间范围内的企业总数，必须等于五类之和 + 未判定数
     */
    public record TrackCounts(Map<Track, Long> byTrack, long undetermined, long totalEnterprises) {

        public TrackCounts {
            requireNonNegative(undetermined, "未判定企业数");
            requireNonNegative(totalEnterprises, "企业总数");

            EnumMap<Track, Long> normalized = new EnumMap<>(Track.class);
            for (Track track : Track.values()) {
                normalized.put(track, 0L);
            }
            if (byTrack != null) {
                for (Map.Entry<Track, Long> entry : byTrack.entrySet()) {
                    Track track = entry.getKey();
                    if (track == null) {
                        throw new IllegalArgumentException(
                                "赛道分桶的键不能为空：「未判定」请用 undetermined 单列，不要混进分桶");
                    }
                    if (entry.getValue() == null) {
                        throw new IllegalArgumentException("赛道企业数不能为空: " + track.code());
                    }
                    requireNonNegative(entry.getValue(), track.code() + "企业数");
                    normalized.put(track, entry.getValue());
                }
            }

            long sum = undetermined;
            for (Track track : Track.values()) {
                sum += normalized.get(track);
            }
            if (sum != totalEnterprises) {
                throw new IllegalArgumentException(
                        "赛道分桶之和与企业总数不一致: " + sum + " != " + totalEnterprises
                                + "（常见原因：漏算某一类，或未判定被同时计入分桶）");
            }
            byTrack = Collections.unmodifiableMap(normalized);
        }

        /** 已判定赛道的企业数（分母）：五类之和，<b>含「其他」</b>。 */
        public long judgedTotal() {
            return totalEnterprises - undetermined;
        }

        /** 计入目标企业占比分子的企业数：四类之和，<b>不含「其他」</b>。 */
        public long targetCount() {
            return byTrack.get(Track.SOFTWARE) + byTrack.get(Track.DATA)
                    + byTrack.get(Track.INTELLIGENT) + byTrack.get(Track.CLOUD);
        }
    }

    /**
     * MET-04 的赛道分布结果：五类各多少家 + 未判定多少家（plan 6.2 的 {@code trackBreakdown}）。
     *
     * <p>六个数各是一个可展示数值，{@link MetricValue} 只装得下一个，故用本记录承载分布；
     * 占比另由 {@link #calcTargetRate} 返回 {@link MetricValue}。</p>
     */
    public record TrackBreakdown(Map<Track, Long> byTrack, long undetermined) {

        public TrackBreakdown {
            byTrack = Collections.unmodifiableMap(new EnumMap<>(byTrack));
        }

        /**
         * @throws IllegalArgumentException 传入 null——未判定不是赛道，请用 {@link #undetermined()}
         */
        public long countOf(Track track) {
            if (track == null) {
                throw new IllegalArgumentException(
                        "赛道不能为空：「未判定」请用 undetermined() 读取，它不属于五类");
            }
            Long count = byTrack.get(track);
            return count == null ? 0L : count;
        }
    }

    /**
     * MET-04 赛道分布（plan 6.2 的 {@code trackBreakdown}，含「未判定」）。
     *
     * @return 五类齐全的分布（缺失类为 0）+ 未判定家数单列
     */
    public TrackBreakdown calcTrackDistribution(TrackCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-04 的赛道聚合值不能为空");
        }
        return new TrackBreakdown(counts.byTrack(), counts.undetermined());
    }

    /**
     * MET-04 目标企业占比（spec :355、AC-48）。
     *
     * <p>分子 = 软件／数据／智能／云计算四类之和，分母 = {@code track IS NOT NULL}
     * （五类之和，<b>含「其他」</b>）。db-design §8.3 第 17 行原文即：
     * 「分子 {@code track IN ('软件','数据','智能','云计算')}、分母 {@code track IS NOT NULL}，
     * 未判定家数单列」。</p>
     *
     * <p><b>分母含「其他」不是可选项</b>：把「其他」剔出分母会把占比变成「四类占四类」= 100%，
     * 而「其他」正是判过但不属四类的那些企业，剔掉等于把它们从统计里抹去。</p>
     *
     * <p><b>两种不可计算区分</b>：一个企业都没有 → 「无数据」；有企业但赛道全未判定 →
     * 「赛道无已判定企业」。全部判成「其他」→ {@code 0.0}，是真实的 0%，照常展示（BI-12）。</p>
     */
    public MetricValue calcTargetRate(TrackCounts counts) {
        if (counts == null) {
            throw new IllegalArgumentException("MET-04 的赛道聚合值不能为空");
        }
        if (counts.totalEnterprises() == 0) {
            return new MetricValue(null, null, null, REASON_NO_DATA, CALCULATOR_VERSION);
        }
        if (counts.judgedTotal() == 0) {
            return new MetricValue(null, null, null, REASON_NO_JUDGED_TRACK, CALCULATOR_VERSION);
        }
        double rate = round2(counts.targetCount() * 100.0 / counts.judgedTotal());
        return new MetricValue(rate, null, null, null, CALCULATOR_VERSION);
    }

    /** 比率类：分母为 0 不可计算（BI-12），其余按两位小数返回。 */
    private static MetricValue ratio(long current, long baseline, DeltaType deltaType) {
        if (baseline == 0) {
            return new MetricValue((double) current, null, deltaType, REASON_ZERO_BASE, CALCULATOR_VERSION);
        }
        double delta = (current - baseline) * 100.0 / baseline;
        return new MetricValue((double) current, round2(delta), deltaType, null, CALCULATOR_VERSION);
    }

    /** 两位小数：避免 3.7419354838709675 这类浮点尾噪被当成「更精确」。 */
    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static void requireNonNegative(long value, String what) {
        if (value < 0) {
            throw new IllegalArgumentException(what + "不能为负: " + value);
        }
    }
}
