package com.njuit.ti.resource.application;

import com.njuit.ti.resource.domain.CoverageCalculator;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.domain.repository.KnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.ProjectCaseRepository;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 知识技能点覆盖率查询（tasks 3.6.8；SCN-06、REQ-24、AC-61、D-32）。
 *
 * <p>本类**不写任何统计口径**：分子/分母/不可计算原因全在 2.4.14 的
 * {@link CoverageCalculator}。服务只负责把仓储里的已维护技能点与案例交给计算器，
 * 这样看板、报表与覆盖率接口不会有三个略有差别的 98.3%。
 */
@Service
public final class CoverageService {

    private final KnowledgePointRepository points;
    private final ProjectCaseRepository cases;
    private final CoverageCalculator calculator;

    // 两个构造器：Spring 无法自行选择，故在「只有两个端口」的这个上显式标注——
    // 计算器是无依赖的纯函数对象，由本构造器自己 new，不占一个容器 bean。
    @Autowired
    public CoverageService(KnowledgePointRepository points, ProjectCaseRepository cases) {
        this(points, cases, new CoverageCalculator());
    }

    public CoverageService(KnowledgePointRepository points, ProjectCaseRepository cases,
                           CoverageCalculator calculator) {
        this.points = Objects.requireNonNull(points, "技能点仓储不能为空");
        this.cases = Objects.requireNonNull(cases, "案例仓储不能为空");
        this.calculator = Objects.requireNonNull(calculator, "覆盖率计算器不能为空");
    }

    /**
     * 全部已维护技能点（原样，未做任何过滤）。
     *
     * <p>供接口层统计「未关联标签」的数量：该计数**不进覆盖率分母**（DC-10），
     * 因此不能由 {@link CoverageCalculator} 返回——那会让人以为它参与了比例计算。
     */
    public List<KnowledgePoint> allPoints() {
        return points.findAll();
    }

    /** 某课程下的技能点（原样）；用途同上。 */
    public List<KnowledgePoint> pointsOf(long courseId) {
        return points.findByCourse(courseId);
    }

    public CoverageCalculator.CoverageReport coverage() {
        return calculator.calculate(points.findAll(), cases.findAll());
    }

    /**
     * 按课程统计覆盖率（plan 6.2 的 `courseId` 入参）。
     *
     * <p><b>分母只含该课程的技能点、分子只含挂了这些技能点的案例</b>，口径本身仍全在
     * {@link CoverageCalculator}，本方法只负责把范围收窄——若在这里另算一次「覆盖率」，
     * 同一个 98.3% 就会有两个算法。
     *
     * <p>「案例是否属于该课程」走 {@link ProjectCase#linkedToAny}，与跨课程检索共用同一句判定
     * （见该方法注释：两处各写一遍会让「检索查得到、覆盖率不算」）。
     */
    public CoverageCalculator.CoverageReport coverage(long courseId) {
        List<KnowledgePoint> scopedPoints = points.findByCourse(courseId);
        List<Long> pointIds = scopedPoints.stream().map(KnowledgePoint::id).toList();
        List<ProjectCase> scopedCases = cases.findAll().stream()
                .filter(projectCase -> projectCase.linkedToAny(pointIds))
                .toList();
        return calculator.calculate(scopedPoints, scopedCases);
    }
}
