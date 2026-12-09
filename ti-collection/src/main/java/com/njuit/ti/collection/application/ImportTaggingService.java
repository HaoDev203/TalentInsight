package com.njuit.ti.collection.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.collection.infra.mapper.SkillTagQueryMapper;
import com.njuit.ti.collection.infra.po.SkillTagRefPO;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 导入期技能标签判定（T-07；tasks 5.3.8/5.3.9；REQ-50、AC-72/73、BI-13）。
 *
 * <p><b>闭集判定，不是抽取。</b>候选集只有「启用中的外部技能标签」，模型只能从里面选；
 * 候选集之外的词一律丢弃。这带来一个 T-01 没有的状态——**「未命中」**：判定为与岗位无关，
 * 既不是失败也不是空值。三类结果必须分开表达：
 * <ul>
 *   <li>{@code RowTags.hits} 非空、{@code error} 空 → 命中；</li>
 *   <li>{@code RowTags.hits} 空、{@code error} 空 → **未命中**（结论，不是故障）；</li>
 *   <li>{@code RowTags.error} 非空 → **未打标**（模型不可用/解析失败/候选集为空）。</li>
 * </ul>
 * 把后两者合并，界面上就会用同一个「—」表示「AI 认为无关」和「AI 根本没跑」，正是 BI-09 要防的。
 *
 * <p><b>为什么只把 name 投给模型、不投 id。</b>模型拿不到 id 就编不出 id；返回按 name 反查，
 * 查不到即丢弃。这比「校验返回的 id 是否在候选内」更前置一层（ai-prompts §6A.1）。
 *
 * <p><b>失败按批记、不抛异常。</b>导入是主业务，1000 行不该因为模型超时整体回滚；
 * 但每一行都要带上原因，不能安静地变成「无标签」（AC-73）。
 */
@Service
public final class ImportTaggingService {

    private static final Logger log = LoggerFactory.getLogger(ImportTaggingService.class);

    /** ai-prompts §0.4 的切批口径：一次调用 ≤50 条。 */
    static final int BATCH_SIZE = 50;
    /** ai-prompts §6A.1：单帖最多 8 条，超出截断（提示词限定不等于模型遵守）。 */
    static final int MAX_TAGS_PER_ROW = 8;
    private static final int MAX_NAME_LENGTH = 120;
    private static final String TEMPLATE_ID = "T-07@v1";
    private static final String PROMPT = loadPrompt();

    private final LlmClient llm;
    private final SkillTagQueryMapper skillTags;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ImportTaggingService(LlmClient llm, SkillTagQueryMapper skillTags) {
        this.llm = Objects.requireNonNull(llm, "LLM 客户端不能为空");
        this.skillTags = Objects.requireNonNull(skillTags, "候选标签查询不能为空");
        if (PROMPT.isBlank()) {
            throw new IllegalStateException("T-07 提示词资源为空");
        }
    }

    /**
     * 给一批行判标。返回按入参顺序的行结果，**每一行都有条目**——调用方不需要再判空。
     *
     * <p>空列表返回空 Map（不是 null、不是全量报错）：空文件在更早一步就整批拒绝了。
     */
    public Map<Integer, RowTags> tag(List<Item> items) {
        if (items == null) {
            throw new IllegalArgumentException("打标入参不能为 null（无行请传空列表）");
        }
        Map<Integer, RowTags> result = new LinkedHashMap<>();
        if (items.isEmpty()) {
            return result;
        }

        List<SkillTagRefPO> candidates = skillTags.findEnabledExternalTags();
        if (candidates.isEmpty()) {
            // 没有候选集就**不调模型**：调了它也只能自由发挥，而那正是 BI-13 禁止的
            for (Item item : items) {
                result.put(item.rowNo(), RowTags.failed("候选集为空：标签库里没有启用的外部技能标签"));
            }
            log.warn("T-07 未执行：候选集为空（skill_tag 中无启用中的外部技能标签），{} 行记为未打标",
                    items.size());
            return result;
        }

        Map<String, SkillTagRefPO> byNorm = new HashMap<>();
        for (SkillTagRefPO candidate : candidates) {
            byNorm.putIfAbsent(norm(candidate.name), candidate);
        }

        for (int from = 0; from < items.size(); from += BATCH_SIZE) {
            List<Item> batch = items.subList(from, Math.min(from + BATCH_SIZE, items.size()));
            tagBatch(batch, candidates, byNorm, result);
        }
        return result;
    }

    private void tagBatch(List<Item> batch, List<SkillTagRefPO> candidates,
                          Map<String, SkillTagRefPO> byNorm, Map<Integer, RowTags> sink) {
        ExtractResult response = llm.call(new LlmRequest(TEMPLATE_ID, PROMPT,
                requestJson(batch, candidates)));
        if (response.isUnavailable()) {
            failBatch(batch, "模型不可用：" + response.reason(), sink);
            return;
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(response.content());
        } catch (Exception e) {
            log.warn("T-07 响应解析失败，本批 {} 行记为未打标", batch.size(), e);
            failBatch(batch, "解析失败：" + e.getMessage(), sink);
            return;
        }

        JsonNode items = root.path("items");
        if (!items.isArray()) {
            failBatch(batch, "解析失败：响应缺少 items 数组", sink);
            return;
        }

        Map<Integer, JsonNode> byRow = new LinkedHashMap<>();
        for (JsonNode item : items) {
            int id = item.path("id").asInt(-1);
            byRow.putIfAbsent(id, item);
        }

        int dropped = 0;
        for (Item item : batch) {
            JsonNode node = byRow.get(item.rowNo());
            if (node == null) {
                // 模型漏掉了这一行：既不能当「未命中」（那是结论），也不能当成功
                sink.put(item.rowNo(), RowTags.failed("模型未返回该行"));
                continue;
            }
            List<TagHit> hits = new ArrayList<>();
            Set<Long> seen = new LinkedHashSet<>();
            JsonNode tags = node.path("tags");
            if (tags.isArray()) {
                for (JsonNode tag : tags) {
                    String name = tag.path("name").asText("").trim();
                    SkillTagRefPO candidate = byNorm.get(norm(name));
                    if (candidate == null) {
                        // 越界：模型编的词、或候选集之外的同义词。丢弃并计数，绝不落库（BI-13）
                        dropped++;
                        log.debug("T-07 丢弃候选集之外的标签：{}", name);
                        continue;
                    }
                    if (!seen.add(candidate.id)) {
                        continue;
                    }
                    hits.add(new TagHit(candidate.id, candidate.name, candidate.category,
                            trimToNull(tag.path("evidence").asText(""))));
                    if (hits.size() >= MAX_TAGS_PER_ROW) {
                        log.warn("T-07 行 {} 返回标签超过 {} 条，已截断", item.rowNo(), MAX_TAGS_PER_ROW);
                        break;
                    }
                }
            }
            sink.put(item.rowNo(), RowTags.of(hits));
        }
        if (dropped > 0) {
            log.warn("T-07 本批丢弃 {} 条候选集之外的标签（BI-13：不得由模型造词）", dropped);
        }
    }

    private static void failBatch(List<Item> batch, String reason, Map<Integer, RowTags> sink) {
        for (Item item : batch) {
            sink.put(item.rowNo(), RowTags.failed(reason));
        }
    }

    private String requestJson(List<Item> batch, List<SkillTagRefPO> candidates) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("batchId", "TAG-" + java.util.UUID.randomUUID());
        ArrayNode candidateArray = root.putArray("candidates");
        for (SkillTagRefPO candidate : candidates) {
            ObjectNode node = candidateArray.addObject();
            // 只给 name + category：id 由服务端反查（ai-prompts §6A.1）
            node.put("name", candidate.name);
            node.put("category", candidate.category);
        }
        ArrayNode items = root.putArray("items");
        for (Item item : batch) {
            ObjectNode node = items.addObject();
            node.put("id", item.rowNo());
            node.put("title", truncate(item.title(), 120));
            node.put("jdText", truncate(item.jdText(), 4000));
        }
        return root.toString();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** BI-05 的归一：去首尾空白 + 小写。全角差异留给库里的 name_norm，不在这里造第二套规则。 */
    private static String norm(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500);
    }

    private static String loadPrompt() {
        try {
            return new ClassPathResource("prompts/T-07.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            // 提示词没打进包是构建错误，不是运行时业务状态——不降级成「空建议」
            throw new IllegalStateException("缺少提示词资源 prompts/T-07.md", e);
        }
    }

    /** 一行待判标的输入（行号即模型侧的 id，避免再造一套映射）。 */
    public record Item(int rowNo, String title, String jdText) {
    }

    /** 命中的一条标签：id 由服务端反查，name/category 供展示与落库说明。 */
    public record TagHit(long tagId, String name, String category, String evidence) {
    }

    /**
     * 一行的判定结果。
     *
     * @param error 非空表示**未打标**（模型不可用/解析失败/候选集为空/模型漏行），
     *              与「未命中」（{@code hits} 空且 {@code error} 空）是两种状态
     */
    public record RowTags(List<TagHit> hits, String error) {

        public RowTags {
            hits = List.copyOf(hits);
        }

        static RowTags of(List<TagHit> hits) {
            return new RowTags(hits, null);
        }

        static RowTags failed(String reason) {
            return new RowTags(List.of(), reason == null || reason.isBlank() ? "未打标" : reason);
        }

        public boolean failed() {
            return error != null;
        }

        public boolean hit() {
            return error == null && !hits.isEmpty();
        }

        /** 落库用的标签名摘要；未命中与未打标都返回 null（两者靠 error 区分，不靠这里）。 */
        public String tagNames() {
            if (hits.isEmpty()) {
                return null;
            }
            return String.join(",", hits.stream().map(TagHit::name).toList());
        }
    }
}
