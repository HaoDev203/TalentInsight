package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.gap.SupplySnapshot;
import com.njuit.ti.analysis.domain.repository.MetricFilter;

/**
 * 课程侧供给的只读取数端口（tasks 3.11.2；REQ-27、AC-33）。
 *
 * <p>数据源是跨服务只读视图 {@code v_course_skill_coverage}（`ti_analysis` 只授 SELECT，
 * db-design §6.4）。**本端口只有读方法，没有任何写方法**——缺口结论是派生值（DC-08），
 * 课程表的写权限属 {@code ti_resource}，analysis 侧一个字节都不写。
 *
 * <p><b>为什么单独建端口而不是塞进 {@code MetricQueryRepository}：</b>后者读的是岗位侧聚合视图
 * （{@code v_post_for_analysis} 系），课程体系是另一个域、另一条消费目的；混进去会让分析账号
 * 经指标端口顺带读到课程结构。端口一分为二后，权限边界与接口签名对齐。
 *
 * <p><b>真实实现归 Phase 5：</b>{@code ti-analysis} 当前未引入 MyBatis-Plus 依赖，且
 * {@code v_course_skill_coverage} 随 {@code V3} 段建（1.3.11，M3 验收后执行）。
 * 故 Phase 3 由测试替身实现本端口，{@code infra/mapper/CourseCoverageReaderImpl} 落地时
 * 与 Phase 5 的其余 Mapper 一批接入（与 P-49 / 3.8-A 同一处理）。
 */
public interface CourseCoverageReader {

    /**
     * 读取本校课程技能覆盖。
     *
     * @param filter 筛选条件；当前视图不分区域与时间（课程体系是全校口径），
     *               入参保留是为将来「按专业/年级限定课程范围」时不必改签名
     * @return 课程 + 已覆盖标签 + 数据版本；无课程时返回两个空列表（调用方据此判「依据不足」）
     */
    SupplySnapshot load(MetricFilter filter);
}
