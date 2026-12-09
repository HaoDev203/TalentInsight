package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.resource.domain.KnowledgePoint;

import java.util.List;
import java.util.Optional;

/**
 * 知识技能点仓储端口（`knowledge_point` 聚合根；REQ-23、AC-59、D-32）。
 *
 * <p>调用点：3.6.4 `KnowledgePointService`（维护 + 挂标签）、3.6.7/3.6.8 `CoverageService`
 * （分母 = 全部已维护技能点，经 2.4.14 的 `CoverageCalculator` 算）。
 *
 * <p>**`findAll` 是覆盖率的唯一取数口**：分母口径「全部已维护技能点」在 2.4.14 里用
 * `coverageEligible()` 判定（未关联标签者不进分母），故这里必须返回**全部**点、
 * 不能在 SQL 层先过滤掉未关联标签的——那样分母在两种口径下会不一致，
 * 而 AC-61 的 118/120 正好卡在「未关联的 2 个不进分母」这一个差别上。
 *
 * <p>唯一键 `uk_kp_code (course_id, code, is_deleted)`：同课程下编码唯一。
 * `kp_skill_tag` 的多对多由实现侧随聚合一起写（聚合持有 `skillTags`）。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface KnowledgePointRepository {

    /** 调用方：tasks 3.6.4（编辑前读取）。 */
    Optional<KnowledgePoint> findById(long knowledgePointId);

    /** 调用方：tasks 3.6.4（按课程维护技能点）、3.6.5（案例关联点选择）。 */
    List<KnowledgePoint> findByCourse(long courseId);

    /**
     * 全部已维护技能点（覆盖率的分子分母原材料）。
     *
     * <p>调用方：tasks 3.6.7 `CoverageService`（经 2.4.14 计算）。
     */
    List<KnowledgePoint> findAll();

    /**
     * 新建或整体回写，连同多值标签关联一起落（主键为空即新建）。
     *
     * <p>调用方：tasks 3.6.4 `KnowledgePointService`。
     */
    KnowledgePoint save(KnowledgePoint knowledgePoint);

    /**
     * 把某课程下的技能点全部软删（tasks 4.5.9；AC-74）。
     *
     * <p>**必须是软删**：`knowledge_point` 是历史课程更新建议与案例关联的锚点，
     * 且运行账号对它只有 `SELECT / INSERT / UPDATE`（`V3` §F、`D-41`）。
     *
     * <p>**必须是级联**：删了课程却留着技能点，它们会继续被 {@link #findAll()} 算进
     * 覆盖率的分母，而界面上已经没有入口能维护它们——覆盖率于是永远到不了 100%，
     * 且没人找得到原因。`kp_skill_tag` 不用跟着置位：视图与实现侧的标签读取都按
     * 「技能点未删」过滤，孤儿关联行查不出来。
     *
     * @return 受影响的技能点数（调用方据此可判断是否留下孤儿，也可只做日志）
     */
    int softDeleteByCourse(long courseId);
}
