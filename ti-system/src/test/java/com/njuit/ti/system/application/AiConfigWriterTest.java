package com.njuit.ti.system.application;

import com.njuit.ti.common.crypto.AesGcmCipher;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.system.infra.mapper.SysParamMapper;
import com.njuit.ti.system.infra.mapper.SysUserMapper;
import com.njuit.ti.system.infra.po.SysParamPO;
import com.njuit.ti.system.infra.po.SysUserPO;
import com.njuit.ti.system.interfaces.dto.AiConfigUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * tasks 4.4.17 / 4.4.18：配置写入的三条硬约束（spec NFR-12、AC-68、D-39 v3.0）。
 *
 * <p>用 Mockito 而不是 Spring 上下文，是为了能<b>直接看到落库的字符串</b>：
 * 「密钥是否明文落库」这条判据只有拿到 insert 的参数才能证死，
 * 走 HTTP 再回读会被转义、截断、掩码层层遮住。
 *
 * <p>五条判据各自的失败模式：
 * <ol>
 *   <li><b>未配 TI_SECRET_KEY 时拒绝写密钥</b>——若退回明文，等于把「少配一个环境变量」
 *       变成「密钥永久留在库里」；</li>
 *   <li><b>落库值是密文</b>——断言「不等于原文」比断言「看起来像 Base64」更可靠；</li>
 *   <li><b>留空 apiKey 不删已有密钥</b>——页面只回显尾号，用户不可能重输完整密钥；
 *       把留空当清空，会让「改个超时顺手删掉密钥」成为默认结果；</li>
 *   <li><b>非法地址被拒</b>——一个拼错的 scheme 不会立刻报错，而是在第一次真实分析时
 *       以「连不上」的形式出现，那时已经过了配置页；</li>
 *   <li><b>审计里不出现密钥</b>——密文进日志等于把密钥复制到另一张权限更松的表。</li>
 * </ol>
 */
@DisplayName("4.4.17/4.4.18 模型配置写入（NFR-12 · AC-68）")
class AiConfigWriterTest {

    private static final String SECRET = "unit-test-secret";
    private static final String RAW_KEY = "sk-live-9f3a7c1d2e";
    private static final long USER_ID = 1L;

    private SysParamMapper params;
    private SysUserMapper users;
    private OpLogService opLog;

    @BeforeEach
    void setUp() {
        params = mock(SysParamMapper.class);
        users = mock(SysUserMapper.class);
        opLog = mock(OpLogService.class);

        SysUserPO user = new SysUserPO();
        user.id = USER_ID;
        user.username = "admin";
        when(users.selectById(USER_ID)).thenReturn(user);
        // 默认「键不存在」，由具体用例决定哪些键已存在
        when(params.selectOne(any())).thenReturn(null);
    }

    private AiConfigWriter writer(String secret) {
        return new MyBatisAiConfigWriter(params, users, opLog, AesGcmCipher.fromSecret(secret));
    }

    @Test
    @DisplayName("未配 TI_SECRET_KEY：写密钥被拒，且不落任何密钥行（不退回明文）")
    void rejectsKeyWhenCipherUnavailable() {
        AiConfigWriter writer = writer(null);
        AiConfigUpdateRequest request = new AiConfigUpdateRequest(
                "http://llm.local/v1/chat/completions", "deepseek-chat", RAW_KEY, false, null, null);

        assertThatThrownBy(() -> writer.save(request, USER_ID, "trace-1"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(AesGcmCipher.ENV_SECRET_KEY);

        // 关键：连 base-url 也不该写进去——整次保存要么成功要么什么都没发生，
        // 否则用户看到「保存失败」却发现地址已经变了，会以为界面在乱报错
        verify(params, never()).insert(any(SysParamPO.class));
    }

    @Test
    @DisplayName("配了密钥：落库的是密文，原文不出现在任何写入参数里")
    void storesCipherTextOnly() {
        AiConfigWriter writer = writer(SECRET);
        AiConfigUpdateRequest request = new AiConfigUpdateRequest(
                "http://llm.local/v1/chat/completions", "deepseek-chat", RAW_KEY, false, null, null);

        writer.save(request, USER_ID, "trace-2");

        ArgumentCaptor<SysParamPO> captor = ArgumentCaptor.forClass(SysParamPO.class);
        verify(params, times(3)).insert(captor.capture());   // base_url + model + api_key_enc
        List<SysParamPO> rows = captor.getAllValues();

        SysParamPO keyRow = rows.stream()
                .filter(row -> AiConfigWriter.KEY_API_KEY_ENC.equals(row.paramKey))
                .findFirst().orElseThrow();

        assertThat(keyRow.paramValue).isNotNull();
        assertThat(keyRow.paramValue).isNotEqualTo(RAW_KEY);
        assertThat(keyRow.paramValue).doesNotContain("sk-live");
        // 能解回原文，证明写的是「真密文」而不是某种无意义的占位
        assertThat(AesGcmCipher.fromSecret(SECRET).decrypt(keyRow.paramValue)).isEqualTo(RAW_KEY);
    }

    @Test
    @DisplayName("apiKey 留空且未声明清空：不碰密钥键（避免顺手删掉）")
    void blankKeyKeepsExisting() {
        writer(SECRET).save(new AiConfigUpdateRequest(
                "http://llm.local/v1/chat/completions", "deepseek-chat", "", false, null, null),
                USER_ID, "trace-3");

        // 不依赖 selectOne 的返回值（测试里它对所有键返回同一行的写法会把断言搅乱）：
        // 直接看「有没有写过 api_key_enc 这个键」。留空 = 完全不动它，既不 insert 也不 update。
        ArgumentCaptor<SysParamPO> inserted = ArgumentCaptor.forClass(SysParamPO.class);
        verify(params, atLeast(0)).insert(inserted.capture());
        assertThat(inserted.getAllValues())
                .extracting(row -> row.paramKey)
                .doesNotContain(AiConfigWriter.KEY_API_KEY_ENC);

        ArgumentCaptor<SysParamPO> updated = ArgumentCaptor.forClass(SysParamPO.class);
        verify(params, atLeast(0)).updateById(updated.capture());
        assertThat(updated.getAllValues())
                .extracting(row -> row.paramKey)
                .doesNotContain(AiConfigWriter.KEY_API_KEY_ENC);
    }

    @Test
    @DisplayName("显式 clearApiKey：密钥置空（这是唯一能删除密钥的入口）")
    void clearKeyExplicitly() {
        SysParamPO existing = new SysParamPO();
        existing.id = 9L;
        existing.paramKey = AiConfigWriter.KEY_API_KEY_ENC;
        existing.paramValue = "existing-cipher";
        when(params.selectOne(any())).thenReturn(existing);

        writer(SECRET).save(new AiConfigUpdateRequest(
                "http://llm.local/v1/chat/completions", "deepseek-chat", null, true, null, null),
                USER_ID, "trace-4");

        assertThat(existing.paramValue).isNull();
    }

    @Test
    @DisplayName("非法接口地址：40001，且不写任何键")
    void rejectsNonHttpUrl() {
        AiConfigWriter writer = writer(SECRET);

        assertThatThrownBy(() -> writer.save(new AiConfigUpdateRequest(
                "ftp://llm.local/v1", "m", null, false, null, null), USER_ID, "t"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("http://");

        verify(params, never()).insert(any(SysParamPO.class));
    }

    @Test
    @DisplayName("审计留痕：每个键一条，密钥只记「已配置/尾号」状态，明细里不出现明文或密文")
    void auditsWithoutSecret() {
        writer(SECRET).save(new AiConfigUpdateRequest(
                "http://llm.local/v1/chat/completions", "deepseek-chat", RAW_KEY, false, true, 5000L),
                USER_ID, "trace-5");

        // 五个键各一条：base_url / model / api_key_enc / enabled / timeout_ms
        verify(opLog, times(5)).logOperation(eq(USER_ID), eq("admin"), eq("sys_param"),
                anyString(), anyString(), anyString(), eq("trace-5"), eq(LogResult.SUCCESS));

        // 抓每条明细：这是「审计能不能回答『改成了什么』」的唯一证据
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> detailCaptor = ArgumentCaptor.forClass(String.class);
        verify(opLog, times(5)).logOperation(anyLong(), anyString(), anyString(),
                keyCaptor.capture(), anyString(), detailCaptor.capture(), anyString(),
                any(LogResult.class));

        String allDetails = String.join("\n", detailCaptor.getAllValues());
        // ① 变更前后必须留痕，否则事后无法追查「原来是什么」
        assertThat(allDetails).contains("\"before\"").contains("\"after\"");
        assertThat(allDetails).contains("http://llm.local/v1/chat/completions");
        // ② 密钥：明文与密文都不得出现，只需要「已配置 + 尾号」
        assertThat(allDetails).doesNotContain(RAW_KEY);
        int keyIdx = keyCaptor.getAllValues().indexOf(AiConfigWriter.KEY_API_KEY_ENC);
        assertThat(keyIdx).isGreaterThanOrEqualTo(0);
        String keyDetail = detailCaptor.getAllValues().get(keyIdx);
        assertThat(keyDetail)
                .contains("apiKey").contains("****" + RAW_KEY.substring(RAW_KEY.length() - 4))
                .doesNotContain(SECRET)
                .doesNotContain(RAW_KEY);
        // 密文是 72 字符的 Base64（IV 12 + 密文/标签）；明细里若出现长串 Base64 就说明泄了密文
        assertThat(keyDetail).doesNotMatch("(?s).*[A-Za-z0-9+/]{40,}={0,2}.*");
    }

    @Test
    @DisplayName("清空密钥：审计明细写「已清空」，仍不含任何密钥材料")
    void auditsClearKey() {
        // AI 配置的审计明细是有内容的（v4.76 起）：这里单点钉住「清空」这一态，
        // 因为它是唯一会让密钥从「已配置」退回「未配置」的入口
        writer(SECRET).save(new AiConfigUpdateRequest(
                "http://llm.local/v1/chat/completions", "m", null, true, null, null),
                USER_ID, "trace-clear");

        ArgumentCaptor<String> detailCaptor = ArgumentCaptor.forClass(String.class);
        verify(opLog, times(3)).logOperation(anyLong(), anyString(), anyString(),
                anyString(), anyString(), detailCaptor.capture(), anyString(), any(LogResult.class));
        assertThat(String.join("\n", detailCaptor.getAllValues())).contains("已清空");
    }
}
