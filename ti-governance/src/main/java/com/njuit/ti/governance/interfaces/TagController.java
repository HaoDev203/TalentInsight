package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.common.web.PageQuery;
import com.njuit.ti.common.web.PageResult;
import com.njuit.ti.governance.application.CourseTagService;
import com.njuit.ti.governance.application.TagMappingService;
import com.njuit.ti.governance.application.TagQueryService;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.interfaces.dto.CourseTagCreateRequest;
import com.njuit.ti.governance.interfaces.dto.CourseTagVO;
import com.njuit.ti.governance.interfaces.dto.TagMappingRequest;
import com.njuit.ti.governance.interfaces.dto.TagSuggestionBatchVO;
import com.njuit.ti.governance.interfaces.dto.TagSuggestionVO;
import com.njuit.ti.governance.interfaces.dto.UnmappedTagVO;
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
 * 技能标签接口（tasks 4.3.5/4.3.6/4.3.10；SCN-04、REQ-15/16、AC-20/AC-54/AC-55、DC-06、plan 6.2）。
 *
 * <p><b>写操作按动作分两拨权限</b>（spec 4.4）：
 * <ul>
 *   <li>标签映射确认 / 发起 T-02 建议：只有数据分析员 ●；</li>
 *   <li>课程技能标签基线维护（新建 / 停用）：只有专业负责人 ●，`admin` 超管由
 *       {@code AuthContext} 短路放行。教师侧该行是 △（OI-18 待裁定），实现默认拒绝。</li>
 * </ul>
 * 读白名单含专业负责人（tasks 6.8.8，关闭 P-58 主因）：紧缺结果的正牌受众是负责人；
 * 教师读「课程标签全集」按 v5.00 放开（spec 4.4 新增行「课程技能标签查看」）——
 * 教师提交课程更新建议时要从**同一闭集**里选关联标签（REQ-25），不放开的直接后果是
 * 建议页的标签下拉在教师账号下永远是空的，而写（新建 / 停用）仍默认拒绝，△ 的裁定不因此改变。
 *
 * <p><b>确认人取自 {@code AuthContext}，不接受前端传参</b>（4.3.6 判据）：
 * `map_confirmed_by` 是「谁认可了这条映射」的唯一依据，可传就等于可伪造。
 *
 * <p><b>建议 ≠ 映射</b>：`POST /suggest` 只写 `map_suggested_*`；`mapped_to_id`
 * 只在 `POST /{id}/map` 人工确认时写，且条件更新不可覆盖（40901，AC-55）。
 */
@RestController
@RequestMapping("/api/v1/governance/tags")
public class TagController {

    private static final int DEFAULT_SUGGEST_LIMIT = 200;
    private static final int MAX_SUGGEST_LIMIT = 2000;

    private final TagQueryService tagQueryService;
    private final TagMappingService tagMappingService;
    private final CourseTagService courseTagService;

    public TagController(TagQueryService tagQueryService, TagMappingService tagMappingService,
                         CourseTagService courseTagService) {
        this.tagQueryService = tagQueryService;
        this.tagMappingService = tagMappingService;
        this.courseTagService = courseTagService;
    }

    /**
     * 未映射的外部技能标签（带引用频次与已落库建议）。
     *
     * <p>频次是 AC-20「未映射即计入紧缺」的入口数据，也是 6.7.4 页面排序的依据；
     * 排序本身在前端做——应用层对一页重排会让同一条标签出现在两页里。
     *
     * <p><b>读建议不调模型</b>：`suggestedId/suggestedScore` 来自已落库的 `map_suggested_*`。
     * 打开页面就跑一次模型既慢又贵，还会把建议列刷成同一个批次的产物。
     */
    @GetMapping("/unmapped")
    public ApiResponse<PageResult<UnmappedTagVO>> unmapped(
            AuthContext auth,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST, RoleCode.MAJOR_LEADER);
        PageQuery query = PageQuery.of(page, size);
        PageSlice<TagQueryService.UnmappedTag> slice = tagQueryService.unmapped(
                (int) Math.min(query.offset(), (long) Integer.MAX_VALUE), query.size());

        List<UnmappedTagVO> list = new ArrayList<>(slice.items().size());
        for (TagQueryService.UnmappedTag item : slice.items()) {
            list.add(new UnmappedTagVO(item.tag().id(), item.tag().name(),
                    item.tag().tagDimension().code(), item.postCount(),
                    item.suggestedId(), item.suggestedScore()));
        }
        return ApiResponse.ok(PageResult.of(list, slice.total(), query));
    }

    /**
     * 确认映射：把外部标签挂到某个课程标签上。
     *
     * <p>幂等语义：**已确认的映射不能被覆盖**（条件更新 `mapped_to_id IS NULL` → 40901）。
     * 允许覆盖的话，一条被人明确否掉的映射会被下一次建议悄悄改掉，而留痕列只留最后一个人的名字
     * （AC-55「未确认等同未映射」）。
     */
    @PostMapping("/{id}/map")
    public ApiResponse<Void> map(AuthContext auth, @PathVariable long id,
                                 @RequestBody(required = false) TagMappingRequest request) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        if (request == null || request.targetTagId() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择要映射到的课程标签");
        }
        tagMappingService.confirm(id, request.targetTagId(), auth.userId());
        return ApiResponse.ok();
    }

    /**
     * 启用中的课程标签全集：人工下拉数据源，也是 T-02 唯一允许的目标集合。
     *
     * <p>读白名单含**教师**（v5.00 / spec 4.4 新增「课程技能标签查看」行）：课程更新建议的
     * 「关联技能标签」与技能点挂标签都要从同一闭集里选，教师若读不到，下拉只能是空的。
     * 放开的是「读到词表」，不是「维护词表」——新建 / 停用仍只认专业负责人。
     */
    @GetMapping("/course-tags")
    public ApiResponse<List<CourseTagVO>> courseTags(AuthContext auth) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST, RoleCode.MAJOR_LEADER, RoleCode.TEACHER);
        List<CourseTagVO> list = courseTagService.listEnabled().stream()
                .map(TagController::toVo).toList();
        return ApiResponse.ok(list);
    }

    /** 新建课程技能标签（基线维护）。同名由唯一键挡成 40901，不吞异常。 */
    @PostMapping("/course-tags")
    public ApiResponse<CourseTagVO> createCourseTag(
            AuthContext auth, @RequestBody(required = false) CourseTagCreateRequest request) {
        auth.requireAnyRole(RoleCode.MAJOR_LEADER);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请给出标签名称与分类维度");
        }
        SkillTag created = courseTagService.create(request.name(), request.category());
        return ApiResponse.ok(toVo(created));
    }

    /** 停用课程技能标签（软删，不参与后续候选；历史映射保留）。 */
    @PostMapping("/course-tags/{id}/disable")
    public ApiResponse<Void> disableCourseTag(AuthContext auth, @PathVariable long id) {
        auth.requireAnyRole(RoleCode.MAJOR_LEADER);
        courseTagService.disable(id);
        return ApiResponse.ok();
    }

    /**
     * 人工发起 T-02 批量映射建议：这是「导入数据后由 AI 辅助匹配」的触发点
     * （SCN-04「人工发起批量重抽」）。只写建议列，不写映射列；模型不可用时
     * `reason` 带原因、建议列表只含已命中的精确建议，界面必须显式呈现（BI-09）。
     */
    @PostMapping("/suggest")
    public ApiResponse<TagSuggestionBatchVO> suggest(
            AuthContext auth,
            @RequestParam(value = "limit", required = false) Integer limit) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        int size = (limit == null || limit <= 0)
                ? DEFAULT_SUGGEST_LIMIT : Math.min(limit, MAX_SUGGEST_LIMIT);
        TagMappingService.SuggestionBatch batch = tagMappingService.suggest(size);
        List<TagSuggestionVO> list = batch.suggestions().stream()
                .map(s -> new TagSuggestionVO(s.tagId(), s.targetTagId(), s.confidence(),
                        s.decision(), s.reason(), s.lowConfidence()))
                .toList();
        return ApiResponse.ok(new TagSuggestionBatchVO(list, batch.reason()));
    }

    private static CourseTagVO toVo(SkillTag tag) {
        return new CourseTagVO(tag.id(), tag.name(), tag.tagDimension().code());
    }
}
