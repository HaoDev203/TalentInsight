package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.application.ApiIngestService;
import com.njuit.ti.collection.application.PostPersistService;
import com.njuit.ti.collection.interfaces.dto.IngestRequest;
import com.njuit.ti.collection.interfaces.dto.IngestResponse;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.InternalHeaders;
import com.njuit.ti.common.security.ServiceTokenGuard;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 接口接入（tasks 4.2.4；SCN-01、REQ-01、AC-03）。
 *
 * <p><b>路径带冒号（{@code /posts:ingest}）是刻意的</b>：这是对 {@code posts} 集合的一个**动作**
 * （让外部采集适配器推一批记录进来），不是对集合的增删改查；与 {@code POST /posts}
 * （人工补录单条）并列而不混淆。plan 6.2 的关键接口清单没有这一条（已登记 P-59），
 * 故只作服务间端点：网关不转发，调用方持服务间令牌。
 *
 * <p><b>本类不碰校验与写入</b>：{@link ApiIngestService} 复用与模板导入同一个
 * {@code RowValidator} 与同一个 {@code PostPersistService}，两条入口不得有第二套口径
 * （3.1.11 的判据是「同一脏数据经两条入口产生逐字相同的拒收原因」）。
 */
@RestController
@RequestMapping("/api/v1/collection")
public class IngestController {

    private final ApiIngestService ingestService;
    private final String serviceToken;

    public IngestController(ApiIngestService ingestService,
                            @Value("${" + InternalHeaders.SERVICE_TOKEN_PROPERTY + ":}") String serviceToken) {
        this.ingestService = ingestService;
        this.serviceToken = serviceToken;
    }

    @PostMapping("/posts:ingest")
    public ApiResponse<IngestResponse> ingest(
            @RequestHeader(value = InternalHeaders.SERVICE_TOKEN, required = false) String token,
            @RequestBody(required = false) IngestRequest request) {
        ServiceTokenGuard.verify(serviceToken, token);
        if (request == null || request.taskId() <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "接口接入必须指明导入任务");
        }
        List<ApiIngestService.ApiRecord> records = new ArrayList<>(request.records().size());
        for (IngestRequest.Record record : request.records()) {
            if (record == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "记录批次含空条目");
            }
            records.add(new ApiIngestService.ApiRecord(
                    record.rowNo(), record.jobTitleId(), record.values()));
        }
        PostPersistService.PersistSummary summary = ingestService.ingest(request.taskId(), records);
        return ApiResponse.ok(new IngestResponse(summary.successRows(), summary.failedRows()));
    }
}
