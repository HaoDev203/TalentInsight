package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.governance.domain.StandardPosition;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 标准岗位仓储端口（`std_position` 聚合根；D-35 的三态落在这张表上）。
 *
 * <p>三个方法对应两处调用点：3.2.2 确认归一时校验目标岗位可用；3.4.12
 * `AiCollabJudgeService` 按「只判未判定的」取批、再回写判定结果。
 *
 * <p>**`updateAiRelated` 允许 `aiRelated` 为 null**，这不是签名没设计好，而是 D-35 的
 * 三态要求：置信度低于 0.70、模型不可用、人工未复核三种情况都要**保持 NULL 并转人工**，
 * 同时把判定依据与置信度留下。若方法只收 `boolean`，调用方只能「不写」——
 * 那就连依据也一起丢了，判不出与没判过在台账上无法区分。
 *
 * <p>同理，端口**不提供** `updateTrack` 语义的「未判定 → 其他」捷径：赛道判定判不出时
 * 保持 NULL，写「其他」会把「未判定」混进五类分布（spec 4.1、db-design §8.3 第 17 行）。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface StandardPositionRepository {

    /**
     * 按 id 取聚合。
     *
     * <p>调用方：tasks 3.2.2（确认前校验目标岗位存在且可排行）。
     */
    Optional<StandardPosition> findById(long positionId);

    /**
     * 取待 AI 协同判定的岗位批（`is_ai_related IS NULL`，且已有可判定的代表 JD 由实现侧过滤）。
     *
     * <p>调用方：tasks 3.4.12 `AiCollabJudgeService`。
     */
    List<StandardPosition> findPendingAiJudge(int limit);

    /**
     * 回写 AI 协同判定结果与留痕（只 UPDATE 本表）。
     *
     * <p>调用方：tasks 3.4.12。
     *
     * @param aiRelated  1 / 0 / **null**（null = 留待人工，不得用 0 代填）
     * @param basis      判定依据，null 时由实现侧拒（留痕不可缺）
     * @param confidence 置信度，0~1；null 表示模型未给出
     * @return true = 该行仍处未判定状态并写入成功；false = 已有值（幂等，不覆盖）
     */
    boolean updateAiRelated(long positionId, Boolean aiRelated, String basis, BigDecimal confidence);
}
