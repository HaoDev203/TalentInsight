package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.governance.domain.StandardPosition;
import com.njuit.ti.governance.domain.repository.StandardPositionRepository;
import com.njuit.ti.governance.interfaces.dto.StandardPositionVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 标准岗位只读接口（tasks 4.3.7）。
 *
 * <p><b>为什么需要这个端点：</b>归一确认的入参是 `stdPositionId`，而待归一页此前
 * 没有任何地方能拿到「可选的岗位有哪些」——建议为空时页面连一个可选项都渲染不出来，
 * 28 条待归一因此一条也确认不了。这个端点就是下拉的数据源。
 *
 * <p><b>只读、只列启用、不分页。</b>标准岗位是低频变更的基线数据（本机 11 条，
 * NFR 上限 500），分页会让「选一个岗位」变成翻页动作；不提供写端点是有意的：
 * 新建标准岗位等于扩统计口径（spec 把系统口径限定在软件和信息技术服务业），
 * 属需要评审的动作，不该在归一的顺手位置开一个入口。
 *
 * <p>权限与归一同为数据分析员（spec 4.4「岗位归一确认」一行只有该角色为 ●）：
 * 下拉本身不敏感，但它只服务于归一这一个动作，给其他角色开一个用不上的入口
 * 只会让权限矩阵多出一条无法解释的例外。
 */
@RestController
@RequestMapping("/api/v1/governance/std-positions")
public class StandardPositionController {

    private final StandardPositionRepository positions;

    public StandardPositionController(StandardPositionRepository positions) {
        this.positions = positions;
    }

    /** 启用中的标准岗位全集，按产业分类与名称排序（排序由仓储给出，前端不再二次排序）。 */
    @GetMapping
    public ApiResponse<List<StandardPositionVO>> list(AuthContext auth) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        List<StandardPositionVO> list = positions.findAllEnabled().stream()
                .map(StandardPositionController::toVo)
                .toList();
        return ApiResponse.ok(list);
    }

    private static StandardPositionVO toVo(StandardPosition position) {
        return new StandardPositionVO(position.id(), position.name(), position.category().code());
    }
}
