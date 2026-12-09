package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.trace.TraceContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.application.AiConfigWriter;
import com.njuit.ti.system.interfaces.dto.AiConfigUpdateRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型配置写入接口（tasks 4.4.18；plan 6.2、spec REQ-47、D-39 v3.0）。
 *
 * <p><b>为什么写在这里、读在 analysis。</b>`sys_param` 的写权限只在 `ti_system`，
 * 配置的真实消费者是 `ti_analysis`。一读一写分属两个服务是权限边界决定的，不是笔误；
 * 前端配置页同时调 `GET /analysis/ai-config` 与 `PUT /system/ai-config`。
 *
 * <p><b>为什么不是通用的 `PUT /system/params`。</b>那会把「任意参数键可写」一次放开，
 * 而参数的确认流程（AC-46 的 `is_confirmed`）与审计尚未实现（P-66）。本接口只认五个
 * `ai.llm.*` 键，<b>写不进去别的参数</b>。
 *
 * <p><b>保存不返回配置值。</b>密钥不在响应里（连掩码也不回），前端保存成功后重新 GET
 * 一次 analysis 的读接口即可——那才是「生效值」，也是热加载是否起作用的证据。
 *
 * <p><b>写入服务用 {@code ObjectProvider} 惰性取。</b>它依赖 MyBatis Mapper，而接口层用例
 * 运行在「排除 DataSource」的上下文里；硬注入会让所有别的用例的 Spring 上下文起不来
 * （2026-12-05 实测：SystemTestFixtures 一套用例 34 个错误全来自这一个依赖）。
 */
@RestController
@RequestMapping("/api/v1/system/ai-config")
public class AiConfigWriteController {

    /** 矩阵「参数配置 / 任务调度 / 备份恢复」行只有系统管理员；五角色一律 40301。 */
    private static final RoleCode[] ADMINS = {RoleCode.SYS_ADMIN};

    private final ObjectProvider<AiConfigWriter> writer;

    public AiConfigWriteController(ObjectProvider<AiConfigWriter> writer) {
        this.writer = writer;
    }

    /**
     * 保存配置。
     *
     * @param request 配置项；{@code apiKey} 留空表示保持不变
     * @return {@code {saved, keys, effectiveAfterSeconds}}——前端据此提示「最长 30 秒生效」
     */
    @PutMapping
    public ApiResponse<Map<String, Object>> save(AuthContext auth,
                                                 @RequestBody AiConfigUpdateRequest request) {
        auth.requireAnyRole(ADMINS);

        AiConfigWriter target = writer.getIfAvailable();
        if (target == null) {
            // 装配缺失是部署问题，不是用户输入问题：给 50000 而不是 40001，
            // 否则前端会把「服务没起来」显示成「你填错了」
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "配置写入服务未装配（缺少数据源），请检查部署");
        }

        List<String> keys = target.save(request, auth.userId(), TraceContext.current());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("saved", true);
        data.put("keys", keys);
        // 与 analysis 侧 DbLlmConfigSource.TTL_SECONDS 同值；写死在契约里是刻意的：
        // 让「改了要等多久」成为接口的一部分，而不是前端从别的字段推算
        data.put("effectiveAfterSeconds", 30);
        return ApiResponse.ok(data);
    }
}
