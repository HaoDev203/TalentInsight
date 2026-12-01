package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.application.FieldMappingService;
import com.njuit.ti.collection.application.ImportTaskService;
import com.njuit.ti.collection.application.ImportUploadService;
import com.njuit.ti.collection.domain.FieldMapping;
import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.ImportRowResultRepository;
import com.njuit.ti.collection.interfaces.dto.FieldMappingRequest;
import com.njuit.ti.collection.interfaces.dto.ImportRowResultVO;
import com.njuit.ti.collection.interfaces.dto.ImportTaskCreateResponse;
import com.njuit.ti.collection.interfaces.dto.ImportTaskVO;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.common.web.PageQuery;
import com.njuit.ti.common.web.PageResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 导入任务接口（tasks 4.2.2；SCN-01、REQ-01/02、AC-01/AC-02、plan 6.2）。
 *
 * <p><b>只做校验与映射，不含业务判断</b>（plan 6.5）：受理在 {@link ImportUploadService}、
 * 状态推进在 {@link ImportTaskService}、必填闸门在 {@link FieldMappingService}。
 * 本类负责 HTTP 形状、身份入口、以及把领域枚举翻成契约里的中文码。
 *
 * <p><b>四个端点都要求「数据导入与批次受理」权限</b>（spec 4.4 矩阵：该行只有数据分析员为 ●，
 * 其余五角色为 —）。角色判定走 {@link AuthContext#requireAnyRole}，
 * 待 5.2 的 {@code @PreAuthorize} 接管后判据不变。
 */
@RestController
@RequestMapping("/api/v1/collection/import-tasks")
public class ImportTaskController {

    private final ImportTaskService taskService;
    private final ImportUploadService uploadService;
    private final FieldMappingService fieldMappingService;
    private final ImportRowResultRepository rowResults;

    public ImportTaskController(ImportTaskService taskService,
                                ImportUploadService uploadService,
                                FieldMappingService fieldMappingService,
                                ImportRowResultRepository rowResults) {
        this.taskService = taskService;
        this.uploadService = uploadService;
        this.fieldMappingService = fieldMappingService;
        this.rowResults = rowResults;
    }

    /**
     * 受理上传并立即返回（异步）。
     *
     * <p>{@code collectedAt} 只做格式校验：`imp_task` 没有 `collected_at` 列
     * （V1 的 DDL 只有 `started_at/finished_at`），采集时间最终落在每行的
     * `job_post.collect_time` 上，由解析阶段逐行取——Phase 4 还没有解析器，
     * 故此处既不落库也不假装落库（登记于 tasks §0.1 P-59）。
     */
    @PostMapping
    public ApiResponse<ImportTaskCreateResponse> create(
            AuthContext auth,
            @RequestParam("file") MultipartFile file,
            @RequestParam("sourceChannel") String sourceChannel,
            @RequestParam(value = "collectedAt", required = false) String collectedAt) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请上传导入文件");
        }
        SourceChannel channel = SourceChannel.of(sourceChannel)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "未知来源渠道：%s", sourceChannel));

        byte[] content;
        try {
            content = file.getBytes();
        } catch (java.io.IOException e) {
            // 读上传流失败属请求侧问题（连接中断），不是系统故障：显式转 40001 并保留原因
            throw new BusinessException(ErrorCode.PARAM_INVALID, "读取上传文件失败：" + e.getMessage());
        }
        ImportTask task = uploadService.accept(file.getOriginalFilename(), content, channel, auth.userId());
        // taskId 与后续 {id} 路径参数同一口径（自增主键的字符串形式）；task_no 是内部业务单号，不外露
        return ApiResponse.ok(new ImportTaskCreateResponse(String.valueOf(task.id()), task.state().code()));
    }

    /** 查任务状态与进度（前端 3s 轮询用）。 */
    @GetMapping("/{id}")
    public ApiResponse<ImportTaskVO> status(AuthContext auth, @PathVariable long id) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        return ApiResponse.ok(toVO(taskService.progress(id), id));
    }

    /**
     * 提交字段映射（人工确认项）。
     *
     * <p>`imp_field_map` 已裁撤（DB-CUT-02），映射不落库、只用于本次流程并推进状态；
     * 故本端点不返回映射本身，只返回推进后的任务状态。
     */
    @PutMapping("/{id}/field-map")
    public ApiResponse<ImportTaskVO> fieldMap(AuthContext auth, @PathVariable long id,
                                              @RequestBody(required = false) FieldMappingRequest request) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        if (request == null || request.mappings() == null || request.mappings().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请提交字段映射");
        }
        Map<String, String> view = new LinkedHashMap<>();
        for (FieldMappingRequest.Mapping mapping : request.mappings()) {
            if (mapping == null || mapping.targetField() == null || mapping.targetField().isBlank()) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "映射条目缺少目标字段");
            }
            String target = mapping.targetField().trim();
            if (view.put(target, mapping.sourceColumn()) != null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "同一目标字段被映射了两次：%s", target);
            }
        }
        // 必填集合以服务端配置为准（3.1.4 判据），故这里只装映射、必填集留空——服务内的闸门才作数
        FieldMapping mapping = new FieldMapping(Set.of());
        for (Map.Entry<String, String> entry : view.entrySet()) {
            try {
                mapping = mapping.withMapping(entry.getKey(), entry.getValue());
            } catch (IllegalArgumentException e) {
                // 一表头对两列等结构性冲突由领域拒，转成 40001 而不是 500
                throw new BusinessException(ErrorCode.PARAM_INVALID, e.getMessage());
            }
        }
        ImportTask advanced = fieldMappingService.confirm(id, mapping);
        return ApiResponse.ok(toVO(taskService.progress(advanced.id()), advanced.id()));
    }

    /**
     * 逐行结果（含成功行），支持按结果状态筛选与分页。
     *
     * <p>分页在服务内做内存切片：Phase 4 的端口只有 {@code findByTask}（取全量），
     * Phase 5 的 Mapper 会补 SQL 分页——此处不预先写一个没人用的「分页端口方法」。
     */
    @GetMapping("/{id}/rows")
    public ApiResponse<PageResult<ImportRowResultVO>> rows(
            AuthContext auth,
            @PathVariable long id,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "status", required = false) String status) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        PageQuery query = PageQuery.of(page, size);
        RowResult filter = status == null || status.isBlank() ? null : parseRowResult(status);

        List<ImportRowResultVO> all = new ArrayList<>();
        for (ImportRowResult row : rowResults.findByTask(id)) {
            if (filter != null && row.result() != filter) {
                continue;
            }
            all.add(new ImportRowResultVO(row.rowNo(), row.result().code(),
                    row.errorField(), row.errorMessage()));
        }
        int from = (int) Math.min(query.offset(), all.size());
        int to = Math.min(from + query.size(), all.size());
        return ApiResponse.ok(PageResult.of(all.subList(from, to), all.size(), query));
    }

    private static RowResult parseRowResult(String status) {
        for (RowResult value : RowResult.values()) {
            if (value.code().equals(status.trim())) {
                return value;
            }
        }
        throw new BusinessException(ErrorCode.PARAM_INVALID, "未知行结果状态：%s", status);
    }

    private static ImportTaskVO toVO(ImportTaskService.Progress progress, long taskId) {
        return new ImportTaskVO(
                taskId,
                progress.state().code(),
                progress.totalRows() == null ? 0 : progress.totalRows(),
                progress.successRows(),
                progress.failedRows(),
                (double) progress.percent(),
                progress.errorSummary());
    }
}
