package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.AiConfigQueryService;
import com.njuit.ti.analysis.interfaces.dto.AiConfigVO;
import com.njuit.ti.analysis.interfaces.dto.AiUsageVO;
import com.njuit.ti.common.crypto.AesGcmCipher;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.infra.llm.DbLlmConfigSource;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmConfigSource;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 模型配置与用量接口（tasks 4.4.16 / 4.4.19；plan 6.2、spec REQ-47/48/49、D-39 v3.0）。
 *
 * <p><b>为什么读挂在 analysis、写挂在 system。</b>{@code sys_param} 的写权限只在 `ti_system`，
 * 而配置的真实消费者是 `ti_analysis`（唯一持有提示词正文与调用点的服务）。于是：
 * 写走 `PUT /system/ai-config`，读走本接口。前端配置页同时调两条，符合 plan 6.3 第 6 条
 * 「路由按业务域、接口按服务名，两者不要求同名」。
 *
 * <p><b>读的是「合并后的生效配置」而不是进程绑定值。</b>v2.9 时这里读 {@code LlmProperties}，
 * 页面显示的是启动时那份；v3.0 改成 {@link LlmConfigSource#current()}，与真正发请求的
 * 客户端同源——否则页面会说「已配置」而分析照旧降级。
 *
 * <p><b>仍然没有「测试连接」。</b>试调一次模型把 D-38 已经消灭的同步长耗时调用重新引回来，
 * 网关 `response-timeout` 是 10 秒，一次慢响应就 504，而用户看到的是「配置页坏了」。
 * 要验连通性，正确做法是发起一次真实的异步任务（`/ai-tasks`）。
 *
 * <p>权限按 spec 4.4「参数配置 / 任务调度 / 备份恢复」行：只有系统管理员。超管放行由
 * {@code AuthContext.requireAnyRole} 一处短路（D-37），本类不重复判断。
 */
@RestController
@RequestMapping("/api/v1/analysis/ai-config")
public class AiConfigController {

    /** 矩阵该行只有系统管理员；其余五角色一律 40301。 */
    private static final RoleCode[] ADMINS = {RoleCode.SYS_ADMIN};

    private final LlmConfigSource configSource;
    private final LlmClient llm;
    private final AesGcmCipher cipher;
    private final ObjectProvider<AiConfigQueryService> usageService;

    public AiConfigController(LlmConfigSource configSource,
                              LlmClient llm,
                              AesGcmCipher cipher,
                              ObjectProvider<AiConfigQueryService> usageService) {
        this.configSource = configSource;
        this.llm = llm;
        this.cipher = cipher;
        this.usageService = usageService;
    }

    /** 回显生效配置；不含密钥明文、不含任何用量数字（用量有独立端点）。 */
    @GetMapping
    public ApiResponse<AiConfigVO> read(AuthContext auth) {
        auth.requireAnyRole(ADMINS);

        // 不再单独注入 DbLlmConfigSource：配置文件说 `ti.llm.config-source=db` 时注入进来的
        // 就是它，直接对注入的那一份做类型判断即可。少一个构造参数，也少一种「注入的源
        // 和读取的源不是同一个」的可能——那种分裂在页面上表现为「来源标了数据库、值却是
        // 启动时那份」，极难归因。
        DbLlmConfigSource found = configSource instanceof DbLlmConfigSource db ? db : null;
        Map<String, String> sources = found == null ? Map.of() : found.snapshot().sources();
        boolean secretKeyConfigured = cipher != null && cipher.isAvailable();
        // 环境变量已锁定密钥时，页面再给一个输入框只会让人反复保存一个改不动的值
        boolean envPinnedKey = "环境变量".equals(sources.get("apiKey"));
        boolean keyWritable = secretKeyConfigured && !envPinnedKey;

        // 只有「背后真有库」才对页面承诺 30 秒生效；无库的上下文（测试/纯环境变量部署）
        // 报 0，页面据此不显示倒计时——否则是承诺一个永远不会发生的事
        boolean hotReload = found != null && found.backedByDatabase();
        return ApiResponse.ok(AiConfigVO.of(configSource, llm, sources,
                secretKeyConfigured, keyWritable,
                hotReload ? DbLlmConfigSource.TTL_SECONDS : 0));
    }

    /**
     * 近 N 日调用用量。
     *
     * <p><b>无记录时返回 {@code hasData=false} 与空数组</b>，不是一组 0：0 会被读成
     * 「跑过但没消耗」，与「根本没调用」是两件事（BI-12、AC-71）。
     *
     * <p>数据库不可用（测试上下文没有 DataSource）时返回同样的空结构，而不是 500——
     * 用量是只读看板，它挂了不该让整个配置页打不开。
     */
    @GetMapping("/usage")
    public ApiResponse<AiUsageVO> usage(AuthContext auth,
                                        @RequestParam(value = "days", required = false) Integer days) {
        auth.requireAnyRole(ADMINS);

        AiConfigQueryService service = usageService.getIfAvailable();
        if (service == null) {
            return ApiResponse.ok(new AiUsageVO(false, "", "", 0, 0, 0, 0, 0, 0,
                    List.of(), List.of()));
        }
        return ApiResponse.ok(service.summary(days));
    }
}
