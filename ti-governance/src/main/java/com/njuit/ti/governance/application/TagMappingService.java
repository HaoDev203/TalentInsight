package com.njuit.ti.governance.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.MappingBaseline;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.SkillTagRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

/**
 * 外部技能词 → 课程技能标签的映射建议与人工确认（tasks 3.4.5/3.4.6；T-02、DC-06、BI-10）。
 *
 * <p><b>建议 ≠ 映射</b>：本服务只写 {@code map_suggested_id/score}；{@code mapped_to_id}
 * 只在人工确认时写，未确认期间该词仍计入紧缺（AC-55）。候选目标只能是课程标签，
 * 编造的 targetTagId 整条丢弃（ai-prompts §2.4）。
 *
 * <p>三级构造按 ai-prompts §2.1 落两级：归一后名精确相等（含导入的基线词表）直接给建议、
 * **不调模型**；其余走 T-02 在候选内选择。向量补全是 Phase 5 检索能力，本期不引入
 * （NFR-08 上限 2000，候选按课程标签全集取）。词表由构造注入，代码内无字面词表。
 */
public final class TagMappingService {

    private static final Logger log = LoggerFactory.getLogger(TagMappingService.class);
    private static final String TEMPLATE_ID = "T-02@v1";
    private static final int MAX_COURSE_TAGS = 2000;
    private static final double LOW_CONFIDENCE = 0.60;
    private static final String PROMPT = loadPrompt();

    private final SkillTagRepository repository;
    private final LlmClient llm;
    private final List<MappingBaseline> baseline;
    private final Clock clock;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public TagMappingService(SkillTagRepository repository, LlmClient llm,
                             List<MappingBaseline> baseline, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "标签仓储不能为空");
        this.llm = Objects.requireNonNull(llm, "LLM 客户端不能为空");
        this.baseline = baseline == null ? List.of() : List.copyOf(baseline);
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
        if (PROMPT.isBlank()) {
            throw new IllegalStateException("T-02 提示词资源为空");
        }
    }

    /** 整批导入课程标签词表；来源由调用方提供，本类不内置任何词。 */
    public void importBaseline(List<SkillTag> tags) {
        repository.saveAll(tags);
    }

    /** 生成建议；模型不可用时保留已命中的精确建议，并把原因放进结果（不静默返回空）。 */
    public SuggestionBatch suggest(int limit) {
        List<SkillTag> externals = repository.findUnmappedExternal(0, limit).items();
        if (externals.isEmpty()) {
            return new SuggestionBatch(List.of(), null);
        }
        List<SkillTag> courses = repository.findCourseTags(MAX_COURSE_TAGS);
        Set<Long> courseIds = new HashSet<>();
        for (SkillTag course : courses) {
            courseIds.add(course.id());
        }

        List<MappingSuggestion> suggestions = new ArrayList<>();
        List<SkillTag> pending = new ArrayList<>();
        for (SkillTag external : externals) {
            Long exact = exactMatch(external, courses);
            if (exact != null) {
                repository.saveSuggestion(external.id(), exact, 1.0);
                suggestions.add(new MappingSuggestion(external.id(), exact, 1.0, "suggest",
                        "名称精确匹配（导入词表/课程标签），不调模型", false));
            } else {
                pending.add(external);
            }
        }
        if (pending.isEmpty()) {
            return new SuggestionBatch(List.copyOf(suggestions), null);
        }

        // 正文传空串 = 本模板尚未把 prompts/T-02.md 接入请求（plan 5.3.1 的已知偏差）。
        // 客户端会因此显式降级，而不是只发一个 templateId 让模型瞎猜——猜出来的建议
        // 与「抽取值」看起来一样，事后无法区分，比没有建议更危险。
        ExtractResult result = llm.call(new LlmRequest(TEMPLATE_ID, "",
                requestJson(courses, pending)));
        if (result.isUnavailable()) {
            return new SuggestionBatch(List.copyOf(suggestions), "模型不可用：" + result.reason());
        }
        suggestions.addAll(parseModelResult(result.content(), pending, courseIds));
        return new SuggestionBatch(List.copyOf(suggestions), null);
    }

    /** 人工确认：方向、留痕与条件更新都由领域与仓储守，服务只翻译错误码。 */
    public void confirm(long externalTagId, long courseTagId, long confirmedBy) {
        SkillTag external = repository.findById(externalTagId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "外部标签不存在：%s", externalTagId));
        SkillTag target = repository.findById(courseTagId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "课程标签不存在：%s", courseTagId));
        // 方向校验只在这里做一次：仓储的 confirmMapping 内部会调领域 mapTo 完成同一校验与写入，
        // 服务若先调一次 mapTo，首次确认也会因为「已映射」被条件更新判成重复（40901）。
        if (external.tagType() != com.njuit.ti.common.enums.TagType.EXTERNAL
                || target.tagType() != com.njuit.ti.common.enums.TagType.COURSE) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "映射方向只能是外部技能标签 → 课程技能标签（DC-06）");
        }
        LocalDateTime at = LocalDateTime.ofInstant(clock.instant(), clock.getZone());
        if (!repository.confirmMapping(externalTagId, courseTagId, confirmedBy, at)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "该外部标签已确认映射，不能覆盖：%s", externalTagId);
        }
    }

    private Long exactMatch(SkillTag external, List<SkillTag> courses) {
        // 不与课程标签直接比名：uk_tag_name_norm 是跨类型的，同名外部词与课程词不可能共存；
        // 真正的高置信通道是「导入的基线词表」把外部词指向一个名字不同的课程锚点。
        String key = external.normalizedName();
        for (MappingBaseline item : baseline) {
            if (item.normalizedName().equals(key) && courses.stream()
                    .anyMatch(c -> c.id() == item.courseTagId())) {
                return item.courseTagId();
            }
        }
        return null;
    }

    private List<MappingSuggestion> parseModelResult(String content, List<SkillTag> pending, Set<Long> courseIds) {
        Map<Long, JsonNode> byTagId = new LinkedHashMap<>();
        try {
            JsonNode root = objectMapper.readTree(content);
            JsonNode items = root.path("items");
            if (!items.isArray()) {
                throw new IllegalArgumentException("响应缺少 items 数组");
            }
            for (JsonNode item : items) {
                byTagId.putIfAbsent(item.path("tagId").asLong(-1), item);
            }
        } catch (Exception e) {
            log.warn("T-02 响应解析失败，整批不给建议", e);
            return pending.stream()
                    .map(t -> new MappingSuggestion(t.id(), null, null, "parse_error",
                            "解析失败：" + e.getMessage(), false))
                    .toList();
        }

        List<MappingSuggestion> result = new ArrayList<>();
        for (SkillTag external : pending) {
            JsonNode item = byTagId.get(external.id());
            if (item == null) {
                result.add(new MappingSuggestion(external.id(), null, null, "no_match",
                        "模型未返回该词", false));
                continue;
            }
            String decision = item.path("decision").asText("no_match");
            boolean split = item.path("splitHint").asBoolean(false);
            JsonNode candidates = item.path("candidates");
            if ("not_a_skill".equals(decision) || "no_match".equals(decision) || split
                    || !candidates.isArray() || candidates.isEmpty()) {
                result.add(new MappingSuggestion(external.id(), null, null, decision,
                        split ? "一个词含多个概念，应转人工拆分" : "无可映射目标", false));
                continue;
            }
            JsonNode first = candidates.get(0);
            long targetId = first.path("targetTagId").asLong(-1);
            double confidence = first.path("confidence").asDouble(-1);
            if (!courseIds.contains(targetId) || confidence < 0 || confidence > 1) {
                log.warn("T-02 丢弃非法候选：tagId={} target={} confidence={}",
                        external.id(), targetId, confidence);
                result.add(new MappingSuggestion(external.id(), null, null, decision,
                        "候选目标不在课程标签集合内", false));
                continue;
            }
            boolean low = confidence < LOW_CONFIDENCE;
            repository.saveSuggestion(external.id(), targetId, confidence);
            result.add(new MappingSuggestion(external.id(), targetId, confidence, decision,
                    first.path("reason").asText(""), low));
        }
        return result;
    }

    private String requestJson(List<SkillTag> courses, List<SkillTag> externals) {
        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode courseTags = root.putArray("courseTags");
        for (SkillTag course : courses) {
            ObjectNode node = courseTags.addObject();
            node.put("tagId", course.id());
            node.put("name", course.name());
            node.put("category", course.tagDimension().code());
        }
        ArrayNode externalTags = root.putArray("externalTags");
        for (SkillTag external : externals) {
            ObjectNode node = externalTags.addObject();
            node.put("tagId", external.id());
            node.put("name", external.name());
            node.put("postCount", 0);
            node.put("category", external.tagDimension().code());
        }
        return root.toString();
    }

    private static String loadPrompt() {
        try {
            return new ClassPathResource("prompts/T-02.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少提示词资源 prompts/T-02.md", e);
        }
    }

    public record MappingSuggestion(long tagId, Long targetTagId, Double confidence,
                                    String decision, String reason, boolean lowConfidence) {
    }

    /** 建议批：{@code reason} 仅在模型不可用/解析失败时有值，供界面显式呈现。 */
    public record SuggestionBatch(List<MappingSuggestion> suggestions, String reason) {
        public SuggestionBatch {
            suggestions = List.copyOf(suggestions);
        }
    }
}
