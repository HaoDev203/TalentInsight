package com.njuit.ti.governance.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.common.enums.Track;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import com.njuit.ti.governance.domain.Enterprise;
import com.njuit.ti.governance.domain.repository.EnterpriseJdReader;
import com.njuit.ti.governance.domain.repository.EnterpriseRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * 企业赛道判定（tasks 3.4.16；SCN-03、REQ-41、AC-48、T-04、BI-12）。
 *
 * <p>只给企业贴一个赛道标签，**不算比率、不建 `target_enterprise`、不写 `is_target`**：
 * 目标企业占比是 `track IN (前四类) ÷ track IS NOT NULL` 的派生值，查询时算（DC-08）。
 *
 * <p>三条边界：只取 `track IS NULL` 的企业（已有值不重判）；无 JD 不调模型；
 * 判不出、越界值、调用失败一律留 NULL，**不得用「其他」代位**——「其他」是判过但不属四类，
 * 「未判定」是没判出来，两者在 MET-04 分母里的含义相反。
 *
 * <p>T-04 是单对象响应、没有 id 字段，所以**一家一调**，不把多家塞进一个批次：
 * 多家合批时结果无法可靠对号企业，贴错公司的赛道比少判一家更难发现。
 */
@Service
public final class EnterpriseTrackJudgeService {

    private static final Logger log = LoggerFactory.getLogger(EnterpriseTrackJudgeService.class);
    private static final String TEMPLATE_ID = "T-04@v1";
    private static final int JD_LIMIT = 5;
    private static final String PROMPT = loadPrompt();

    private final EnterpriseRepository repository;
    private final EnterpriseJdReader jdReader;
    private final LlmClient llm;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public EnterpriseTrackJudgeService(EnterpriseRepository repository,
                                       EnterpriseJdReader jdReader, LlmClient llm) {
        this.repository = Objects.requireNonNull(repository, "企业仓储不能为空");
        this.jdReader = Objects.requireNonNull(jdReader, "企业 JD 取数端口不能为空");
        this.llm = Objects.requireNonNull(llm, "LLM 客户端不能为空");
        if (PROMPT.isBlank()) {
            throw new IllegalStateException("T-04 提示词资源为空");
        }
    }

    /** 按批取待判定企业，逐家判定；结果中 {@code track=null} 表示未判定。 */
    public List<TrackOutcome> judge(int limit) {
        List<Enterprise> pending = repository.findPendingTrack(limit);
        if (pending.isEmpty()) {
            return List.of();
        }
        List<TrackOutcome> outcomes = new ArrayList<>(pending.size());
        for (Enterprise enterprise : pending) {
            outcomes.add(judgeOne(enterprise));
        }
        return List.copyOf(outcomes);
    }

    private TrackOutcome judgeOne(Enterprise enterprise) {
        List<EnterpriseJdReader.JdFeature> jds = jdReader.recentJds(enterprise.id(), JD_LIMIT);
        if (jds.isEmpty()) {
            return undetermined(enterprise.id(), "无 JD 可取，赛道留空");
        }
        // 正文传空串 = T-04 尚未接入提示词资源（plan 5.3.1 的已知偏差），客户端显式降级。
        ExtractResult result = llm.call(new LlmRequest(TEMPLATE_ID, "",
                requestJson(enterprise, jds)));
        if (result.isUnavailable()) {
            return undetermined(enterprise.id(), "模型不可用：" + result.reason());
        }
        try {
            JsonNode root = objectMapper.readTree(result.content());
            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("响应不是 JSON 对象");
            }
            return interpret(enterprise.id(), root);
        } catch (Exception e) {
            log.warn("T-04 响应解析失败：enterpriseId={}", enterprise.id(), e);
            return undetermined(enterprise.id(), "解析失败：" + e.getMessage());
        }
    }

    private TrackOutcome interpret(long enterpriseId, JsonNode node) {
        String raw = node.path("track").asText("");
        String reason = node.path("reason").asText("");
        Track track;
        try {
            track = "未判定".equals(raw) ? null : Track.of(raw);
        } catch (IllegalArgumentException e) {
            return undetermined(enterpriseId, "赛道取值越界：" + raw);
        }
        if (track == null) {
            return undetermined(enterpriseId, reason.isBlank() ? "判不出：未给出依据" : reason);
        }
        // 「其他」是模型明确判出的合法值；只有判不出时才留 NULL，二者不得互换。
        if (!repository.updateTrack(enterpriseId, track, reason)) {
            log.info("企业已有赛道，跳过回写：enterpriseId={}", enterpriseId);
        }
        return new TrackOutcome(enterpriseId, track, reason, false);
    }

    private TrackOutcome undetermined(long enterpriseId, String reason) {
        // 不调 updateTrack(id, null)：端口明确拒绝，且 NULL 本就是初始值（NULL = 未判定）。
        return new TrackOutcome(enterpriseId, null, reason, true);
    }

    private String requestJson(Enterprise enterprise, List<EnterpriseJdReader.JdFeature> jds) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("enterpriseName", enterprise.name());
        ArrayNode array = root.putArray("jds");
        for (EnterpriseJdReader.JdFeature jd : jds) {
            ObjectNode node = array.addObject();
            node.put("title", jd.title());
            ArrayNode skills = node.putArray("skills");
            jd.skills().forEach(skills::add);
        }
        return root.toString();
    }

    private static String loadPrompt() {
        try {
            return new ClassPathResource("prompts/T-04.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少提示词资源 prompts/T-04.md", e);
        }
    }

    public record TrackOutcome(long enterpriseId, Track track, String reason, boolean needsReview) {
    }
}
