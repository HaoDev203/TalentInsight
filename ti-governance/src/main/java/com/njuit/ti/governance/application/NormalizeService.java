package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.NormalizeMode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.JobTitle;
import com.njuit.ti.governance.domain.NormalizeMatcher;
import com.njuit.ti.governance.domain.repository.JobTitleRepository;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.domain.repository.StandardPositionRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 职位归一服务（tasks 3.2.2；SCN-02、REQ-05、AC-06、plan 5.2）。
 *
 * <p>两件事，边界很清楚：
 * <ol>
 *   <li><b>给建议</b>——从待归一队列取职位，逐条交给 {@link NormalizeMatcher}。
 *       建议**不写库**：plan 5.2 明确归一是人工动作（D-11），系统只给可解释的建议；</li>
 *   <li><b>落确认</b>——只有人工确认才写 {@code std_position_id} 与三个留痕字段，
 *       且必须走仓储的条件更新（{@code WHERE std_position_id IS NULL}），
 *       后到者失败而不是覆盖。</li>
 * </ol>
 *
 * <p><b>无建议必须说明原因。</b>{@link PendingSuggestion} 的构造期约束保证「没有建议」与
 * 「还没算」在类型上不可混淆：界面显示「无匹配（三级均未命中）」，而不是一片空白。
 *
 * <p><b>归一方式由本类判定，不由调用方传。</b>{@link NormalizeMode} 的两值之差是「是否采纳了
 * 系统建议」，这个比率用来评估建议质量；让前端自报，误传或谎报都会把评估口径污染掉。
 * 故本类重算一次建议，目标岗位恰为首位建议 → 「系统建议采纳」，否则「人工指定」。
 * 重算的代价是一次内存匹配，换掉的是一整类统计失真。
 *
 * <p><b>不校验目标岗位是否启用。</b>spec 附录 B.2 写着停用岗「不参与排行，但历史数据仍可查」，
 * 归一正是让历史帖子挂上岗位的动作；拒绝停用岗会让停用前采集的职位永远归不了类。
 *
 * <p><b>候选集在每次取建议时从标准岗位库现查</b>（v4.88，P-72 部分关闭）。此前由装配处
 * 注入 {@code List.of()}，于是三级匹配的输入恒为空、建议恒为空，界面又在「无建议」时
 * 不渲染任何选择控件——待归一队列从「给不出建议」退化成「一条也确认不了」。现改为
 * 读 {@link StandardPositionRepository#findAllEnabled()}：标准岗位在运行期新增或停用后
 * 立刻反映到下拉与建议里，不需要重启（快照式注入的失效方式最容易被当成 bug：
 * 「刚建的岗位下拉里没有」）。别名与关键词仍无列（DB-CUT-03 裁掉别名表），故本期只有
 * **精确名**一级能自动命中，其余仍需人工在下拉里指定——这恰好是 D-11 要求的形态。
 *
 * <p>对应 tasks 3.2.2。
 */
public final class NormalizeService {

    /** 三级匹配全未命中时的展示文案；与「加载中」「空指针」区分开。 */
    static final String NO_MATCH_REASON = "无匹配：精确名、别名、关键词三级均未命中";

    private final JobTitleRepository jobTitles;
    private final StandardPositionRepository positions;
    private final NormalizeMatcher matcher;

    public NormalizeService(JobTitleRepository jobTitles, StandardPositionRepository positions,
                            NormalizeMatcher matcher) {
        this.jobTitles = requireArg(jobTitles, "企业职位仓储不能为空");
        this.positions = requireArg(positions, "标准岗位仓储不能为空");
        this.matcher = requireArg(matcher, "归一匹配器不能为空");
    }

    /**
     * 取待归一队列的一页并逐条给建议。
     *
     * @param keyword 职位名称模糊匹配词；{@code null}/空白表示不筛选
     * @param offset  跳过行数，{@code >= 0}
     * @param limit   本页最多行数，必须为正
     * @return 与队列同序的建议页；每条**要么有建议、要么有原因**，`total` 是筛选后的总条数
     * @throws BusinessException 40001 当 offset 为负或 limit 非正
     */
    public PageSlice<PendingSuggestion> suggestPending(String keyword, int offset, int limit) {
        if (offset < 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "待归一跳过行数不能为负：" + offset);
        }
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "待归一取数条数必须为正：" + limit);
        }
        PageSlice<JobTitle> page = jobTitles.findPendingNormalize(keyword, offset, limit);
        // 候选集每页取一次，不在循环里查：一页 20 条职位 × 11 个岗位会变成 20 次同一条 SQL，
        // 而这里要的只是「本页共用一个候选快照」——同一页内换了岗位也没有意义。
        List<NormalizeMatcher.Candidate> candidates = candidates();
        List<PendingSuggestion> result = new ArrayList<>(page.items().size());
        for (JobTitle title : page.items()) {
            List<NormalizeMatcher.Match> matches = matcher.suggest(title.rawName(), candidates);
            result.add(new PendingSuggestion(title.id(), title.rawName(), matches,
                    matches.isEmpty() ? NO_MATCH_REASON : null));
        }
        return new PageSlice<>(result, page.total());
    }

    /**
     * 人工确认归一。
     *
     * @param titleId      待归一的职位
     * @param stdPositionId 人工选定的标准岗位（可以是建议首位，也可以是改选的其他岗位）
     * @param operatorId   操作人
     * @param at           确认时间
     * @throws BusinessException 40001 职位/岗位不存在或时间为空；40901 该职位已被归一
     */
    public void confirm(long titleId, long stdPositionId, long operatorId, LocalDateTime at) {
        if (at == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "归一确认时间不能为空");
        }
        JobTitle title = jobTitles.findById(titleId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PARAM_INVALID, "企业职位不存在：" + titleId));
        positions.findById(stdPositionId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PARAM_INVALID, "标准岗位不存在：" + stdPositionId));

        NormalizeMode mode = takesTopSuggestion(title, stdPositionId)
                ? NormalizeMode.SYSTEM_SUGGESTION
                : NormalizeMode.MANUAL;
        boolean written = jobTitles.confirmNormalization(titleId, stdPositionId, mode, operatorId, at);
        if (!written) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "该职位已被归一，请刷新后重新选择：" + titleId);
        }
    }

    private boolean takesTopSuggestion(JobTitle title, long stdPositionId) {
        List<NormalizeMatcher.Match> matches = matcher.suggest(title.rawName(), candidates());
        return !matches.isEmpty() && matches.get(0).positionId() == stdPositionId;
    }

    /**
     * 把启用中的标准岗位折成匹配器要的候选。
     *
     * <p>别名与关键词给空集合而不是空构造：{@link NormalizeMatcher.Candidate} 的
     * 「无别名请给空集合」就是为这种「只有名称可匹配」的情形留的，不能传 null
     * （构造期会拒，因为 null 与「没有」在语义上不是一回事）。
     */
    private List<NormalizeMatcher.Candidate> candidates() {
        return positions.findAllEnabled().stream()
                .map(position -> new NormalizeMatcher.Candidate(position.id(), position.name()))
                .toList();
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 一条待归一职位的建议结论。
     *
     * <p>构造期强制「有建议」与「有原因」互斥且必居其一——两者都空，界面就只剩一个空白格，
     * 排查时分不清是「没算」还是「算了没命中」。
     *
     * @param matches       建议列表；精确/别名命中至多一条，关键词命中原样保留排序
     * @param noMatchReason 无建议时的可展示原因；有建议时为 null
     */
    public record PendingSuggestion(long titleId, String rawName,
                                    List<NormalizeMatcher.Match> matches,
                                    String noMatchReason) {

        public PendingSuggestion {
            matches = List.copyOf(requireArg(matches, "建议列表不能为空（无建议请给空列表）"));
            if (matches.isEmpty() && (noMatchReason == null || noMatchReason.isBlank())) {
                throw new IllegalArgumentException("无建议时必须给出原因，不能留空");
            }
            if (!matches.isEmpty() && noMatchReason != null) {
                throw new IllegalArgumentException("有建议时不应再带无建议原因");
            }
            noMatchReason = noMatchReason == null ? null : noMatchReason.trim();
        }

        public boolean hasSuggestion() {
            return !matches.isEmpty();
        }
    }
}
