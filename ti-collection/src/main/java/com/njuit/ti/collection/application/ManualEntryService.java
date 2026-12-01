package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.JobPostRepository;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 手工补录服务（tasks 3.1.10；SCN-01、REQ-04、AC-05）。
 *
 * <p><b>来源渠道强制为「手工补录」。</b>spec :274 原文「手工补录的数据来源标记为
 * 「手工补录」，同样须填原始出处」——所以即便调用方在入参里写了「招聘平台公开信息」，
 * 这里也改写为本渠道。否则统计侧无法回答「这条是采来的还是人补的」，
 * 而 AC-05 的验收原句正是「来源标记为手工补录」。
 *
 * <p><b>先校验、后入库。</b>校验不过直接抛 40001，一行都不落库——若先存后判，
 * 补录失败会在 `job_post` 留下缺出处的行，而这类行正是 DC-01 要拦的。
 *
 * <p><b>校验复用 {@link RowValidator}。</b>不另写一套来源校验：两份口径必然出现
 * 「导入拒收、补录放行」，而放行的恰好是最该拦的那条。
 *
 * <p><b>入参 map 只读。</b>渠道要覆盖，但覆盖必须落在副本上：直接改写调用方的 map
 * 会让上游读到凭空多出的 `sourceChannel`；而上游若传的是 `Map.of(...)` 这类不可变集合，
 * 改写当场抛 `UnsupportedOperationException`——补录失败就成了 500 而不是 40001。
 *
 * <p>已知边界：`job_title_id` 由调用方给出（`job_title` 归 governance 写，
 * plan 4.1 权限表），本服务不建企业职位（缺口 P-42）。
 *
 * <p>对应 tasks 3.1.10。
 */
@Service
public final class ManualEntryService {

    private final RowValidator rowValidator;
    private final JobPostRepository jobPostRepository;

    public ManualEntryService(RowValidator rowValidator, JobPostRepository jobPostRepository) {
        this.rowValidator = requireArg(rowValidator, "逐行校验器不能为空");
        this.jobPostRepository = requireArg(jobPostRepository, "发布帖仓储不能为空");
    }

    /**
     * 补录一条。
     *
     * @throws BusinessException 40001 校验不通过（含缺原始出处）
     */
    public JobPost record(Entry entry) {
        if (entry == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "补录内容不能为空");
        }
        Map<String, String> values = new HashMap<>(entry.values() == null ? Map.of() : entry.values());
        // 渠道由服务端决定：spec :274 要求来源标记为「手工补录」
        values.put("sourceChannel", SourceChannel.MANUAL_ENTRY.code());

        List<RowValidator.RowVerdict> verdicts = rowValidator.validate(
                List.of(new RowValidator.Row(1, values)));
        RowValidator.RowVerdict verdict = verdicts.get(0);
        if (!verdict.accepted()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, verdict.errorMessage());
        }

        JobPost post = JobPostFactory.assemble(entry.jobTitleId(), SourceChannel.MANUAL_ENTRY, values);
        return jobPostRepository.save(post);
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 补录入参。
     *
     * @param jobTitleId 已存在的企业职位 id（采集侧不建职位，见 P-42）
     * @param values     系统列名 → 单元格文本；**入参只读**，服务内复制后覆盖 `sourceChannel`
     */
    public record Entry(long jobTitleId, Map<String, String> values, long createdBy) {
    }
}
