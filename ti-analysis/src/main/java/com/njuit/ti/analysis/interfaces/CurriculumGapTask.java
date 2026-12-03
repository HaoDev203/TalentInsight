package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.CurriculumGapAnalyzer;
import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.common.task.AiTaskWork;

/**
 * 课程缺口分析的任务包装（tasks 4.4.14 判据；plan 5.3.1、D-38）。
 *
 * <p><b>为什么不把这段 lambda 写在控制器里。</b>4.4.14 的判据原文是「控制器内不出现
 * {@code analyzer.analyze} 直调，必须经任务包装」。写在控制器里字面上就违规，而更实际的问题是：
 * 提交路径上出现一次 {@code analyze(...)}，把它从 lambda 里挪出来就是同步调用，只差一次编辑，
 * 而 Fake 模型 3 毫秒返回，任何计时断言都发现不了。把「怎么算」挪到本类，
 * 控制器只剩「校验参数 → 交给线程池」两件事。
 *
 * <p><b>为什么放在 interfaces 而不是 application。</b>{@link AiTaskWork} 与进度上报是
 * 执行框架的概念，属接口层的关注点。放在 {@code CurriculumGapAnalyzer} 里会让应用服务
 * 反过来依赖线程池——将来换调度方式（换成 MQ、换成外部队列）要改的是分析算法。
 *
 * <p>进度只有一档：一次模型调用就是一个不可再分的步。分成「取需求 / 取供给 / 调模型」三段
 * 会让页面显示 33%/66%，但那三段耗时差一个数量级，进度条反而更不可信。
 */
final class CurriculumGapTask {

    private CurriculumGapTask() {
    }

    static AiTaskWork of(CurriculumGapAnalyzer analyzer, MetricFilter filter, int limit) {
        return progress -> {
            progress.total(1);
            CurriculumGapResult result = analyzer.analyze(filter, limit);
            progress.advance(true);
            return result;
        };
    }
}
