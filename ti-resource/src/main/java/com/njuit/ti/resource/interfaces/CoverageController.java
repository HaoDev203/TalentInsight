package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.resource.application.CoverageService;
import com.njuit.ti.resource.domain.CoverageCalculator;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.interfaces.dto.CoverageVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 知识技能点覆盖率接口（tasks 4.5.4；SCN-06、REQ-24、AC-61、D-32、plan 6.2）。
 *
 * <p><b>分子分母都要给</b>（4.5.3 判据「覆盖率响应含分子分母」）：只回一个 98.3% 无法解释
 * 剩下的 1.7%，也无法判断是「技能点漏维护」还是「案例没挂上」——两者的处置完全不同。
 *
 * <p><b>不可计算时 `rate=null` + `reason`</b>（BI-12）：分母为 0 说明「还没有已维护技能点」，
 * 不是「覆盖率 0%」。以 0 代填会让看板显示一条贴底的进度条，用户以为资源建设做了但全没覆盖。
 *
 * <p><b>本类不做任何统计</b>：口径全在 `CoverageCalculator`（2.4.14），本层只做
 * `CoverageReport` → `CoverageVO` 的形状映射与「未关联标签数」的原始计数
 * （该计数是分母之外的独立维度，不是覆盖率的一部分）。
 *
 * <p>权限按 spec 4.4「项目案例与实践资源管理」与「课程体系与知识技能点维护」两行：
 * 负责人 ●、教师 ○。覆盖率是资源建设的验收口径（D-32），教师需要看它决定补什么案例。
 */
@RestController
@RequestMapping("/api/v1/resource/coverage")
public class CoverageController {

    private static final RoleCode[] READERS = {RoleCode.MAJOR_LEADER, RoleCode.TEACHER};

    private final CoverageService service;

    public CoverageController(CoverageService service) {
        this.service = service;
    }

    /**
     * 覆盖率。
     *
     * @param courseId 课程；空 = 全部课程（全局覆盖率）
     */
    @GetMapping
    public ApiResponse<CoverageVO> coverage(AuthContext auth,
                                            @RequestParam(value = "courseId", required = false) Long courseId) {
        auth.requireAnyRole(READERS);
        CoverageCalculator.CoverageReport report = courseId == null
                ? service.coverage()
                : service.coverage(courseId);

        List<CoverageVO.Uncovered> uncovered = new ArrayList<>(report.uncovered().size());
        for (CoverageCalculator.CoverageReport.UncoveredPoint point : report.uncovered()) {
            uncovered.add(new CoverageVO.Uncovered(point.kpCode(), point.kpName()));
        }
        return ApiResponse.ok(new CoverageVO(report.covered(), report.total(), report.rate(),
                unlinkedCount(courseId), uncovered, report.reason()));
    }

    /**
     * 未关联标签的技能点数（DC-10：这类技能点**不进分母**，但要单列）。
     *
     * <p>本层现算而不是让计算器返回：「未关联」是领域事实（{@code isTagged()}），
     * 与覆盖率口径无关；塞进 `CoverageReport` 会让计算器多背一个不参与比例的量，
     * 下一个读它的人会以为它进了分母。
     */
    private int unlinkedCount(Long courseId) {
        List<KnowledgePoint> points = courseId == null
                ? service.allPoints()
                : service.pointsOf(courseId);
        int count = 0;
        for (KnowledgePoint point : points) {
            if (!point.isTagged()) {
                count++;
            }
        }
        return count;
    }
}
