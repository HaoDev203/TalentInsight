package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.application.ExtractStateWriteBackService;
import com.njuit.ti.collection.application.ManualEntryService;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.interfaces.dto.ExtractStateWriteBackRequest;
import com.njuit.ti.collection.interfaces.dto.ManualPostRequest;
import com.njuit.ti.collection.interfaces.dto.ManualPostResponse;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.security.InternalHeaders;
import com.njuit.ti.common.security.ServiceTokenGuard;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 发布帖接口（tasks 4.2.4；SCN-01/04、REQ-01/04、AC-05、plan 6.2）。
 *
 * <p>两个端点性质相反，故鉴权方式也不同：
 * <ul>
 *   <li>{@code POST /posts}：**人工补录**，数据分析员操作（spec 4.4 矩阵），走用户身份；</li>
 *   <li>{@code PUT /posts/skill-extract-status}：**内部回写**，由分析域调用（plan 6.2 的 E-02），
 *       走服务间令牌。前端角色令牌一律 40301——网关不路由只是第一道，
 *       直连 8101 也进不来才是真的关闭。</li>
 * </ul>
 *
 * <p>本类只做报文翻译：把 HTTP 字段组装成 {@link ManualEntryService.Entry} 的系统列 map，
 * 把中文状态码翻成枚举。渠道覆盖、必填闸门、状态置值都在应用层与聚合里。
 */
@RestController
@RequestMapping("/api/v1/collection/posts")
public class PostController {

    private final ManualEntryService manualEntryService;
    private final ExtractStateWriteBackService writeBackService;
    private final String serviceToken;

    public PostController(ManualEntryService manualEntryService,
                          ExtractStateWriteBackService writeBackService,
                          @Value("${" + InternalHeaders.SERVICE_TOKEN_PROPERTY + ":}") String serviceToken) {
        this.manualEntryService = manualEntryService;
        this.writeBackService = writeBackService;
        this.serviceToken = serviceToken;
    }

    /** 手工补录单条：来源渠道被服务端强制为「手工补录」，缺原始出处即 40001（AC-05）。 */
    @PostMapping
    public ApiResponse<ManualPostResponse> manualEntry(AuthContext auth,
                                                       @RequestBody(required = false) ManualPostRequest request) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "补录内容不能为空");
        }
        JobPost post = manualEntryService.record(new ManualEntryService.Entry(
                request.jobTitleId(), toValues(request), auth.userId()));
        return ApiResponse.ok(new ManualPostResponse(post.id(), post.snapshotVersion()));
    }

    /**
     * 批量回写抽取状态（内部）。
     *
     * <p>{@code extractAt} 不在报文里，若调用方塞了这个字段也会被 Jackson 忽略——
     * 完成时刻由服务端置（{@code Service} 用注入的 {@code Clock} 取 {@code now}）。
     */
    @PutMapping("/skill-extract-status")
    public ApiResponse<WriteBackResponse> writeBackExtractState(
            @RequestHeader(value = InternalHeaders.SERVICE_TOKEN, required = false) String token,
            @RequestBody(required = false) ExtractStateWriteBackRequest request) {
        ServiceTokenGuard.verify(serviceToken, token);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "回写报文不能为空");
        }
        List<ExtractStateWriteBackService.Item> items = new ArrayList<>(request.items().size());
        for (ExtractStateWriteBackRequest.Item item : request.items()) {
            if (item == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "回写报文含空条目");
            }
            items.add(new ExtractStateWriteBackService.Item(item.postId(),
                    parseState(item.state()), item.retryCount(), item.nextRetryAt()));
        }
        return ApiResponse.ok(new WriteBackResponse(writeBackService.writeBack(items)));
    }

    /**
     * HTTP 字段 → 系统列名（与 {@code RowValidator} 的口径逐字一致）。
     *
     * <p>渠道键虽然会被服务端覆盖（{@code ManualEntryService} 里 `values.put`），仍照常传入：
     * 校验器先看渠道是否存在，缺了会先拒成「缺少来源渠道」，掩盖真正的缺失项。
     */
    private static Map<String, String> toValues(ManualPostRequest request) {
        Map<String, String> values = new LinkedHashMap<>();
        put(values, "sourceChannel", request.sourceChannel());
        put(values, "collectTime", request.collectedAt() == null ? null : request.collectedAt().toString());
        put(values, "sourceUrl", request.originUrl());
        put(values, "originalPublishTime",
                request.originalPublishTime() == null ? null : request.originalPublishTime().toString());
        put(values, "enterpriseNameRaw", request.enterpriseName());
        put(values, "titleNameRaw", request.title());
        put(values, "workCity", request.workCity());
        put(values, "jdText", request.jdText());
        return values;
    }

    private static void put(Map<String, String> target, String key, String value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static SkillExtractState parseState(String state) {
        return SkillExtractState.of(state)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "未知抽取状态：%s（应为 已抽取 / 未抽取 / 无可抽取内容）", state));
    }

    /** 回写结果：只回更新条数，不回状态快照——调用方要的是「这批有没有落地」。 */
    public record WriteBackResponse(int updated) {
    }
}
