package com.njuit.ti.governance.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.PositionCreatedSource;
import com.njuit.ti.common.enums.PositionStatus;
import com.njuit.ti.governance.domain.StandardPosition;
import com.njuit.ti.governance.domain.repository.StandardPositionRepository;
import com.njuit.ti.governance.infra.mapper.StandardPositionMapper;
import com.njuit.ti.governance.infra.po.StandardPositionPO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * {@link StandardPositionRepository} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p><b>{@code is_ai_related} 是三态列</b>（1/0/NULL，D-35）：写回时必须原样写 null，
 * 不得用 {@code 0} 代替——那会把「未判定」伪装成「否」，MET-03 的占比当场偏低。
 */
@Profile("!test")
@Repository
public class StandardPositionRepositoryImpl implements StandardPositionRepository {

    private static final Logger log = LoggerFactory.getLogger(StandardPositionRepositoryImpl.class);

    private final StandardPositionMapper mapper;

    public StandardPositionRepositoryImpl(StandardPositionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<StandardPosition> findById(long positionId) {
        return Optional.ofNullable(mapper.selectById(positionId))
                .map(StandardPositionRepositoryImpl::toDomain);
    }

    @Override
    public List<StandardPosition> findAllEnabled() {
        return mapper.selectList(Wrappers.<StandardPositionPO>query()
                        .eq("status", PositionStatus.ACTIVE.code())
                        .eq("is_deleted", 0)
                        .orderByAsc("category").orderByAsc("name"))
                .stream().map(StandardPositionRepositoryImpl::toDomain).toList();
    }

    @Override
    public List<StandardPosition> findPendingAiJudge(int limit) {
        return mapper.selectList(Wrappers.<StandardPositionPO>query()
                        .isNull("is_ai_related").orderByAsc("id").last("LIMIT " + Math.max(1, limit)))
                .stream().map(StandardPositionRepositoryImpl::toDomain).toList();
    }

    @Override
    public boolean updateAiRelated(long positionId, Boolean aiRelated, String basis, BigDecimal confidence) {
        // 判定依据与置信度在 std_position 上没有列（D-35 的落点只有 is_ai_related 三态）。
        // 与赛道判定同一处理：留痕落应用日志，进库需走 DB-ADD 流程。
        log.info("AI 协同判定 positionId={} aiRelated={} confidence={} basis={}",
                positionId, aiRelated, confidence, basis);
        Integer value = aiRelated == null ? null : (aiRelated ? 1 : 0);
        int affected = mapper.update(null, Wrappers.<StandardPositionPO>update()
                .set("is_ai_related", value)
                .eq("id", positionId));
        return affected > 0;
    }

    private static StandardPosition toDomain(StandardPositionPO po) {
        PositionCategory category = PositionCategory.of(po.category)
                .orElseThrow(() -> new IllegalStateException("std_position.category 取值非法：" + po.category));
        PositionStatus status = PositionStatus.of(po.status)
                .orElseThrow(() -> new IllegalStateException("std_position.status 取值非法：" + po.status));
        PositionCreatedSource source = PositionCreatedSource.of(po.createdSource)
                .orElseThrow(() -> new IllegalStateException("std_position.created_source 取值非法：" + po.createdSource));
        Boolean aiRelated = po.isAiRelated == null ? null : po.isAiRelated == 1;
        return new StandardPosition(po.id, po.name, category, aiRelated, status, source);
    }
}
