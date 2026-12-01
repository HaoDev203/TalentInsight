package com.njuit.ti.report.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.application.ReportGenerateService;
import com.njuit.ti.report.application.ReportQueryService;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.port.ReportExporter;
import com.njuit.ti.report.interfaces.dto.ReportDetailVO;
import com.njuit.ti.report.interfaces.dto.ReportGenerateRequest;
import com.njuit.ti.report.interfaces.dto.ReportGenerateVO;
import com.njuit.ti.report.interfaces.dto.ReportSnapshotVO;
import com.njuit.ti.report.interfaces.dto.ReportVO;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * 年度报告接口（tasks 4.6.2；SCN-08、REQ-30/31/32、AC-37/38/39、plan 5.5、6.2）。
 *
 * <p><b>路径参数是年度，不是行 id。</b>plan 6.2 原写 `{id}`，但「一年一份」（D-17）的稳定标识就是
 * 年度（`UK-31`），仓储也只有 `findByYear`——为它另造一个对外 id，等于给「同一个资源两个标识」，
 * 而两者永远一一对应。人类裁决 2026-12-01：`{id}` 按「资源标识」读作年度。
 *
 * <p><b>生成是「受理」语义。</b>plan 5.5 的异步投递（RocketMQ）归 Phase 5；本期同步完成快照固化，
 * 响应给受理号 + 状态，**不返回文件内容**。判据「异步」的落点是「接口不阻塞在文件渲染上、也不把
 * 报告内容塞进 JSON」，而不是自己起一个线程池——没有 MQ 就先造一个线程池，Phase 5 接入时会剩两套
 * 调度。
 *
 * <p><b>下载走流式。</b>{@link FileSystemResource} 由 `ResourceHttpMessageConverter` 逐块拷到
 * 输出流，全程没有 `byte[]` 中间态（4.6.2 判据）。响应不是 `ApiResponse` 信封——文件流里套一层
 * JSON 只会让浏览器无法保存。
 *
 * <p>权限按 spec 4.4「年度报告生成」「报告与数据导出」两行：专业负责人 ○、数据分析员 ●，
 * 其余四角色皆 —。「需复核」是流程要求，接口层没有复核入参（细则 OI-06 未定），故不自行加一道闸。
 */
@RestController
@RequestMapping("/api/v1/report")
public class ReportController {

    /** spec 4.4 两行对齐后并集一致：负责人 ○、数据分析员 ●，其余 —。 */
    private static final RoleCode[] ALLOWED = {RoleCode.MAJOR_LEADER, RoleCode.DATA_ANALYST};

    private final ReportGenerateService generateService;
    private final ReportQueryService queryService;

    public ReportController(ReportGenerateService generateService, ReportQueryService queryService) {
        this.generateService = generateService;
        this.queryService = queryService;
    }

    /**
     * 生成年度报告；返回体键名按 plan 6.2 原文 `{reportId, status}`。
     *
     * <p>`formats` 本期只做合法性校验、不裁剪：三格式同源于一份快照，一次生成就三份齐备；
     * 报文里给一个不存在的格式必须拒（静默忽略会让调用方以为「只要 docx」生效了）。
     */
    @PostMapping("/generate")
    public ApiResponse<ReportGenerateVO> generate(AuthContext auth,
                                                 @Valid @RequestBody(required = false) ReportGenerateRequest request) {
        auth.requireAnyRole(ALLOWED);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请求体必填：reportYear、formats");
        }
        if (request.reportYear() <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "报告年度必须为正整数：%s", request.reportYear());
        }
        validateFormats(request.formats());
        ReportGenerateService.GenerateResult result = generateService.generate(request.reportYear(), auth.userId());
        return ApiResponse.ok(new ReportGenerateVO(result.taskId(), result.reportYear(),
                result.reportVersion(), result.status().code()));
    }

    /** 报告元数据与数据范围快照（plan 6.2 的 `{meta, snapshot}`）。 */
    @GetMapping("/{reportYear}")
    public ApiResponse<ReportDetailVO> detail(AuthContext auth, @PathVariable int reportYear) {
        auth.requireAnyRole(ALLOWED);
        AnnualReport report = queryService.findByYear(reportYear);
        return ApiResponse.ok(new ReportDetailVO(ReportVO.of(report), ReportSnapshotVO.of(report.snapshot())));
    }

    /**
     * 下载（pdf / docx / xlsx）。
     *
     * <p>`format` 必填且必须可识别：猜一个默认格式意味着用户点了「下载 PDF」却拿到 docx，
     * 而文件名后缀还告诉他没错。格式未知同样 40001（不是 404：格式是入参，不是缺失的资源）。
     *
     * <p>文件不存在走 **40401**（plan 6.2 给该端点的唯一错误码就是 `404`）：Phase 5 的导出器
     * 落盘后才可能读到文件，读到不到就是「这份报告的文件没有」。
     */
    @GetMapping("/{reportYear}/download")
    public ResponseEntity<Resource> download(AuthContext auth,
                                             @PathVariable int reportYear,
                                             @RequestParam(value = "format", required = false) String format) {
        auth.requireAnyRole(ALLOWED);
        ReportExporter.Format target = parseFormat(format);
        AnnualReport report = queryService.findByYear(reportYear);
        ReportExporter.ExportResult exported = queryService.export(reportYear, target);
        Path file = Path.of(exported.location());
        if (!Files.isReadable(file)) {
            throw new BusinessException(ErrorCode.NOT_FOUND,
                    "报告文件不存在：%s（%s）", reportYear, target.name().toLowerCase(Locale.ROOT));
        }
        String fileName = report.title() + "." + target.name().toLowerCase(Locale.ROOT);
        return ResponseEntity.ok()
                .contentType(mediaTypeOf(target))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(fileName, StandardCharsets.UTF_8).build().toString())
                .body(new FileSystemResource(file));
    }

    /**
     * 三格式 → MIME。
     *
     * <p>必须写全三个真 MIME，不能用 `application/octet-stream` 糊过去：Office 与浏览器都按 MIME
     * 决定是「打开」还是「下载成未知文件」，前者对 docx/xlsx 是默认行为，后者会让用户双击打不开。
     */
    private static MediaType mediaTypeOf(ReportExporter.Format format) {
        return switch (format) {
            case DOCX -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            case XLSX -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case PDF -> MediaType.APPLICATION_PDF;
        };
    }

    private static ReportExporter.Format parseFormat(String format) {
        if (format == null || format.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "format 必填（docx/pdf/xlsx）");
        }
        String normalized = format.trim().toUpperCase(Locale.ROOT);
        for (ReportExporter.Format candidate : ReportExporter.Format.values()) {
            if (candidate.name().equals(normalized)) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.PARAM_INVALID,
                "未知导出格式：%s（可选 docx/pdf/xlsx）", format);
    }

    private static void validateFormats(List<String> formats) {
        if (formats == null || formats.isEmpty()) {
            return;
        }
        for (String format : formats) {
            parseFormat(format);
        }
    }
}
