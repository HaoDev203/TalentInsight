package com.njuit.ti.system.application;

import com.njuit.ti.system.interfaces.dto.AiConfigUpdateRequest;

import java.util.List;

/**
 * 模型配置写入端口（tasks 4.4.18；spec REQ-47、plan 6.2）。
 *
 * <p><b>为什么是接口而不是直接一个 @Service 类。</b>接口层用例运行在「排除 DataSource」的
 * 上下文里（与其余直连 Mapper 的适配器同一处理），真实实现依赖 MyBatis Mapper。抽成端口后，
 * 接口测试用一个替身顶替，真实写入路径由 `AiConfigWriterTest` 用 Mockito 逐条验——
 * 两条链路各自测自己该测的东西，不会因为「测试里没有数据库」而整片跳过权限断言。
 *
 * <p><b>键名常量放在接口上</b>（而不是实现类）：读取方 `DbLlmConfigSource` 与写入方必须用
 * 同一组字面量，常量只留一处定义，才不会出现「写 `ai.llm.base_url`、读 `ai.llm.baseURL`」
 * 这种只在页面刷新时才发现的错位。
 */
public interface AiConfigWriter {

    String KEY_BASE_URL = "ai.llm.base_url";
    String KEY_MODEL = "ai.llm.model";
    String KEY_API_KEY_ENC = "ai.llm.api_key_enc";
    String KEY_ENABLED = "ai.llm.enabled";
    String KEY_TIMEOUT = "ai.llm.timeout_ms";

    /**
     * 保存配置。
     *
     * @param request 请求体（{@code apiKey} 留空表示保持不变）
     * @param userId  操作人
     * @param traceId 调用链标识，写入审计
     * @return 实际写入的键名
     */
    List<String> save(AiConfigUpdateRequest request, long userId, String traceId);
}
