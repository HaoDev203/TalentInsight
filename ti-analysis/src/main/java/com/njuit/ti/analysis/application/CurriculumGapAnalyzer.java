package com.njuit.ti.analysis.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;
import com.njuit.ti.analysis.domain.gap.DemandSnapshot;
import com.njuit.ti.analysis.domain.gap.GapDirection;
import com.njuit.ti.analysis.domain.gap.SupplySnapshot;
import com.njuit.ti.analysis.domain.port.CourseCoverageReader;
import com.njuit.ti.analysis.domain.port.CurriculumGapCache;
import com.njuit.ti.analysis.domain.port.DemandTagSource;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 课程体系缺口分析（tasks 3.11.1/3.11.2；SCN-07、REQ-27、AC-33/34/35、ai-prompts T-06、plan 5.3）。
 *
 * <p><b>本类只做「配对与归纳」的编排</b>：需求侧与供给侧的数据都由端口先算好，模型只负责
 * 把标签聚成方向。所以这里没有一条统计 SQL，也没有任何热度/紧缺公式——口径一律来自
 * 2.4.x 的 {@code SkillHeatCalculator} / {@code MetricCalculator}（BI-11：口径只在 analysis
 * 实现一次，本类不复制）。
 *
 * <p><b>四条后端校验（ai-prompts §6.5，全部必做）：</b>
 * <ol>
 *   <li>{@code tagIds} 必须 ⊆ 输入的 热标签 ∪ 紧缺标签；<b>越界则整个方向丢弃</b>——
 *       模型会按常识补一个输入里没有的热门技能（如「大模型」），结论就回溯不到数据（AC-33）。</li>
 *   <li>{@code partiallyCoveredCourses} 必须 ⊆ 输入的课程名；<b>越界则逐个剔除</b>（方向保留）——
 *       模型爱补「机器学习」「操作系统」，而本校课程表里没有，前端点了会 404。</li>
 *   <li>{@code postCount} / {@code enterpriseCount} <b>不接受模型输出</b>，一律按 tagIds 聚合回填
 *       ——模型没有数据库，让它给数字就是让它猜（BI-11）。</li>
 *   <li>{@code gaps} 为空、或输入标签合计不足阈值 → {@code status=依据不足}；调用失败 →
 *       {@code status=分析不可用}。<b>两者都不返回空数组冒充「无缺口」</b>（BI-12 的反面）。</li>
 * </ol>
 *
 * <p><b>为什么「依据不足」与「无缺口」必须分开：</b>「模型没给出方向」和「本校确实不缺」
 * 在响应体上长得一样（都是空数组），业务含义却相反。合并等于让系统在没有依据的时候
 * 替学校宣告「不缺」——这正是 AC-34 存在的理由。
 *
 * <p><b>不写任何表</b>：结论是派生值（DC-08），无生命周期、无人工作出的状态。写缓存，
 * 键含筛选条件与两侧数据版本（spec :480：数据变更后旧结论不得复用）。
 */
public final class CurriculumGapAnalyzer {

    /**
     * 需求侧可归纳标签的最小条数（工程参数）。
     *
     * <p>上游只写「输入标签合计不足阈值」而未给数值（spec :479、ai-prompts §6.5 第 4 条），
     * 属 OI 类「不阻塞建模的细则」。取 3 作为最小可归纳集合：低于 3 个标签无法「聚成若干方向」，
     * 硬归纳出来的结论一定是在替模型凑数。可由构造器覆盖，不做成配置项以外的耦合。
     */
    public static final int DEFAULT_MIN_DEMAND_TAGS = 3;

    /** 结论缓存 TTL：与看板缓存同一量级（plan 4.4 的 10 分钟）。 */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(10);

    private final LlmClient llm;
    private final DemandTagSource demandSource;
    private final CourseCoverageReader coverageReader;
    private final CurriculumGapCache cache;
    private final int minDemandTags;
    private final Duration ttl;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public CurriculumGapAnalyzer(LlmClient llm, DemandTagSource demandSource,
                                 CourseCoverageReader coverageReader, CurriculumGapCache cache,
                                 int minDemandTags) {
        this(llm, demandSource, coverageReader, cache, minDemandTags, DEFAULT_TTL);
    }

    public CurriculumGapAnalyzer(LlmClient llm, DemandTagSource demandSource,
                                 CourseCoverageReader coverageReader, CurriculumGapCache cache,
                                 int minDemandTags, Duration ttl) {
        this.llm = Objects.requireNonNull(llm, "模型客户端不能为空");
        this.demandSource = Objects.requireNonNull(demandSource, "需求侧取数端口不能为空");
        this.coverageReader = Objects.requireNonNull(coverageReader, "课程覆盖取数端口不能为空");
        this.cache = Objects.requireNonNull(cache, "结论缓存端口不能为空");
        if (minDemandTags <= 0) {
            throw new IllegalArgumentException("最小可归纳标签数必须为正：" + minDemandTags);
        }
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("缓存 TTL 必须为正：" + ttl);
        }
        if (CurriculumGapPrompt.TEXT.isBlank()) {
            throw new IllegalStateException("T-06 提示词资源为空");
        }
        this.minDemandTags = minDemandTags;
        this.ttl = ttl;
    }

    /**
     * 执行一次缺口分析。
     *
     * @param filter 筛选条件（时间窗必填，AC-13）
     * @param topN   热度标签取前 N 条（plan 6.2 默认 50）
     * @return 三态结论；模型不可用时降级为 {@code 分析不可用}，不抛异常
     */
    public CurriculumGapResult analyze(MetricFilter filter, int topN) {
        if (filter == null) {
            throw new IllegalArgumentException("筛选条件不能为空（时间窗必填）");
        }
        if (topN <= 0) {
            throw new IllegalArgumentException("Top N 必须为正：" + topN);
        }

        DemandSnapshot demand = demandSource.loadDemand(filter, topN);
        SupplySnapshot supply = coverageReader.load(filter);
        CurriculumGapResult.Basis basis = new CurriculumGapResult.Basis(
                demand.hotTags().size(), demand.shortageTags().size(), supply.coveredTags().size());

        String key = cacheKey(filter, topN, demand.dataVersion(), supply.dataVersion());
        Optional<CurriculumGapResult> hit = cache.get(key);
        if (hit.isPresent()) {
            return hit.get();
        }

        // 依据不足有两种来源，必须先于模型调用判定：模型再聪明也无法凭空补出不存在的数据。
        if (supply.isEmpty()) {
            return cacheAndReturn(key, CurriculumGapResult.insufficient(
                    "依据不足：课程技能标签基线为空（课程或知识点尚未维护），无法判断缺口方向", basis));
        }
        int demandTags = demand.allTagIds().size();
        if (demandTags < minDemandTags) {
            return cacheAndReturn(key, CurriculumGapResult.insufficient(
                    "依据不足：筛选范围内可归纳标签不足——热度 " + demand.hotTags().size()
                            + " 个、紧缺 " + demand.shortageTags().size()
                            + " 个，合计去重 " + demandTags + " 个，低于阈值 " + minDemandTags + " 个",
                    basis));
        }

        ExtractResult response;
        try {
            response = llm.call(new LlmRequest(CurriculumGapPrompt.TEMPLATE_ID,
                    CurriculumGapPrompt.TEXT, requestJson(filter, demand, supply)));
        } catch (RuntimeException e) {
            // 契约要求实现内降级，但「实现违约」也要兜住：一次异常不能把整个请求打成 500。
            return CurriculumGapResult.unavailable("分析不可用：" + e.getMessage(), basis);
        }
        if (response.isUnavailable()) {
            return CurriculumGapResult.unavailable("分析不可用：" + response.reason(), basis);
        }

        List<GapDirection> gaps;
        try {
            gaps = parseGaps(response.content(), demand, supply, filter);
        } catch (Exception e) {
            // 非法 JSON / 结构不符：按不可用处理，不抛给上层（ai-prompts §0.4 的解析失败口径）。
            return CurriculumGapResult.unavailable("分析不可用：响应无法解析（" + e.getMessage() + "）", basis);
        }

        if (gaps.isEmpty()) {
            // 模型未给出方向 ≠ 本校不缺。按 ai-prompts §6.5 第 4 条归「依据不足」并说明。
            return cacheAndReturn(key, CurriculumGapResult.insufficient(
                    "依据不足：模型未归纳出可回溯到输入标签的缺口方向（不代表本校无缺口）", basis));
        }
        return cacheAndReturn(key, CurriculumGapResult.normal(gaps, basis));
    }

    private List<GapDirection> parseGaps(String content, DemandSnapshot demand,
                                         SupplySnapshot supply, MetricFilter filter) throws Exception {
        JsonNode root = objectMapper.readTree(content);
        JsonNode items = root.path("gaps");
        if (!items.isArray()) {
            throw new IllegalArgumentException("响应缺少 gaps 数组");
        }

        Set<Long> allowedTags = demand.allTagIds();
        Set<String> allowedCourses = supply.courseNames();
        List<GapDirection> accepted = new ArrayList<>(items.size());

        for (JsonNode item : items) {
            String title = item.path("title").asText("").trim();
            if (title.isEmpty()) {
                continue;
            }

            // 校验 1：tagIds 越界 → 整个方向丢弃（回溯不到数据，AC-33）。
            List<Long> tagIds = new ArrayList<>();
            boolean outOfVocabulary = false;
            for (JsonNode tag : item.path("tagIds")) {
                long id = tag.asLong(-1);
                if (!allowedTags.contains(id)) {
                    outOfVocabulary = true;
                    break;
                }
                tagIds.add(id);
            }
            if (outOfVocabulary || tagIds.isEmpty()) {
                continue;
            }

            // 校验 2：课程名越界 → 逐个剔除，方向保留。
            List<String> courses = new ArrayList<>();
            for (JsonNode course : item.path("partiallyCoveredCourses")) {
                String name = course.asText("").trim();
                if (allowedCourses.contains(name)) {
                    courses.add(name);
                }
            }

            // 校验 3：岗位数/企业数由后端回填，不读模型字段。
            DemandTagSource.TagSupport support = demandSource.supportOf(tagIds, filter);
            accepted.add(new GapDirection(title, tagIds,
                    support.postCount(), support.enterpriseCount(), courses, null));
        }
        return accepted;
    }

    private CurriculumGapResult cacheAndReturn(String key, CurriculumGapResult result) {
        cache.put(key, result, ttl);
        return result;
    }

    /**
     * 缓存键：筛选条件 + Top N + 两侧数据版本。
     *
     * <p>用稳定文本而不是 {@code Objects.hash}：哈希会碰撞且不可读，线上排查「结论串味」时
     * 看键就知道筛了什么、用的是哪一版数据。数据版本一变键就变，旧结论自然不复用（spec :480）。
     */
    static String cacheKey(MetricFilter filter, int topN, String demandVersion, String supplyVersion) {
        return "gap:"
                + filter.from().text() + "~" + filter.to().text()
                + '|' + text(filter.province()) + '|' + text(filter.city())
                + '|' + text(filter.enterpriseId()) + '|' + text(filter.stdPositionId())
                + '|' + text(filter.skillTagId())
                + "|top=" + topN
                + "|dv=" + demandVersion + '/' + supplyVersion;
    }

    private String requestJson(MetricFilter filter, DemandSnapshot demand, SupplySnapshot supply) {
        ObjectNode root = objectMapper.createObjectNode();

        ObjectNode filters = root.putObject("filters");
        filters.put("region", filter.province() == null ? "" : filter.province());
        filters.put("from", filter.from().text());
        filters.put("to", filter.to().text());

        ObjectNode demandNode = root.putObject("demand");
        ArrayNode hot = demandNode.putArray("hotTags");
        for (DemandSnapshot.HotTag tag : demand.hotTags()) {
            ObjectNode n = hot.addObject();
            n.put("tagId", tag.tagId());
            n.put("name", tag.name());
            n.put("heat", tag.heat());
        }
        ArrayNode shortage = demandNode.putArray("shortageTags");
        for (DemandSnapshot.ShortageTag tag : demand.shortageTags()) {
            ObjectNode n = shortage.addObject();
            n.put("tagId", tag.tagId());
            n.put("name", tag.name());
        }

        ObjectNode supplyNode = root.putObject("supply");
        ArrayNode courses = supplyNode.putArray("courses");
        for (SupplySnapshot.Course course : supply.courses()) {
            ObjectNode n = courses.addObject();
            n.put("courseId", course.courseId());
            n.put("code", course.code() == null ? "" : course.code());
            n.put("name", course.name());
            ArrayNode ids = n.putArray("tagIds");
            course.tagIds().forEach(ids::add);
        }
        ArrayNode covered = supplyNode.putArray("coveredTags");
        for (SupplySnapshot.CoveredTag tag : supply.coveredTags()) {
            ObjectNode n = covered.addObject();
            n.put("tagId", tag.tagId());
            n.put("name", tag.name());
            ArrayNode names = n.putArray("courseNames");
            tag.courseNames().forEach(names::add);
        }
        return root.toString();
    }

    private static String text(Object value) {
        return value == null ? "*" : value.toString();
    }
}
