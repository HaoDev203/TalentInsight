package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.Track;
import com.njuit.ti.governance.domain.Enterprise;

import java.util.List;
import java.util.Optional;

/**
 * 企业仓储端口（`ent_enterprise` 聚合根；REQ-41、D-35 的企业级对应项）。
 *
 * <p>三个方法只服务一处调用点：tasks 3.4.16 `EnterpriseTrackJudgeService` ——
 * 取「赛道尚未判定」的企业、读已有值以免重复判定、回写判定结果。
 *
 * <p>**没有「写入其他赛道」的宽松重载**：`track` 为空表示未判定，接口只允许写入
 * {@link Track} 的五个取值之一；判不出时调用方**不调用本方法**，保持 NULL。
 * 若提供 `updateTrack(id, null)`，调用方很容易把「判不出」当成「清空」写进去，
 * 而这两件事在统计上完全不同（未判定不进分母，见 db-design §8.3 第 17 行）。
 *
 * <p>唯一键 `uk_ent_name_norm (name_norm, is_deleted)`、`uk_ent_credit (credit_code, is_deleted)`：
 * 本端口不写新企业（企业行由采集侧建），故只在实现侧保证「按 id 定位唯一」。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface EnterpriseRepository {

    /**
     * 按 id 取企业。
     *
     * <p>调用方：tasks 3.4.16（判定前确认是否已有赛道，已有值不重判）。
     */
    Optional<Enterprise> findById(long enterpriseId);

    /**
     * 取赛道未判定的企业批（`track IS NULL`）。
     *
     * <p>调用方：tasks 3.4.16 `EnterpriseTrackJudgeService`。
     */
    List<Enterprise> findPendingTrack(int limit);

    /**
     * 回写赛道与判定依据。
     *
     * <p>调用方：tasks 3.4.16。
     *
     * @param track  五类赛道之一，**不得为 null**（判不出就不要调本方法）
     * @param reason 判定依据，供追溯
     * @return true = 该企业仍处未判定状态并写入成功；false = 已有值（幂等，不覆盖）
     * @throws IllegalArgumentException track 为空——那是把「判不出」写成了「清空」
     */
    boolean updateTrack(long enterpriseId, Track track, String reason);
}
