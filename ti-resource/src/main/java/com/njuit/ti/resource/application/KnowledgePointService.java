package com.njuit.ti.resource.application;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.repository.KnowledgePointRepository;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 知识技能点维护（tasks 3.6.4；SCN-06、REQ-23、AC-59）。
 *
 * <p>标签类型校验交给 {@link KnowledgePoint} 构造器（2.2.15 已落），本服务不重复判断；
 * 未关联标签要给出可展示标记，不能让界面把「未维护」显示成空白。覆盖率分母的口径
 * 全在 `CoverageCalculator`，本服务只暴露领域事实（是否关联），不另写一套筛选规则。
 */
@Service
public final class KnowledgePointService {

    public static final String UNLINKED_MARKER = "未关联标签";

    private final KnowledgePointRepository repository;

    public KnowledgePointService(KnowledgePointRepository repository) {
        this.repository = Objects.requireNonNull(repository, "技能点仓储不能为空");
    }

    public KnowledgePoint create(KnowledgePoint point) {
        return repository.save(point);
    }

    /**
     * 编辑前读取（tasks 4.5.7）。
     *
     * <p>不存在时抛 `40401` 而不是 `40001`：这两件事在前端要给的下一步不一样——
     * 「你填错了」该改字段，「这条没了」该刷新列表。`describe` 沿用 `40001` 是历史行为，
     * 本方法不再跟着它错。
     */
    public KnowledgePoint load(long knowledgePointId) {
        return repository.findById(knowledgePointId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "技能点不存在：%s", knowledgePointId));
    }

    /**
     * 改名称与标签关联（tasks 4.5.7）。
     *
     * <p>标签按**目标集合**落库，由仓储对齐（多者软删、缺者插入、已删者恢复）；
     * 本服务不再写第二套「该删哪些」的判断——那种判断一旦与仓储不一致，
     * 覆盖率分子分母就会各说各话。
     */
    public KnowledgePoint update(KnowledgePoint point) {
        if (point.id() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "修改技能点必须带标识");
        }
        return repository.save(point);
    }

    public List<KnowledgePoint> listByCourse(long courseId) {
        return repository.findByCourse(courseId);
    }

    /** 供界面展示的只读视图：未关联时标记非空，前端无需再次猜「空数组是什么意思」。 */
    public PointView describe(long knowledgePointId) {
        KnowledgePoint point = repository.findById(knowledgePointId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "技能点不存在：%s", knowledgePointId));
        return new PointView(point.code(), point.name(), point.skillTags().size(),
                point.isTagged(), point.isTagged() ? null : UNLINKED_MARKER);
    }

    public record PointView(String code, String name, int tagCount, boolean linked, String marker) {
    }
}
