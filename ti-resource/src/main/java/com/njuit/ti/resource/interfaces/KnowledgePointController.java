package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.application.KnowledgePointService;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.SkillTagRef;
import com.njuit.ti.resource.domain.port.SkillTagTypeReader;
import com.njuit.ti.resource.interfaces.dto.KnowledgePointRequest;
import com.njuit.ti.resource.interfaces.dto.KnowledgePointVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 知识技能点接口（tasks 4.5.2；SCN-06、REQ-23、AC-29/AC-59、plan 6.2）。
 *
 * <p><b>多标签是判据的一部分</b>：技能点与课程技能标签是多对多（D-18 两层标签），
 * 提交 3 个 id 后回读必须是 3 个，不能只留第一个——只留一个的话覆盖率分子会凭空变小，
 * 而界面上看不出「少存了」。
 *
 * <p><b>`tagState` 与 `tagIds` 同时给</b>（AC-59 / DC-10）：「未关联标签」是**独立状态**，
 * 不是「关联了 0 个」的另一种说法——它不进覆盖率分母。只给空数组的话前端分不清
 * 「尚未维护」与「已清空」。
 *
 * <p><b>标签类型必须真查</b>（`SkillTagTypeReader`）：领域只允许关联课程技能标签
 * （挂外部标签会让锚点指向自己、覆盖关系成环）。若接口层给每个 id 硬填 `COURSE`，
 * 这条校验在边界上等于被关掉，只有领域单测还守着它。
 *
 * <p><b>没有 `PUT`</b>：plan 6.2 在同一路径上列了 PUT，但 `KnowledgePointRequest` 没有标识字段，
 * 无法定位要改哪一条；补 `id` 或改路径属契约变更，登记在 tasks P-64。
 * 判据要求的是「CRUD」中的 C（多标签）与 R（未关联标记），两者都用 POST/GET 达成。
 *
 * <p>权限同 {@link CourseController}：负责人可写，教师只读。
 */
@RestController
@RequestMapping("/api/v1/resource/knowledge-points")
public class KnowledgePointController {

    private static final RoleCode[] READERS = {RoleCode.MAJOR_LEADER, RoleCode.TEACHER};
    private static final RoleCode[] WRITERS = {RoleCode.MAJOR_LEADER};

    private final KnowledgePointService service;
    private final SkillTagTypeReader tagTypeReader;

    public KnowledgePointController(KnowledgePointService service, SkillTagTypeReader tagTypeReader) {
        this.service = service;
        this.tagTypeReader = tagTypeReader;
    }

    /**
     * 按课程列出技能点。
     *
     * @param courseId 必填：技能点按课程组织，缺失时「列出全部」会让界面把不同课程的同名技能点
     *                 混在一起，而它们的编码唯一键是「课程 + 编码」
     */
    @GetMapping
    public ApiResponse<List<KnowledgePointVO>> list(AuthContext auth,
                                                    @RequestParam(value = "courseId", required = false) Long courseId) {
        auth.requireAnyRole(READERS);
        if (courseId == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "courseId 必填（技能点按课程组织）");
        }
        List<KnowledgePointVO> rows = new ArrayList<>();
        for (KnowledgePoint point : service.listByCourse(courseId)) {
            rows.add(KnowledgePointVO.of(point, KnowledgePointService.UNLINKED_MARKER));
        }
        return ApiResponse.ok(rows);
    }

    /** 新建技能点；返回体键名按 plan 6.2 原文 `{kpId}`。 */
    @PostMapping
    public ApiResponse<Map<String, Long>> create(AuthContext auth,
                                                 @RequestBody(required = false) KnowledgePointRequest request) {
        auth.requireAnyRole(WRITERS);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "技能点信息必填");
        }
        try {
            KnowledgePoint point = service.create(build(request));
            return ApiResponse.ok(Map.of("kpId", point.id()));
        } catch (IllegalArgumentException e) {
            // 编码格式、名称、标签类型三条不变量都在领域构造器里；IAE 一律是「填错」→ 40001
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
    }

    /**
     * DTO → 领域对象。
     *
     * <p>标签类型来自 {@link SkillTagTypeReader} 的真实值，**不硬填 `COURSE`**：
     * 硬填会让「挂了外部标签」这种错误在接口层永远通过，直到写入数据库才由约束拦下，
     * 而那时错误信息与用户操作之间已经隔了一层。
     */
    private KnowledgePoint build(KnowledgePointRequest request) {
        List<Long> tagIds = request.tagIds() == null ? List.of() : request.tagIds();
        Map<Long, TagType> types = tagTypeReader.types(tagIds);
        List<SkillTagRef> tags = new ArrayList<>(tagIds.size());
        for (Long tagId : tagIds) {
            TagType type = types.get(tagId);
            if (type == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "技能标签不存在：%s", tagId);
            }
            tags.add(new SkillTagRef(tagId, type));
        }
        return new KnowledgePoint(null, request.courseId(), request.code(), request.name(), tags);
    }
}
