package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.common.web.PageQuery;
import com.njuit.ti.common.web.PageResult;
import com.njuit.ti.governance.application.TagMappingService;
import com.njuit.ti.governance.application.TagQueryService;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.interfaces.dto.TagMappingRequest;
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
 * 技能标签映射接口（tasks 4.3.6；SCN-04、REQ-15/16、AC-20/AC-54/AC-55、DC-06、plan 6.2）。
 *
 * <p><b>两个端点都只对数据分析员开放</b>：spec 4.4「标签映射确认」行只有该角色为 ●。
 * 教师侧看到的是紧缺结果的聚合视图，不接触未映射词表。
 *
 * <p><b>确认人取自 {@code AuthContext}，不接受前端传参</b>（4.3.6 判据）：
 * `map_confirmed_by` 是「谁认可了这条映射」的唯一依据，可传就等于可伪造。
 *
 * <p><b>映射方向由服务层判</b>（DC-06）：只允许外部技能标签 → 课程技能标签，
 * 反向与同类都拒 40001。本类不预判，避免两处各判一半。
 */
@RestController
@RequestMapping("/api/v1/governance/tags")
public class TagController {

    private final TagQueryService tagQueryService;
    private final TagMappingService tagMappingService;

    public TagController(TagQueryService tagQueryService, TagMappingService tagMappingService) {
        this.tagQueryService = tagQueryService;
        this.tagMappingService = tagMappingService;
    }

    /**
     * 未映射的外部技能标签（带引用频次）。
     *
     * <p>频次是 AC-20「未映射即计入紧缺」的入口数据，也是 6.7.4 页面排序的依据；
     * 排序本身在前端做——应用层对一页重排会让同一条标签出现在两页里。
     */
    @GetMapping("/unmapped")
    public ApiResponse<PageResult<UnmappedTagVO>> unmapped(
            AuthContext auth,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        PageQuery query = PageQuery.of(page, size);
        PageSlice<TagQueryService.UnmappedTag> slice = tagQueryService.unmapped(
                (int) Math.min(query.offset(), (long) Integer.MAX_VALUE), query.size());

        List<UnmappedTagVO> list = new ArrayList<>(slice.items().size());
        for (TagQueryService.UnmappedTag item : slice.items()) {
            list.add(new UnmappedTagVO(item.tag().id(), item.tag().name(),
                    item.tag().tagDimension().code(), item.postCount()));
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
}
