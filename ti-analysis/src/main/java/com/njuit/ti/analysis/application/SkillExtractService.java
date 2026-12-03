package com.njuit.ti.analysis.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.analysis.domain.extract.ExtractSource;
import com.njuit.ti.analysis.domain.extract.PostExtractResult;
import com.njuit.ti.analysis.domain.extract.RawTag;
import com.njuit.ti.analysis.domain.port.PostTagWriter;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * T-01 原始技能标签抽取（tasks 3.4.2；SCN-04、REQ-14、AC-18/19、ai-prompts T-01）。
 *
 * <p><b>本服务只产出「原文词」，不做标准化</b>（T-02 的事），模型只可返回工具/技能/工程能力三类。
 * 三态不能合并：模型不可用或解析失败 → 未抽取（待补抽）；确实没有技术词 → 无可抽取内容（终态）。
 *
 * <p><b>幂等由写端口保证</b>：同帖多次抽取都走 {@code replaceTags}（先删后插），
 * 不在服务里做「第一次写、第二次跳过」——那会让重试永远拿不到新结果。
 *
 * <p>ai-prompts §1.4 的后校验全部在服务端做，不依赖模型自觉：result/tags 矛盾、id 不在本批、
 * 非法类型、空名/纯数字/超长名一律不落库；evidence 缺失保留标签但置 NULL（可用性设计，非验收项）。
 */
public final class SkillExtractService {

    private static final Logger log = LoggerFactory.getLogger(SkillExtractService.class);
    private static final int MAX_NAME_LENGTH = 120;

    private final LlmClient llm;
    private final PostTagWriter writer;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SkillExtractService(LlmClient llm, PostTagWriter writer) {
        this.llm = Objects.requireNonNull(llm, "LLM 客户端不能为空");
        this.writer = Objects.requireNonNull(writer, "帖子标签写端口不能为空");
        if (ExtractPrompt.TEXT.isBlank()) {
            throw new IllegalStateException("T-01 提示词资源为空");
        }
    }

    /** 按输入顺序返回每帖结果；一次调用对应一次模型请求。 */
    public List<PostExtractResult> extract(List<ExtractSource> sources) {
        if (sources == null) {
            throw new IllegalArgumentException("抽取入参不能为 null（无帖子请传空列表）");
        }
        if (sources.isEmpty()) {
            return List.of();
        }

        ExtractResult result = llm.call(new LlmRequest(ExtractPrompt.TEMPLATE_ID,
                ExtractPrompt.TEXT, requestJson(sources)));
        if (result.isUnavailable()) {
            return allNotExtracted(sources, "模型不可用：" + result.reason());
        }

        Map<Long, JsonNode> byPostId;
        try {
            JsonNode root = objectMapper.readTree(result.content());
            JsonNode items = root.path("items");
            if (!items.isArray()) {
                throw new IllegalArgumentException("响应缺少 items 数组");
            }
            byPostId = new LinkedHashMap<>();
            for (JsonNode item : items) {
                long id = item.path("id").asLong(-1);
                byPostId.putIfAbsent(id, item);
            }
        } catch (Exception e) {
            log.warn("T-01 响应解析失败，整批按未抽取处理", e);
            return allNotExtracted(sources, "解析失败：" + e.getMessage());
        }

        List<PostExtractResult> results = new ArrayList<>(sources.size());
        for (ExtractSource source : sources) {
            JsonNode item = byPostId.get(source.postId());
            if (item == null) {
                results.add(new PostExtractResult(source.postId(), SkillExtractState.NOT_EXTRACTED,
                        List.of(), "模型未返回该帖"));
                continue;
            }
            results.add(interpret(source.postId(), item));
        }
        return List.copyOf(results);
    }

    private PostExtractResult interpret(long postId, JsonNode item) {
        String resultCode = item.path("result").asText();
        JsonNode tags = item.path("tags");
        boolean hasTags = tags.isArray() && !tags.isEmpty();

        if ("empty".equals(resultCode) && !hasTags) {
            return new PostExtractResult(postId, SkillExtractState.NO_CONTENT, List.of(), null);
        }
        if (!"extracted".equals(resultCode) || !hasTags) {
            return new PostExtractResult(postId, SkillExtractState.NOT_EXTRACTED, List.of(),
                    "解析失败：result 与 tags 矛盾");
        }

        List<RawTag> accepted = new ArrayList<>();
        for (JsonNode tag : tags) {
            RawTag parsed = parseTag(tag);
            if (parsed != null) {
                accepted.add(parsed);
            }
        }
        if (accepted.isEmpty()) {
            return new PostExtractResult(postId, SkillExtractState.NOT_EXTRACTED, List.of(),
                    "解析失败：标签全部非法");
        }

        // 覆盖写：重复抽取同一帖不会让 post_skill_tag 行数增长。
        writer.replaceTags(postId, accepted);
        return new PostExtractResult(postId, SkillExtractState.EXTRACTED, accepted, null);
    }

    private RawTag parseTag(JsonNode tag) {
        String name = tag.path("name").asText("").trim();
        if (name.isEmpty() || name.matches("\\d+") || name.length() > MAX_NAME_LENGTH) {
            log.warn("T-01 丢弃非法标签名：{}", name);
            return null;
        }
        TagDimension dimension = switch (tag.path("type").asText("")) {
            case "工具" -> TagDimension.TOOL;
            case "技能" -> TagDimension.SKILL;
            case "工程能力" -> TagDimension.ENGINEERING;
            default -> null;
        };
        if (dimension == null) {
            log.warn("T-01 丢弃非法标签类型：{}", tag.path("type").asText(""));
            return null;
        }
        String evidence = tag.path("evidence").asText("");
        return new RawTag(name, dimension, evidence.isBlank() ? null : evidence);
    }

    private static List<PostExtractResult> allNotExtracted(List<ExtractSource> sources, String reason) {
        return sources.stream()
                .map(s -> new PostExtractResult(s.postId(), SkillExtractState.NOT_EXTRACTED, List.of(), reason))
                .toList();
    }

    private String requestJson(List<ExtractSource> sources) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("batchId", "EXT-" + UUID.randomUUID());
        ArrayNode items = root.putArray("items");
        for (ExtractSource source : sources) {
            ObjectNode item = items.addObject();
            item.put("id", source.postId());
            item.put("title", source.title());
            item.put("jdText", source.jdText());
        }
        return root.toString();
    }
}
