/**
 * 三类质量检测器（缺失 / 重复 / 异常），各自独立、互不调用（tasks 3.2.4）。
 *
 * <p>依据：REQ-06、AC-07/AC-08/AC-09、plan 5.1。三者判定对象不同——缺失看字段是否为空、
 * 重复看来源键是否撞车、异常看配置的规则是否命中——合成一条 {@code if} 长链会让任一条口径
 * 变动都波及另外两条，而它们的验收条件互不相关。编排与落库由
 * {@code application.QualityDetectService} 负责。
 */
package com.njuit.ti.governance.domain.detect;
