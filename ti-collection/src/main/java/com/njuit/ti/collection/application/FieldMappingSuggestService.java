package com.njuit.ti.collection.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.collection.domain.FieldMapping;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.collection.infra.excel.ImportTemplateColumns;
import com.njuit.ti.collection.infra.excel.ImportTemplateParser;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 字段映射建议（**T-05**，ai-prompts §5；tasks 6.5.4；SCN-01、REQ-01、AC-01）。
 *
 * <p><b>建议 ≠ 映射。</b>本类只读文件表头并给建议，**不推进任务状态、不落库**——
 * 映射是人工确认项（plan 6.2 的 `PUT /field-map`），模型或别名给出的结果都要用户点过才生效，
 * 否则错误映射会直接进入入库流程、污染 BI-01 的来源三要素（ai-prompts §5 末段）。
 *
 * <p><b>两级来源，先别名后模型：</b>标准表头 / 别名能命中的列（`职位名称`、`公司名称`…）直接判
 * 「完全匹配」并给 1.0，**不调模型**——这类命中有确定答案，送模型只会多一次调用和一份不确定性。
 * 别名没命中的表头才交给 T-05，由模型在 `targetFields` 内选（模型不得编造字段，§5.4 第 1 条）。
 *
 * <p><b>模型不可用时如实降级。</b>{@code LlmClient} 的三态里「不可用」是独立一态（BI-09），
 * 这里把它写进 `modelReason` 回给界面，同时保留别名建议——不返回空列表装作「没有可映射的表头」。
 * 采集域当前**没有注入 `ti.llm.*` 配置**（模型配置与密钥归 `ti-analysis`，见 tasks P-61），
 * 故真机上这条路会走降级分支，页面看到的是一句明确原因，而不是一个沉默的空面板。
 */
@Service
public final class FieldMappingSuggestService {

    private static final Logger log = LoggerFactory.getLogger(FieldMappingSuggestService.class);
    private static final String TEMPLATE_ID = "T-05@v1";
    private static final String PROMPT = loadPrompt();
    private static final String MATCH_EXACT = "完全匹配";
    private static final String MATCH_SEMANTIC = "语义匹配";
    private static final String MATCH_PENDING = "待确认";
    /** 服务端补齐列在模板里的标准表头（{@link ImportTemplateColumns#SERVER_FILLED_FIELDS}）。 */
    private static final Set<String> SERVER_FILLED_HEADERS = ImportTemplateColumns.SERVER_FILLED_FIELDS
            .stream().map(ImportTemplateColumns.STANDARD_HEADERS::get).collect(Collectors.toUnmodifiableSet());

    private final ImportTaskRepository tasks;
    private final FileStorage storage;
    private final FieldMappingService fieldMapping;
    private final LlmClient llm;
    private final ImportTemplateParser parser = new ImportTemplateParser();
    private final ObjectMapper objectMapper = new ObjectMapper();

    public FieldMappingSuggestService(ImportTaskRepository tasks, FileStorage storage,
                                      FieldMappingService fieldMapping, LlmClient llm) {
        this.tasks = requireArg(tasks, "导入任务仓储不能为空");
        this.storage = requireArg(storage, "文件存储端口不能为空");
        this.fieldMapping = requireArg(fieldMapping, "字段映射服务不能为空");
        this.llm = requireArg(llm, "LLM 客户端不能为空");
    }

    /**
     * 给一份已上传文件出映射建议。
     *
     * @throws BusinessException 40401 任务不存在；40001 文件读不出/无表头
     */
    public SuggestionBatch suggest(long taskId) {
        ImportTask task = tasks.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "导入任务不存在"));
        byte[] bytes = readBytes(task);
        List<String> headers = readHeaders(bytes);
        if (headers.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "模板第一行没有表头，无法给出映射建议");
        }

        // 「来源渠道」「采集时间」由服务端补齐、不采信文件里的值（BI-01），剔除后再匹配：
        // 留着它们会被算成「无法识别的表头」，每次出建议都白调一次模型
        List<String> mappable = headers.stream()
                .filter(header -> !SERVER_FILLED_HEADERS.contains(header))
                .toList();
        FieldMappingService.MappingResult auto = fieldMapping.autoMap(mappable);
        List<Suggestion> suggestions = new ArrayList<>();
        Set<String> usedTargets = new LinkedHashSet<>();
        Set<String> usedHeaders = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : auto.mapping().asView().entrySet()) {
            suggestions.add(new Suggestion(entry.getValue(), entry.getKey(), MATCH_EXACT, 1.0, ""));
            usedTargets.add(entry.getKey());
            usedHeaders.add(entry.getValue());
        }

        // 城市清单是「本批企业将记入某省」的证据，不是装饰：省份是整批常量
        // （见 FieldMappingRequest.enterpriseProvince），一份文件混两个省就会把后一个省的企业标错。
        // 列出本批城市，用户能自己发现「济南」出现在「江苏」这批里。
        List<String> cities = sampleCities(bytes);

        if (auto.unrecognized().isEmpty()) {
            return new SuggestionBatch(List.copyOf(suggestions), List.of(), null, cities);
        }

        ExtractResult result = llm.call(new LlmRequest(TEMPLATE_ID, PROMPT, requestJson(mappable)));
        if (result.isUnavailable()) {
            return new SuggestionBatch(List.copyOf(suggestions), auto.unrecognized(),
                    "模型不可用，仅给出表头别名匹配：".concat(result.reason()), cities);
        }
        List<Suggestion> model = parseModelResult(result.content(), mappable, usedTargets, usedHeaders);
        suggestions.addAll(model);
        List<String> stillUnknown = auto.unrecognized().stream()
                .filter(header -> model.stream().noneMatch(s -> s.sourceColumn().equals(header)
                        && !MATCH_PENDING.equals(s.matchType())))
                .toList();
        return new SuggestionBatch(List.copyOf(suggestions), stillUnknown, null, cities);
    }

    /** 读文件字节：表头建议与城市采样共用一次读取，避免把同一份文件读两遍。 */
    private byte[] readBytes(ImportTask task) {
        if (task.storagePath() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "该任务没有上传文件，无法给出映射建议");
        }
        try {
            return storage.read(task.storagePath());
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "读取已上传文件失败：" + e.getMessage());
        }
    }

    private List<String> readHeaders(byte[] bytes) {
        try {
            return parser.readHeaders(new ByteArrayInputStream(bytes));
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "模板无法解析（需 xlsx，且第一行为表头）：" + e.getMessage());
        }
    }

    /**
     * 采样本批出现过的城市（去重，最多 20 个），供界面显示「将记入某省」的证据。
     *
     * <p><b>采不到就不给</b>：解析失败说明连行边界都不可信，这时再输出一份可能误导人的城市清单
     * 更糟。城市只是附加提示，失败不影响映射建议本身。
     *
     * <p>取的是解析器已归一成系统字段名的 {@code workCity}——与入库时实际使用的列同源，
     * 而不是另外去猜「哪一列看起来像城市」。
     */
    private List<String> sampleCities(byte[] bytes) {
        Set<String> cities = new LinkedHashSet<>();
        try {
            parser.parse(new ByteArrayInputStream(bytes), row -> {
                if (cities.size() >= 20) {
                    return;
                }
                String city = row.values().get("workCity");
                if (city != null && !city.isBlank()) {
                    cities.add(city.trim());
                }
            });
        } catch (RuntimeException e) {
            log.debug("采样本批城市失败，放弃城市提示（不影响映射建议）", e);
            return List.of();
        }
        return List.copyOf(cities);
    }

    /** §5.1 的输入：`targetFields`（系统列 → 中文名）与 `headers`（全部表头）。 */
    private String requestJson(List<String> headers) {
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode targets = root.putObject("targetFields");
        ImportTemplateColumns.STANDARD_HEADERS.forEach(targets::put);
        ArrayNode headerArray = root.putArray("headers");
        headers.forEach(headerArray::add);
        return root.toString();
    }

    /**
     * 解析模型输出并执行 §5.4 的三条后端校验。
     *
     * <p>三条都不能省：① `targetFieldKey` 不在字典内整条丢弃（防编造）；
     * ② 同一字段被两个表头命中，只留更可信的一条；
     * ③ 已被别名占用的字段 / 表头不再接受模型建议——两个表头映射到同一列、或一个表头
     * 指向两列，提交时 {@link com.njuit.ti.collection.domain.FieldMapping} 都会直接
     * 40001（「一表头对两列」「一列对两表头」），用户却看不出是哪条建议造成的。
     *
     * <p><b>为什么先按表头收敛、再按字段收敛</b>：模型偶尔会把一个表头写两遍（不同目标字段），
     * 只按字段收敛会让两条同源建议同时留在列表里——那正是 ③ 要防的结构冲突。
     *
     * <p><b>「待确认」原样保留</b>：它是模型自己拿不准的标记，界面上不该被当成确定的映射
     * 预填进面板。占用名额时也排在「语义匹配」之后（{@link #better}），
     * 免得一条 0.8 的猜测挤掉一条 0.7 的实质判断。
     */
    private List<Suggestion> parseModelResult(String content, List<String> headers,
                                             Set<String> usedTargets, Set<String> usedHeaders) {
        JsonNode root;
        try {
            root = objectMapper.readTree(stripFence(content));
        } catch (IOException e) {
            log.warn("T-05 返回无法解析为 JSON，按「一条建议都不采纳」处理：{}", abbreviate(content));
            return List.of();
        }
        if (!root.isArray()) {
            log.warn("T-05 返回不是 JSON 数组，按「一条建议都不采纳」处理：{}", abbreviate(content));
            return List.of();
        }

        Map<String, Suggestion> byHeader = new LinkedHashMap<>();
        for (JsonNode node : root) {
            String header = text(node, "header");
            String target = text(node, "targetFieldKey");
            if (header == null || !headers.contains(header)) {
                continue;
            }
            if (target == null || !ImportTemplateColumns.STANDARD_HEADERS.containsKey(target)
                    || usedTargets.contains(target) || usedHeaders.contains(header)) {
                // 编造字段 / 与别名冲突：不采纳该条，表头仍留在「无法识别」里交人工
                continue;
            }
            Suggestion candidate = new Suggestion(header, target, matchTypeOf(node),
                    node.path("confidence").isNumber() ? node.path("confidence").asDouble() : null,
                    Optional.ofNullable(text(node, "reason")).orElse(""));
            Suggestion existing = byHeader.get(header);
            if (existing == null || better(candidate, existing)) {
                byHeader.put(header, candidate);
            }
        }

        Map<String, Suggestion> byTarget = new LinkedHashMap<>();
        for (Suggestion candidate : byHeader.values()) {
            Suggestion existing = byTarget.get(candidate.targetField());
            if (existing == null || better(candidate, existing)) {
                byTarget.put(candidate.targetField(), candidate);
            }
        }
        return List.copyOf(byTarget.values());
    }

    /** §5.3 的三值原样保留；模型给了别的写法（或没给）时按「待确认」处理——不替它升级成确定。 */
    private static String matchTypeOf(JsonNode node) {
        String raw = text(node, "matchType");
        if (MATCH_EXACT.equals(raw) || MATCH_SEMANTIC.equals(raw)) {
            return raw;
        }
        return MATCH_PENDING;
    }

    /** 先比匹配等级，再比 confidence：确定优先于猜测，猜测之间才看分数。 */
    private static boolean better(Suggestion candidate, Suggestion existing) {
        int byRank = Integer.compare(rankOf(candidate.matchType()), rankOf(existing.matchType()));
        if (byRank != 0) {
            return byRank > 0;
        }
        return confidenceOf(candidate) > confidenceOf(existing);
    }

    private static int rankOf(String matchType) {
        if (MATCH_EXACT.equals(matchType)) {
            return 2;
        }
        return MATCH_SEMANTIC.equals(matchType) ? 1 : 0;
    }

    private static double confidenceOf(Suggestion suggestion) {
        return suggestion.confidence() == null ? 0.0 : suggestion.confidence();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isTextual()) {
            return null;
        }
        String trimmed = value.asText().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 模型常把 JSON 包在 ```json 里；剥掉围栏再解析，避免把「格式漂亮」当成「结果无效」。 */
    private static String stripFence(String content) {
        String trimmed = content == null ? "" : content.trim();
        if (!trimmed.startsWith("```")) {
            return trimmed;
        }
        int firstLineBreak = trimmed.indexOf('\n');
        if (firstLineBreak < 0) {
            return trimmed;
        }
        String body = trimmed.substring(firstLineBreak + 1);
        int closing = body.lastIndexOf("```");
        return closing >= 0 ? body.substring(0, closing).trim() : body.trim();
    }

    private static String abbreviate(String content) {
        if (content == null) {
            return "null";
        }
        return content.length() <= 500 ? content : content.substring(0, 500) + "…";
    }

    private static String loadPrompt() {
        try {
            return new ClassPathResource("prompts/T-05.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少提示词资源 prompts/T-05.md（ai-prompts §5.2）", e);
        }
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 一条映射建议。
     *
     * @param matchType  {@code 完全匹配 / 语义匹配 / 待确认}（ai-prompts §5.3 的三值）
     * @param confidence 仅模型给出的语义匹配有值；别名命中固定 1.0
     */
    public record Suggestion(String sourceColumn, String targetField, String matchType,
                             Double confidence, String reason) {
    }

    /**
     * 建议批。
     *
     * @param unrecognized 仍然无法映射的表头（界面照原样列出来，不替用户决定）
     * @param modelReason  模型不可用/不可解析时的原因；别名已给全时为空
     * @param cities       本批出现过的城市（去重，≤20）；用于提示「这些企业将全部记入某省」。
     *                     模板没有城市列或解析不出数据行时为空列表——那时给不出证据，就不给
     */
    public record SuggestionBatch(List<Suggestion> suggestions, List<String> unrecognized,
                                  String modelReason, List<String> cities) {
        public SuggestionBatch {
            suggestions = List.copyOf(suggestions);
            unrecognized = List.copyOf(unrecognized);
            cities = cities == null ? List.of() : List.copyOf(cities);
        }
    }
}
