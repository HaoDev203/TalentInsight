package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.ExtractRetryTriggerService;
import com.njuit.ti.analysis.application.SkillAnalysisService;
import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.port.SkillTagReader;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.interfaces.dto.CooccurrenceVO;
import com.njuit.ti.analysis.interfaces.dto.ExtractRetryRequest;
import com.njuit.ti.analysis.interfaces.dto.ExtractRetryVO;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 技能分析接口（tasks 4.4.6；SCN-04、REQ-17/21、AC-22/AC-26/AC-58、D-31、plan 6.2）。
 *
 * <p><b>共现只有「单个技能 → Top N」，没有矩阵。</b>D-31 已把 N×N 矩阵移出本期：
 * 它的出参是二维表，前端要渲染热力图，而数据量与展示价值不成比例。故本接口的出参
 * 是平铺的 `items`，**不提供任何按行列堆叠的结构**，也不接受「多个 tagId」——
 * 类型上就不允许，比在文档里写一句「本期不做矩阵」更难违反。
 *
 * <p><b>`tagId` 不存在是 404，不是空列表。</b>空列表的意思是「这个技能没有任何共现」，
 * 是一个**正常结论**；拿它回答一个不存在的 id，前端只会显示「暂无共现」，用户以为分析跑过了。
 * 这类「用合法响应掩盖错误入参」最难排查——日志里一行异常都没有。判定走
 * {@link SkillTagReader}，不靠「共现结果是否为空」反推（没有共现不等于没有这个技能）。
 *
 * <p><b>补抽返回受理而非抽取结果</b>（4.4.5 判据）：一次请求内跑不完，硬等只能把接口设成
 * 分钟级超时，而超时那一刻分不清「还在跑」与「已经挂了」。编排在
 * {@link ExtractRetryTriggerService}，本层只做绑参与鉴权。
 *
 * <p><b>没有 `GET /tags/unmapped`。</b>该端点在 4.3.5 已由 `ti-governance` 的 `TagController`
 * 实现（返未映射外部标签 + `post_skill_tag` 频次），同一份数据建两个端点会让频次口径分叉。
 * 已登记偏差（tasks P-62）。
 *
 * <p>权限：共现按 spec 4.4「多维查询与统计汇总」行（负责人 ●、教师 ○、数据分析员 ●）；
 * 补抽写的是抽取状态，按「质量检测 / 清洗 / 评分」一类归数据分析员 ●，其余角色 40301。
 */
@RestController
@RequestMapping("/api/v1/analysis")
public class SkillController {

    private static final RoleCode[] VIEWERS = {
            RoleCode.MAJOR_LEADER, RoleCode.TEACHER, RoleCode.DATA_ANALYST
    };

    /** 补抽是数据加工动作，只有数据分析员可触发（spec 4.4）。 */
    private static final RoleCode[] EXTRACTORS = {RoleCode.DATA_ANALYST};

    /** 共现 Top N 默认值：D-31 只收敛了「单技能」这一维，条数未规定，本层取 10。 */
    static final int DEFAULT_TOP_N = 10;
    /** 补抽条数默认值（上限见 {@link ExtractRetryTriggerService#MAX_LIMIT}）。 */
    static final int DEFAULT_RETRY_LIMIT = 100;

    private final SkillAnalysisService skillAnalysisService;
    private final SkillTagReader skillTagReader;
    private final ExtractRetryTriggerService extractRetryTriggerService;

    public SkillController(SkillAnalysisService skillAnalysisService,
                           SkillTagReader skillTagReader,
                           ExtractRetryTriggerService extractRetryTriggerService) {
        this.skillAnalysisService = skillAnalysisService;
        this.skillTagReader = skillTagReader;
        this.extractRetryTriggerService = extractRetryTriggerService;
    }

    /**
     * 单技能共现 Top N。
     *
     * <p><b>`region` 已删除</b>（tasks 6.8.6）：`v_post_for_analysis` 未暴露省/市列（P-84 已裁撤
     * 该维度），原实现收下 `region` 却不落地——那是「看起来生效、实际被忽略」，比报参数错误更坏。
     *
     * @param tagId 被分析的技能；非正数 40001，不存在 40401
     * @param from  起始月，必填（AC-13，缺则 40001）
     * @param to    结束月，必填（AC-13）
     * @param topN  返回条数，缺省 {@value #DEFAULT_TOP_N}
     */
    @GetMapping("/skills/{tagId}/cooccurrence")
    public ApiResponse<CooccurrenceVO> cooccurrence(
            AuthContext auth,
            @PathVariable long tagId,
            @RequestParam(value = "positionId", required = false) Long positionId,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "topN", required = false) Integer topN) {
        auth.requireAnyRole(VIEWERS);
        if (tagId <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "技能标签 id 必须为正：%s", tagId);
        }
        if (!skillTagReader.exists(tagId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "技能标签不存在：%s", tagId);
        }
        int limit = topN == null ? DEFAULT_TOP_N : topN;
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "Top N 必须为正：%s（缺省 %d）", limit, DEFAULT_TOP_N);
        }

        MetricFilter filter = AnalysisFilters.filter(from, to, null, positionId, null);
        List<CooccurrenceReader.Cooccurrence> rows =
                skillAnalysisService.cooccurrence(tagId, filter, limit);
        List<CooccurrenceVO.Item> items = new ArrayList<>(rows.size());
        for (CooccurrenceReader.Cooccurrence row : rows) {
            items.add(new CooccurrenceVO.Item(row.tagId(), row.name(), row.count(), row.support()));
        }
        return ApiResponse.ok(new CooccurrenceVO(tagId, items));
    }

    /**
     * 触发补抽。
     *
     * @param request 可选上限；缺省 {@value #DEFAULT_RETRY_LIMIT}，越界夹到 1~500
     */
    @PostMapping("/extract/retry")
    public ApiResponse<ExtractRetryVO> retry(AuthContext auth,
                                             @RequestBody(required = false) ExtractRetryRequest request) {
        auth.requireAnyRole(EXTRACTORS);
        int limit = request == null || request.limit() == null
                ? DEFAULT_RETRY_LIMIT
                : clamp(request.limit());
        ExtractRetryTriggerService.TriggerResult result = extractRetryTriggerService.trigger(limit);
        return ApiResponse.ok(new ExtractRetryVO(result.readCount(), result.acceptedCount(),
                result.batches(), result.failedBatches()));
    }

    /**
     * 夹取上限而不是拒绝：`limit` 只是「这次最多处理多少」，给大了应当按上限做，
     * 而不是把一次正常的批量操作变成一次报错。**非正数仍然拒绝**——那是语义错误，
     * 不是「给多了」。
     */
    private static int clamp(int limit) {
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "补抽条数必须为正：%s", limit);
        }
        return Math.min(limit, ExtractRetryTriggerService.MAX_LIMIT);
    }
}
