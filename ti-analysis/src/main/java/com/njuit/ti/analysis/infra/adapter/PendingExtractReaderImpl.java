package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.port.PendingExtractReader;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import com.njuit.ti.common.enums.SkillExtractState;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** 待抽取行读取（v_post_pending_extract）；实现留在 adapter，不放 mapper 包。 */
@Profile("!test")
@Repository
public class PendingExtractReaderImpl implements PendingExtractReader {

    private final AnalysisQueryMapper mapper;

    public PendingExtractReaderImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<ExtractRetryCandidate> nextBatch(int limit) {
        requirePositive(limit);
        return mapper.nextExtractBatch(limit).stream().map(this::toCandidate).toList();
    }

    @Override
    public List<ExtractRetryCandidate> dueForRetry(int limit, Instant now) {
        requirePositive(limit);
        if (now == null) {
            throw new IllegalArgumentException("补抽判定时刻不能为空");
        }
        LocalDateTime boundary = LocalDateTime.ofInstant(now, ZoneId.systemDefault());
        return mapper.dueExtractBatch(limit, boundary).stream().map(this::toCandidate).toList();
    }

    private ExtractRetryCandidate toCandidate(Map<String, Object> row) {
        long postId = SqlValues.num(row, "id");
        String stateCode = SqlValues.str(row, "skill_extract_state");
        SkillExtractState state = SkillExtractState.of(stateCode).orElseThrow(() ->
                new IllegalStateException("v_post_pending_extract 出现未知抽取状态：" + stateCode));
        int retryCount = (int) SqlValues.num(row, "extract_retry_count");
        return new ExtractRetryCandidate(postId, "", SqlValues.str(row, "jd_text"), state, retryCount);
    }

    private static void requirePositive(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("抽取条数必须为正：" + limit);
        }
    }
}
