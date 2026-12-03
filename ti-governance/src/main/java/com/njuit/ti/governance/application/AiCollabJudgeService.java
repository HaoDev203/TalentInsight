package com.njuit.ti.governance.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import com.njuit.ti.governance.domain.StandardPosition;
import com.njuit.ti.governance.domain.repository.AiJudgeSampleReader;
import com.njuit.ti.governance.domain.repository.StandardPositionRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

/**
 * AI 协同岗位判定（tasks 3.4.12；SCN-04、REQ-39、AC-47、D-35、T-03）。
 *
 * <p>判定粒度是**标准岗位**（不是帖子），输入是该岗位最近 N 条代表 JD；N 由构造注入。
 * 只 UPDATE 本服务自有表 {@code std_position}，判定依据与置信度随结果留痕，无跨服务写调用。
 *
 * <p>五条「不得落 0」的分支集中在一个 {@code nullResult} 出口：
 * ① 置信度 < 0.70；② 模型不可用；③ aiFlag 不是 0/1；④ aiFlag=1 但无原文依据；
 * ⑤ 多条 JD 结论有分歧、人工尚未复核。NULL 进人工队列，不计入 MET-03 分子（BI-12）。
 */
public final class AiCollabJudgeService {

    private static final Logger log = LoggerFactory.getLogger(AiCollabJudgeService.class);
    private static final String TEMPLATE_ID = "T-03@v1";
    private static final double MIN_CONFIDENCE = 0.70;
    private static final String PROMPT = loadPrompt();

    private final StandardPositionRepository repository;
    private final AiJudgeSampleReader samples;
    private final LlmClient llm;
    private final int sampleSize;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiCollabJudgeService(StandardPositionRepository repository, AiJudgeSampleReader samples,
                                LlmClient llm, int sampleSize) {
        if (sampleSize <= 0) {
            throw new IllegalArgumentException("代表 JD 条数 N 必须为正：" + sampleSize);
        }
        this.repository = Objects.requireNonNull(repository, "岗位仓储不能为空");
        this.samples = Objects.requireNonNull(samples, "代表 JD 取数端口不能为空");
        this.llm = Objects.requireNonNull(llm, "LLM 客户端不能为空");
        this.sampleSize = sampleSize;
        if (PROMPT.isBlank()) {
            throw new IllegalStateException("T-03 提示词资源为空");
        }
    }

    /** 按批判定；返回每个被处理岗位的结果（未判定的带原因与 needsReview 标志）。 */
    public List<JudgeOutcome> judge(int limit) {
        List<StandardPosition> pending = repository.findPendingAiJudge(limit);
        if (pending.isEmpty()) {
            return List.of();
        }

        List<StandardPosition> sendable = new ArrayList<>();
        Map<Long, List<String>> sampleByPosition = new LinkedHashMap<>();
        List<JudgeOutcome> outcomes = new ArrayList<>();
        for (StandardPosition position : pending) {
            List<String> jdSamples = samples.samples(position.id(), sampleSize);
            if (jdSamples.isEmpty()) {
                String reason = "无代表 JD，无法判定（转人工）";
                persist(position.id(), null, reason, null);
                outcomes.add(new JudgeOutcome(position.id(), null, reason, true));
            } else {
                sendable.add(position);
                sampleByPosition.put(position.id(), jdSamples);
            }
        }
        if (sendable.isEmpty()) {
            return List.copyOf(outcomes);
        }

        // 正文传空串 = T-03 尚未接入提示词资源（plan 5.3.1 的已知偏差），客户端显式降级。
        ExtractResult result = llm.call(new LlmRequest(TEMPLATE_ID, "",
                requestJson(sendable, sampleByPosition)));
        if (result.isUnavailable()) {
            String reason = "模型不可用：" + result.reason();
            for (StandardPosition position : sendable) {
                persist(position.id(), null, reason, null);
                outcomes.add(new JudgeOutcome(position.id(), null, reason, true));
            }
            return List.copyOf(outcomes);
        }

        Map<Long, JsonNode> byPositionId = new LinkedHashMap<>();
        try {
            JsonNode items = objectMapper.readTree(result.content()).path("items");
            if (!items.isArray()) {
                throw new IllegalArgumentException("响应缺少 items 数组");
            }
            for (JsonNode item : items) {
                byPositionId.putIfAbsent(item.path("id").asLong(-1), item);
            }
        } catch (Exception e) {
            log.warn("T-03 响应解析失败，整批留 NULL 转人工", e);
            String reason = "解析失败：" + e.getMessage();
            for (StandardPosition position : sendable) {
                persist(position.id(), null, reason, null);
                outcomes.add(new JudgeOutcome(position.id(), null, reason, true));
            }
            return List.copyOf(outcomes);
        }

        for (StandardPosition position : sendable) {
            outcomes.add(interpret(position.id(), byPositionId.get(position.id())));
        }
        return List.copyOf(outcomes);
    }

    private JudgeOutcome interpret(long positionId, JsonNode item) {
        if (item == null) {
            return nullResult(positionId, "模型未返回该岗位");
        }
        int flag = item.path("aiFlag").asInt(Integer.MIN_VALUE);
        double confidence = item.path("confidence").asDouble(-1);
        String evidence = item.path("evidence").asText("");
        String reason = item.path("reason").asText("");

        if (flag != 0 && flag != 1) {
            return nullResult(positionId, "aiFlag 非法：解析失败");
        }
        if (confidence < MIN_CONFIDENCE || confidence > 1) {
            return nullResult(positionId, "置信度 " + confidence + " 低于 0.70 或越界，转人工复核");
        }
        if (flag == 1 && (evidence == null || evidence.isBlank())) {
            return nullResult(positionId, "判定为需要 AI 但无原文依据，转人工复核");
        }
        // ai-prompts §3.2：多条 JD 结论冲突时模型在 reason 里写明分歧，人工未复核前不落值。
        if (reason.contains("分歧")) {
            return nullResult(positionId, "代表 JD 结论存在分歧，人工复核前不落值：" + reason);
        }

        Boolean value = flag == 1;
        String basis = (evidence.isBlank() ? "" : evidence + "；") + reason;
        persist(positionId, value, basis, BigDecimal.valueOf(confidence));
        return new JudgeOutcome(positionId, value, basis, false);
    }

    private JudgeOutcome nullResult(long positionId, String reason) {
        persist(positionId, null, reason, null);
        return new JudgeOutcome(positionId, null, reason, true);
    }

    private void persist(long positionId, Boolean value, String basis, BigDecimal confidence) {
        if (!repository.updateAiRelated(positionId, value, basis, confidence)) {
            // 已有值的岗位不会出现在待判定批；真出现就是并发确认，记日志而不覆盖（幂等）。
            log.info("岗位已有判定值，跳过回写：positionId={}", positionId);
        }
    }

    private String requestJson(List<StandardPosition> positions, Map<Long, List<String>> sampleByPosition) {
        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode items = root.putArray("items");
        for (StandardPosition position : positions) {
            ObjectNode item = items.addObject();
            item.put("id", position.id());
            item.put("category", position.category().code());
            ArrayNode jds = item.putArray("sampleJds");
            for (String text : sampleByPosition.get(position.id())) {
                jds.add(text);
            }
        }
        return root.toString();
    }

    private static String loadPrompt() {
        try {
            return new ClassPathResource("prompts/T-03.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少提示词资源 prompts/T-03.md", e);
        }
    }

    public record JudgeOutcome(long positionId, Boolean value, String reason, boolean needsReview) {
    }
}
