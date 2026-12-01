package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.governance.domain.CleaningRule;

import java.util.List;
import java.util.Optional;

/**
 * 清洗/检测规则仓储端口（`dq_rule`；REQ-06/07、AC-07/AC-10）。
 *
 * <p>两个用途对应两类调用方：按类型取启用规则（检测器执行时读）、按 id 取单条
 * （清洗执行时读，避免调用方把整条规则从界面回传——回传的 {@code action} 与库里不一致时，
 * 「改了哪里」就变成两次不同的操作）。
 *
 * <p><b>只取 `is_enabled = 1` 的规则。</b>停用是配置语义上唯一可能的含义，交给调用方过滤等于
 * 让每个调用方各判一次，漏判的那个就会把停用规则跑起来。
 *
 * <p>对应 tasks 2.5.1（端口登记）、3.2.4 / 3.2.6。
 */
public interface CleaningRuleRepository {

    /**
     * 取某一类型下**已启用**的规则，按 id 升序（同一条数据命中多条规则时的落库顺序可复现）。
     *
     * <p>调用方：tasks 3.2.4 `AbnormalDetector`（{@code ABNORMAL} 规则）。
     */
    List<CleaningRule> findEnabled(RuleType type);

    /**
     * 按 id 取一条规则，**不论是否启用**。
     *
     * <p>调用方：tasks 3.2.6 `CleaningRuleService`（先读库再判「是否停用」，而不是让调用方
     * 把启停状态回传进来）。停用由服务翻译成 40901，端口只负责如实取数。
     */
    Optional<CleaningRule> findById(long ruleId);
}
