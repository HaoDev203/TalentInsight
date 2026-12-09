package com.njuit.ti.system.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.crypto.AesGcmCipher;
import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.infra.mapper.SysParamMapper;
import com.njuit.ti.system.infra.mapper.SysUserMapper;
import com.njuit.ti.system.infra.po.SysParamPO;
import com.njuit.ti.system.infra.po.SysUserPO;
import com.njuit.ti.system.interfaces.dto.AiConfigUpdateRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型配置写入口（tasks 4.4.18；spec REQ-47/49、D-39 v3.0、NFR-12）。
 *
 * <p><b>为什么写在 ti-system。</b>`sys_param` 的写权限只在 `ti_system`（V2），
 * 而配置的消费者是 `ti_analysis`。让 system 负责写、analysis 负责读与生效，
 * 是为了**不给 analysis 授参数表的写权限**——那是整个参数域（预测周期、有效期、热度权重）
 * 的写口子，为了一组 AI 配置开它不划算。
 *
 * <p><b>只写白名单键。</b>不接受任意 `param_key`：通用参数写接口是 P-66 的待办，
 * 这里如果顺手做成通用的，等于用「AI 配置页」把 P-66 的审计与确认流程一次绕过。
 *
 * <p><b>密钥三条硬约束</b>（NFR-12）：① 有 `TI_SECRET_KEY` 才允许写；② 库内只存密文；
 * ③ 审计留痕只记「密钥已更新」，<b>不记明文也不记密文</b>——密文进日志等于把密钥
 * 复制到另一张权限更松的表里。
 *
 * <p><b>空 apiKey ≠ 清空。</b>页面只回显尾号，用户不可能重输完整密钥；把「留空」当清空，
 * 会让「改个超时顺手把密钥删了」成为一次误操作的默认结果（见 {@link AiConfigUpdateRequest}）。
 */
/**
 * <p><b>为什么带 {@code @Profile("!test")}。</b>本类直接依赖 MyBatis Mapper，而接口层用例运行在
 * 「排除 DataSource」的上下文里（与其余直连 Mapper 的适配器同一处理）。测试用一个替身
 * 顶替它，真实写入路径由 {@code AiConfigWriterTest} 用 Mockito 逐条验。
 */
@Service
@Profile("!test")
public class MyBatisAiConfigWriter implements AiConfigWriter {

    private static final Logger log = LoggerFactory.getLogger(AiConfigWriter.class);

    /** 审计里的业务对象类型：沿用参数表的既有约定（DB-CUT-15：参数变更记 sys_op_log）。 */
    private static final String BIZ_TYPE = "sys_param";

    private final SysParamMapper params;
    private final SysUserMapper users;
    private final OpLogService opLog;
    private final AesGcmCipher cipher;

    public MyBatisAiConfigWriter(SysParamMapper params, SysUserMapper users,
                          OpLogService opLog, AesGcmCipher cipher) {
        this.params = params;
        this.users = users;
        this.opLog = opLog;
        this.cipher = cipher;
    }

    /**
     * 保存配置。
     *
     * @param request 请求体（apiKey 留空表示保持不变）
     * @param userId   操作人
     * @param traceId  调用链标识，写入审计
     * @return 实际写入的键名（供接口回显与前端提示）
     */
    @Transactional
    @Override
    public List<String> save(AiConfigUpdateRequest request, long userId, String traceId) {
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String baseUrl = trim(request.baseUrl());
        validateBaseUrl(baseUrl);
        validateTimeout(request.timeoutMs());

        // 密钥校验提前到写入之前：生产上有 @Transactional 兜底，但「先写地址再报密钥错误」会让
        // 单测（无事务）与读已提交的并发读者看到一个写了一半的配置。校验全过再动手，代价为零。
        String apiKey = request.apiKey();
        boolean writeKey = apiKey != null && !apiKey.isBlank();
        requireCipherFor(writeKey);

        List<String> written = new ArrayList<>();
        // 变更明细：key → [before, after]。密钥列单独走掩码，绝不进这个表（见 audit）
        Map<String, String[]> details = new LinkedHashMap<>();
        upsert(KEY_BASE_URL, baseUrl, "字符串", userId, written, details);
        upsert(KEY_MODEL, trim(request.model()), "字符串", userId, written, details);

        if (writeKey) {
            upsert(KEY_API_KEY_ENC, cipher.encrypt(apiKey), "字符串", userId, written, details);
        } else if (request.clearApiKey()) {
            upsert(KEY_API_KEY_ENC, null, "字符串", userId, written, details);
        }

        if (request.enabled() != null) {
            upsert(KEY_ENABLED, request.enabled() ? "true" : "false", "布尔", userId, written, details);
        }
        if (request.timeoutMs() != null) {
            upsert(KEY_TIMEOUT, String.valueOf(request.timeoutMs()), "整数", userId, written, details);
        }

        audit(userId, written, traceId, request, details);
        return written;
    }

    /** 写密钥前的前置条件：没有加密密钥就明确拒绝，**不退回明文**。 */
    private void requireCipherFor(boolean writeKey) {
        if (writeKey && !cipher.isAvailable()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "密钥加密密钥未配置：请先为服务设置环境变量 "
                            + AesGcmCipher.ENV_SECRET_KEY + " 再保存访问密钥");
        }
    }

    private static void validateTimeout(Long timeoutMs) {
        if (timeoutMs == null) {
            return;
        }
        if (timeoutMs <= 0 || timeoutMs > 600_000) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "timeoutMs 必须在 1~600000 之间：" + timeoutMs);
        }
    }

    /** 校验只做「能不能发出请求」这一层：空值合法（表示清空），非空必须是 http/https 绝对地址。 */
    private static void validateBaseUrl(String baseUrl) {
        if (baseUrl.isEmpty()) {
            return;
        }
        try {
            URI uri = URI.create(baseUrl);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http")
                    || scheme.equalsIgnoreCase("https"))) {
                throw new BusinessException(ErrorCode.PARAM_INVALID,
                        "接口地址必须以 http:// 或 https:// 开头：" + baseUrl);
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BusinessException(ErrorCode.PARAM_INVALID,
                        "接口地址缺少主机名：" + baseUrl);
            }
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "接口地址格式不合法：" + baseUrl);
        }
    }

    /**
     * 按 {@code param_key} 更新或插入。
     *
     * <p>不用 {@code INSERT ... ON DUPLICATE KEY UPDATE}：这条链路要留下 `updated_by`，
     * 而 MyBatis-Plus 的实体写更能表达「谁改的」；同时它的失败模式（唯一键冲突）比
     * 「SQL 里拼了一串列名」更容易在测试里复现。
     */
    private void upsert(String key, String value, String valueType, long userId,
                        List<String> written, Map<String, String[]> details) {
        SysParamPO existing = params.selectOne(
                Wrappers.<SysParamPO>query().eq("param_key", key));
        details.put(key, new String[]{existing == null ? null : existing.paramValue, value});
        if (existing == null) {
            SysParamPO po = new SysParamPO();
            po.paramKey = key;
            po.paramValue = value;
            po.valueType = valueType;
            po.isConfirmed = 1;   // 运维配置不是「待采购人拍板的业务口径」，不进 AC-46 范围
            po.sourceNote = "页面配置（spec v3.0 REQ-47）";
            po.updatedBy = userId;
            params.insert(po);
        } else {
            existing.paramValue = value;
            existing.valueType = valueType;
            existing.isConfirmed = 1;
            existing.updatedBy = userId;
            params.updateById(existing);
        }
        written.add(key);
    }

    /**
     * 审计留痕：每个键一条，**密钥只写「已更新 / 已清空」**。
     *
     * <p>用 `sys_op_log` 而不是新表：参数变更本就记在这里（DB-CUT-15 的既定裁决），
     * 给 AI 配置单独开一张历史表，等于同一个「谁改了参数」的问题要在两张表里各查一遍。
     */
    private void audit(long userId, List<String> written, String traceId,
                       AiConfigUpdateRequest request, Map<String, String[]> details) {
        String username = resolveUsername(userId);
        for (String key : written) {
            String action = KEY_API_KEY_ENC.equals(key)
                    ? (request.clearApiKey() ? "清空 AI 模型密钥" : "更新 AI 模型密钥")
                    : "保存 AI 模型配置";
            opLog.logOperation(userId, username, BIZ_TYPE, key, action,
                    detailOf(key, details.get(key), request), traceId, LogResult.SUCCESS);
        }
        log.info("AI 模型配置已保存 keys={} by user={}", written, username);
    }

    /**
     * 变更明细（{@code detail_json}）。
     *
     * <p><b>密钥列绝不写值，只写状态。</b>这里曾经什么明细都不写（{@code detail_json} 恒为 NULL），
     * 真机验收时才看出来：审计只剩「谁改了 api_key_enc」，改成了什么、原来有没有，一概查不到。
     * 但把密文或明文写进审计比「没写」更糟——审计日志是本项目唯一<b>不许 UPDATE/DELETE</b>
     * 的表（V2 只授 INSERT/SELECT），一旦把密钥写进去就永久留在那里。
     * 折中是「已配置 / 未配置 / 已清空」三态 + 明文尾号掩码：够回答「换没换、换成哪个尾巴」，
     * 不够还原密钥本身。
     */
    private static String detailOf(String key, String[] beforeAfter, AiConfigUpdateRequest request) {
        if (KEY_API_KEY_ENC.equals(key)) {
            String before = stateOf(beforeAfter == null ? null : beforeAfter[0]);
            String after = maskOf(request.apiKey(), request.clearApiKey());
            return "{\"key\":\"apiKey\",\"before\":\"" + before + "\",\"after\":\"" + after + "\"}";
        }
        String before = beforeAfter == null ? null : beforeAfter[0];
        String after = beforeAfter == null ? null : beforeAfter[1];
        return "{\"before\":" + jsonOf(before) + ",\"after\":" + jsonOf(after) + "}";
    }

    /** 密钥列的历史值只是一个 Base64 密文，对审计无意义——只暴露「有没有配过」。 */
    private static String stateOf(String storedCipher) {
        return storedCipher == null || storedCipher.isBlank() ? "未配置" : "已配置";
    }

    /** 新值只给尾号：不足 8 位整体掩码（短串留尾号等于泄露大半）。 */
    private static String maskOf(String apiKey, boolean clear) {
        if (clear) {
            return "已清空";
        }
        if (apiKey == null || apiKey.isBlank()) {
            return "未变更";
        }
        String trimmed = apiKey.trim();
        return trimmed.length() >= 8 ? "****" + trimmed.substring(trimmed.length() - 4) : "****";
    }

    private static String jsonOf(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2).append('"');
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    /** AuthContext 不带用户名（它只解 JWT 的角色与范围），审计要人可读就必须回查一次。 */
    private String resolveUsername(long userId) {
        SysUserPO user = users.selectById(userId);
        return user != null && user.username != null ? user.username : "uid:" + userId;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
