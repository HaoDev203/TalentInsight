package com.njuit.ti.governance.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.Track;
import com.njuit.ti.governance.domain.Enterprise;
import com.njuit.ti.governance.domain.repository.EnterpriseRepository;
import com.njuit.ti.governance.infra.mapper.EnterpriseMapper;
import com.njuit.ti.governance.infra.po.EnterprisePO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * {@link EnterpriseRepository} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p><b>{@code track} 的 NULL 语义不能丢</b>：NULL = 未判定，与「其他」严格区分（db-design §8.3 第 17 行）。
 * 因此 {@code findPendingTrack} 只查 {@code track IS NULL}，而映射回领域对象时
 * 允许 track 为 null——补齐成「其他」会让 MET-04 的目标企业占比分子虚高。
 */
@Profile("!test")
@Repository
public class EnterpriseRepositoryImpl implements EnterpriseRepository {

    private static final Logger log = LoggerFactory.getLogger(EnterpriseRepositoryImpl.class);

    private final EnterpriseMapper mapper;

    public EnterpriseRepositoryImpl(EnterpriseMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Enterprise> findById(long enterpriseId) {
        return Optional.ofNullable(mapper.selectById(enterpriseId)).map(EnterpriseRepositoryImpl::toDomain);
    }

    @Override
    public List<Enterprise> findPendingTrack(int limit) {
        return mapper.selectList(Wrappers.<EnterprisePO>query()
                        .isNull("track").orderByAsc("id").last("LIMIT " + Math.max(1, limit)))
                .stream().map(EnterpriseRepositoryImpl::toDomain).toList();
    }

    @Override
    public boolean updateTrack(long enterpriseId, Track track, String reason) {
        // 判定依据（reason）没有对应列：T-04 的落点只有 ent_enterprise.track（DB 零变更，人类裁决）。
        // 留痕暂落应用日志，便于事后核对「为什么判成这一类」；若要进库，需走 DB-ADD 流程加列。
        log.info("企业赛道判定 enterpriseId={} track={} reason={}", enterpriseId,
                track == null ? null : track.code(), reason);
        int affected = mapper.update(null, Wrappers.<EnterprisePO>update()
                .set("track", track == null ? null : track.code())
                .eq("id", enterpriseId));
        return affected > 0;
    }

    private static Enterprise toDomain(EnterprisePO po) {
        // Province.of 对非四地取值直接抛 IllegalArgumentException（本就该拒，不是 Optional）
        Province province = Province.of(po.province);
        SourceChannel channel = SourceChannel.of(po.sourceChannel)
                .orElseThrow(() -> new IllegalStateException("ent_enterprise.source_channel 取值非法：" + po.sourceChannel));
        Track track = po.track == null ? null : Track.of(po.track);
        if (po.track != null && track == null) {
            throw new IllegalStateException("ent_enterprise.track 取值非法：" + po.track);
        }
        return new Enterprise(po.id, po.name, po.creditCode, province, po.city, track,
                po.firstSeenAt, channel);
    }
}
