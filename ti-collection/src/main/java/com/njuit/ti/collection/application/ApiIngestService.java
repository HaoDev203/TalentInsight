package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 接口接入服务（tasks 3.1.12；SCN-01、REQ-01、AC-03、plan 5.1）。
 *
 * <p><b>不另建写入路径。</b>接口接入只做两件事：把外部记录整理成「系统列 → 文本」，
 * 然后交给与模板导入完全相同的 {@link RowValidator} 与 {@link PostPersistService}。
 * 若这里再写一套校验或一套 INSERT，两边迟早分叉——第一条分叉的表现是
 * 「同一条数据从接口进能过、从模板进被拒」，而事后根本说不清哪边才对。
 *
 * <p><b>来源三要素同样必填。</b>接口接入最容易漏的是 `collectTime`：外部系统通常只给
 * 发布时间，采集时间是本系统拉取的那一刻。缺失即拒收（BI-01），不在这里补 {@code now()}——
 * 补了就把「不知道什么时候采的」变成「假装刚采过」，溯源链当场断掉。
 *
 * <p>对应 tasks 3.1.12。
 */
@Service
public final class ApiIngestService {

    private final RowValidator rowValidator;
    private final PostPersistService postPersistService;

    public ApiIngestService(RowValidator rowValidator, PostPersistService postPersistService) {
        this.rowValidator = requireArg(rowValidator, "逐行校验器不能为空");
        this.postPersistService = requireArg(postPersistService, "入库服务不能为空");
    }

    /**
     * 接收一批接口记录：校验 → 入库 → 逐行留痕。
     *
     * @throws BusinessException 40001 入参为 null；40401/40901 由 {@link PostPersistService} 抛出
     */
    public PostPersistService.PersistSummary ingest(long taskId, List<ApiRecord> records) {
        if (records == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "接口记录不能为空");
        }
        if (records.isEmpty()) {
            return postPersistService.persist(taskId, List.of());
        }

        List<RowValidator.Row> rows = new ArrayList<>(records.size());
        for (ApiRecord record : records) {
            if (record == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "接口记录里含空条目");
            }
            rows.add(new RowValidator.Row(record.rowNo(), record.values()));
        }

        List<RowValidator.RowVerdict> verdicts = rowValidator.validate(rows);
        List<PostPersistService.PendingRow> pending = new ArrayList<>(verdicts.size());
        for (int i = 0; i < verdicts.size(); i++) {
            RowValidator.RowVerdict verdict = verdicts.get(i);
            ApiRecord record = records.get(i);
            if (!verdict.accepted()) {
                pending.add(PostPersistService.PendingRow.rejected(
                        verdict.rowNo(), verdict.errorField(), verdict.errorMessage()));
                continue;
            }
            JobPost post = JobPostFactory.assemble(record.jobTitleId(),
                    SourceChannel.API_INTEGRATION, record.values());
            pending.add(PostPersistService.PendingRow.of(verdict.rowNo(), post));
        }

        return postPersistService.persist(taskId, pending);
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 一条接口记录。
     *
     * @param rowNo      批内序号，从 1 起（落 `imp_row_result.row_no`）
     * @param jobTitleId 已存在的企业职位 id（采集侧不建职位，见 P-42）
     * @param values     系统列名 → 文本；`sourceChannel` 若填写也会被服务改为「接口接入」，
     *                   与手工补录同理——渠道描述的是「这条数据从哪条通道进来」，不该由调用方自报
     */
    public record ApiRecord(int rowNo, long jobTitleId, Map<String, String> values) {
    }
}
