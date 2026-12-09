package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.CourseUpdateSuggestion;
import com.njuit.ti.resource.domain.repository.CourseUpdateSuggestionRepository;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 课程更新建议的提交 / 审批 / 驳回编排（tasks 3.7.2；SCN-06、REQ-25/26、AC-31/AC-32）。
 *
 * <p><b>领域规则不在这里重写</b>：依据必填、自批拦截、状态转移、驳回理由必填都在
 * {@link CourseUpdateSuggestion} 内（2.3.9/2.3.10 已验）。本类只承担三件聚合做不了的事：
 * <ol>
 *   <li><b>异常映射</b>——领域构造器与驳回用 {@code IllegalArgumentException} 表达「调用方填错」，
 *       但全局兜底 {@code onUnknown} 会把 IAE 报成 50000；4.5.5 要求缺依据返回 40001，
 *       故在此转成 {@code BusinessException(PARAM_INVALID)}。只包领域调用，不包仓储，
 *       免得把基础设施的 IAE 误报成用户传参错。</li>
 *   <li><b>持久化</b>——领域对象只改自身状态，审批结果必须整体回写仓储才算生效；
 *       且只在领域方法成功后写，被拒时不留半个审批痕迹。</li>
 *   <li><b>目标不存在</b>——查不到建议报 40401，而非 NPE 或「审批成功」。</li>
 * </ol>
 *
 * <p>错误码按 plan 6.2 :811：自批 40301（越权）、非法状态转移 40901（冲突）、缺依据 40001。
 * tasks 3.7.1 的「自批 40901」是单处笔误，见 P-51。
 */
@Service
public final class CourseUpdateSuggestionService {

    private final CourseUpdateSuggestionRepository repository;

    public CourseUpdateSuggestionService(CourseUpdateSuggestionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "课程更新建议仓储不能为空");
    }

    /**
     * 建议列表（`GET /course-suggestions`；tasks 4.5.6）。
     *
     * <p>两个条件都可空 = 不限。方法体只有一行转发：筛选与排序在端口实现里（SQL 侧），
     * 本层若再过滤一遍，就会出现「先按状态筛、再按状态筛一次」的两套口径。
     *
     * <p>2026-12-01 增量补入（tasks P-64）：3.7.2 的提交/审批不需要列表。
     */
    public List<CourseUpdateSuggestion> list(Long courseId, SuggestionState status) {
        return repository.find(courseId, status);
    }

    /** 教师提交建议；依据缺失由领域构造器拒，此处统一映射为 40001。 */
    public CourseUpdateSuggestion submit(long courseId, long proposerId, String content,
                                         String basis, Long relatedSkillTagId, String relatedMetricCode) {
        CourseUpdateSuggestion suggestion;
        try {
            suggestion = new CourseUpdateSuggestion(null, courseId, proposerId, content, basis,
                    relatedSkillTagId, relatedMetricCode);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, ex.getMessage());
        }
        return repository.save(suggestion);
    }

    /**
     * 审批通过；自批与终态改判由领域抛 40301 / 40901，本类不做状态判断。
     *
     * @param selfApprovalAllowed 是否允许审批自己提交的建议。**由接口层按角色给出**
     *                            （v3.12：超管可自批，专业负责人不可）——本层不解析角色，
     *                            只把权限层的结论原样传给领域
     */
    public CourseUpdateSuggestion approve(long suggestionId, long approverId, boolean selfApprovalAllowed) {
        CourseUpdateSuggestion suggestion = requireSuggestion(suggestionId);
        suggestion.approve(approverId, selfApprovalAllowed);
        return repository.save(suggestion);
    }

    /** 驳回；理由为空映射 40001，其余规则同 {@link #approve}。 */
    public CourseUpdateSuggestion reject(long suggestionId, long approverId, String reason,
                                         boolean selfApprovalAllowed) {
        CourseUpdateSuggestion suggestion = requireSuggestion(suggestionId);
        try {
            suggestion.reject(approverId, reason, selfApprovalAllowed);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, ex.getMessage());
        }
        return repository.save(suggestion);
    }

    private CourseUpdateSuggestion requireSuggestion(long suggestionId) {
        return repository.findById(suggestionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "课程更新建议不存在：%s", suggestionId));
    }
}
