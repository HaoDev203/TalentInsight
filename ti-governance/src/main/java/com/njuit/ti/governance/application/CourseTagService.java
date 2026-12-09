package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.SkillTagRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 课程技能标签基线维护（tasks 4.3.10；spec 4.4「课程技能标签基线维护」、REQ-15、SCN-04 第 0 步）。
 *
 * <p>这是「外部先新建几个标签」那一步的落点：使用者自己录入课程锚点词，之后导入数据
 * 产生的外部词才由 T-02 在这个集合里找对应。OI-13 原本挂起的是「采购人提供初始词表」，
 * 本轮按用户裁决改为**系统内自助录入**，不再等外部输入；词表规模仍受 NFR-08 上限 2000 约束。
 *
 * <p><b>只管启用中的课程标签</b>：停用是软删，停用后不再进 `findCourseTags` 的候选与下拉，
 * 但 `mapped_to_id` 已指向它的历史数据保留（口径同附录 B.2 的停用标准岗位）。
 *
 * <p><b>权限在 Controller，不在这里</b>：spec 4.4 该行只给专业负责人 ●，`admin` 超管由
 * `AuthContext` 短路放行；服务层不重复判角色，避免两处各判一半。
 */
@Service
public final class CourseTagService {

    private static final int MAX_COURSE_TAGS = 2000;

    private final SkillTagRepository tags;

    public CourseTagService(SkillTagRepository tags) {
        if (tags == null) {
            throw new IllegalArgumentException("技能标签仓储不能为空");
        }
        this.tags = tags;
    }

    /** 启用中的课程标签全集（T-02 唯一候选集 / 人工下拉数据源）。 */
    public List<SkillTag> listEnabled() {
        return tags.findCourseTags(MAX_COURSE_TAGS);
    }

    /**
     * 新建一条课程技能标签。
     *
     * @throws BusinessException 40001 名称为空或维度非法；40901 同名（归一后）
     */
    public SkillTag create(String name, String category) {
        if (name == null || name.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "标签名称不能为空");
        }
        TagDimension dimension = TagDimension.of(category)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "分类维度只能是技能 / 工具 / 工程能力：" + category));
        SkillTag candidate = new SkillTag(null, name.trim(), TagType.COURSE, dimension,
                TagCreatedSource.COURSE_MAINTAINED);
        return tags.insertCourseTag(candidate);
    }

    /**
     * 停用一条课程技能标签。
     *
     * @throws BusinessException 40401 标签不存在、不是课程标签或已停用
     */
    public void disable(long id) {
        if (!tags.disableCourseTag(id)) {
            throw new BusinessException(ErrorCode.NOT_FOUND,
                    "课程技能标签不存在或已停用：" + id);
        }
    }
}
