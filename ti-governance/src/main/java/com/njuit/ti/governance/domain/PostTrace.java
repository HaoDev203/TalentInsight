package com.njuit.ti.governance.domain;

import java.util.List;

/**
 * 一条发布帖的完整溯源链（AC-12；tasks 4.3.3、P-60 ①）。
 *
 * <p>三段回答三个问题：
 * <ul>
 *   <li>{@link #post()} ——「它从哪来」：渠道、采集时间、原始出处（{@link PostRecord.Provenance}）；</li>
 *   <li>{@link #snapshots()} ——「它采过几次」：采集快照，**本期只有当前一版**；</li>
 *   <li>{@link #fixes()} ——「谁改过哪里」：该帖在台账上的全部前后对照，含已结案与未结案的。</li>
 * </ul>
 *
 * <p><b>为什么 `snapshots` 不装作有多版。</b>`job_post_history` 已在 db-design 的表收敛中被裁撤
 * （DB-CUT 系列），`job_post` 只保留 `snapshot_version` 一个计数列与最新一版的值。要给出
 * 「历史每一版」就必须新建表——那是 DDL 变更，须走 DB-ADD 流程。故这里如实给一条当前快照，
 * 让页面显示「当前第 N 版」，而不是用同一条数据复制三次假装历史。
 *
 * <p><b>与 {@link DqTrace} 的分工。</b>那边以**台账条目**为起点（这条问题出自哪条采集记录），
 * 供台账行内展开；本类以**发布帖**为起点（这条记录被改过什么），供帖子视角的时间线。
 * 两条路线读的是同一批表，但主键不同，不能互相顶替（P-60 ① 的裁决）。
 *
 * @param post  发布帖只读投影，必非空
 * @param fixes 该帖在台账上的问题，按检出顺序；无问题时为空列表（不是 null）
 */
public record PostTrace(PostRecord post, List<DqIssue> fixes) {

    public PostTrace {
        if (post == null) {
            throw new IllegalArgumentException("发布帖不能为空（溯源没有起点）");
        }
        fixes = fixes == null ? List.of() : List.copyOf(fixes);
    }

    /** 溯源三要素（AC-12）：渠道 → 采集时间 → 原始出处。 */
    public PostRecord.Provenance provenance() {
        return post.provenance();
    }

    /** 被修复过的字段数（`after_value` 有值的那些问题）。重复问题没有 `after_value`，不计入。 */
    public long fixedFieldCount() {
        return fixes.stream().filter(issue -> issue.afterValue() != null).count();
    }
}
