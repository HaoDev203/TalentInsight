package com.njuit.ti.governance.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.NormalizeMode;
import com.njuit.ti.governance.domain.JobTitle;
import com.njuit.ti.governance.domain.repository.JobTitleRepository;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.infra.mapper.JobTitleMapper;
import com.njuit.ti.governance.infra.po.JobTitlePO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * {@link JobTitleRepository} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p><b>归一只认「未归一」的行</b>：{@code confirmNormalization} 的 WHERE 带
 * {@code std_position_id IS NULL}。两个人同时点确认时，后者影响 0 行并返回 false，
 * 而不是把前者的判定悄悄覆盖——归一结果要能解释「是谁什么时候改的」（BI-04）。
 *
 * <p>{@code raw_name} 永不进 UPDATE：附录 B.3 要求原样保留，改了就没有「归一前」可比对。
 */
@Profile("!test")
@Repository
public class JobTitleRepositoryImpl implements JobTitleRepository {

    private final JobTitleMapper mapper;

    public JobTitleRepositoryImpl(JobTitleMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PageSlice<JobTitle> findPendingNormalize(String keyword, int offset, int limit) {
        var query = Wrappers.<JobTitlePO>query().isNull("std_position_id");
        if (keyword != null && !keyword.isBlank()) {
            query.like("raw_name", keyword.trim());
        }
        long total = mapper.selectCount(query);
        if (total == 0) {
            return PageSlice.empty();
        }
        List<JobTitle> items = mapper.selectList(query.orderByAsc("id")
                        .last("LIMIT " + Math.max(1, limit) + " OFFSET " + Math.max(0, offset)))
                .stream().map(JobTitleRepositoryImpl::toDomain).toList();
        return new PageSlice<>(items, total);
    }

    @Override
    public Optional<JobTitle> findById(long titleId) {
        return Optional.ofNullable(mapper.selectById(titleId)).map(JobTitleRepositoryImpl::toDomain);
    }

    @Override
    public boolean confirmNormalization(long titleId, long stdPositionId, NormalizeMode mode,
                                        long operatorId, LocalDateTime at) {
        int affected = mapper.update(null, Wrappers.<JobTitlePO>update()
                .set("std_position_id", stdPositionId)
                .set("normalize_mode", mode == null ? null : mode.code())
                .set("normalized_by", operatorId)
                .set("normalized_at", at)
                .eq("id", titleId)
                .isNull("std_position_id"));
        return affected > 0;
    }

    private static JobTitle toDomain(JobTitlePO po) {
        JobTitle title = new JobTitle(po.id, po.rawName, po.enterpriseId);
        if (po.stdPositionId != null) {
            // 归一留痕三列同空同非空（ck_jt_13），故非空时三者必然齐全；
            // 走领域方法重放而不是直接赋字段，保证读回来的对象也满足这条不变量。
            NormalizeMode mode = NormalizeMode.of(po.normalizeMode)
                    .orElseThrow(() -> new IllegalStateException("job_title.normalize_mode 取值非法：" + po.normalizeMode));
            title.normalizeTo(po.stdPositionId, mode, po.normalizedBy, po.normalizedAt);
        }
        return title;
    }
}
