package com.njuit.ti.resource.application;

import com.njuit.ti.resource.domain.CoverageCalculator;
import com.njuit.ti.resource.domain.repository.KnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.ProjectCaseRepository;

import java.util.Objects;

/**
 * 知识技能点覆盖率查询（tasks 3.6.8；SCN-06、REQ-24、AC-61、D-32）。
 *
 * <p>本类**不写任何统计口径**：分子/分母/不可计算原因全在 2.4.14 的
 * {@link CoverageCalculator}。服务只负责把仓储里的已维护技能点与案例交给计算器，
 * 这样看板、报表与覆盖率接口不会有三个略有差别的 98.3%。
 */
public final class CoverageService {

    private final KnowledgePointRepository points;
    private final ProjectCaseRepository cases;
    private final CoverageCalculator calculator;

    public CoverageService(KnowledgePointRepository points, ProjectCaseRepository cases) {
        this(points, cases, new CoverageCalculator());
    }

    public CoverageService(KnowledgePointRepository points, ProjectCaseRepository cases,
                           CoverageCalculator calculator) {
        this.points = Objects.requireNonNull(points, "技能点仓储不能为空");
        this.cases = Objects.requireNonNull(cases, "案例仓储不能为空");
        this.calculator = Objects.requireNonNull(calculator, "覆盖率计算器不能为空");
    }

    public CoverageCalculator.CoverageReport coverage() {
        return calculator.calculate(points.findAll(), cases.findAll());
    }
}
