package com.njuit.ti.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * tasks 4.8.2：六份 {@code OpenApiConfig} 的一致性（plan 6.2、6.4）。
 *
 * <p>为什么要有这一条：{@code OpenApiDocsTest}（ti-resource）证明了「配置形状对、springdoc 与
 * Boot 3.5 版本链路通」，但它只覆盖一个服务；另外五个如果分组名写错、或安全方案名各写各的，
 * 六个上下文各启动一次才看得出来，代价是六倍启动时间换一条断言。此处改用反射读常量做静态比对，
 * 一份类覆盖六个模块。
 *
 * <p>比的是三件事，都是「写错了编译期无感、联调时才炸」的类型：
 * <ol>
 *   <li><b>分组名两两不同</b>——两个服务组名相同，网关聚合文档时后挂的会覆盖前者，
 *       表现是「某个域的接口在聚合页里凭空消失」；</li>
 *   <li><b>安全方案名六个都一样</b>——前端生成的 client 按名字挂 <code>Authorization</code> 头，
 *       各写各的就得为每个服务维护一份配置；</li>
 *   <li><b>分组名与本服务的路径前缀对得上</b>——靠人肉记「resource 服务是不是
 *       <code>/api/v1/resource</code>」迟早出错，而错了就是文档里整段路径缺失。</li>
 * </ol>
 *
 * <p>反射而不是直接引用这些类：{@code ti-arch-test} 的定位是「对全仓做门禁」，用反射取常量
 * 才能在类被删/改名时给出「服务 X 的 OpenApiConfig 不见了」这种可读结论，而不是一个
 * 编译错误——后者会被当成「arch-test 自己坏了」。
 */
@DisplayName("4.8.2 OpenApiConfig 一致性（分组独立 · 安全方案同名）")
class OpenApiConfigConsistencyTest {

    /** 六个业务服务与各自的路径前缀（与 {@code @RequestMapping} 的基路径一致）。 */
    private static final Map<String, String> SERVICES = new LinkedHashMap<>();

    static {
        SERVICES.put("collection", "/api/v1/collection");
        SERVICES.put("governance", "/api/v1/governance");
        SERVICES.put("analysis", "/api/v1/analysis");
        SERVICES.put("resource", "/api/v1/resource");
        SERVICES.put("report", "/api/v1/report");
        SERVICES.put("system", "/api/v1/system");
    }

    private static final String CONFIG_FQN = "com.njuit.ti.%s.config.OpenApiConfig";

    @Test
    @DisplayName("六个服务各有一份 OpenApiConfig，且分组名互不相同")
    void eachServiceHasItsOwnGroup() throws Exception {
        Map<String, String> groupToService = new LinkedHashMap<>();
        for (String svc : SERVICES.keySet()) {
            String group = constant(svc, "GROUP");
            assertThat(group)
                    .as("%s 服务的分组名应为服务名本身", svc)
                    .isEqualTo(svc);
            assertThat(groupToService.put(group, svc))
                    .as("分组名 %s 被 %s 与 %s 同时使用：网关聚合文档时后挂的会覆盖前者", group, groupToService.get(group), svc)
                    .isNull();
        }
        assertThat(groupToService).hasSize(SERVICES.size());
    }

    @Test
    @DisplayName("安全方案名六个服务完全一致（前端按名字挂 Authorization 头）")
    void securitySchemeNameIsUniform() throws Exception {
        String expected = constant("resource", "BEARER");
        assertThat(expected).isEqualTo("bearerAuth");
        for (String svc : SERVICES.keySet()) {
            assertThat(constant(svc, "BEARER"))
                    .as("%s 服务的安全方案名与 resource 不一致", svc)
                    .isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("文档版本统一为 v1（跟 /api/v1 走，不跟应用版本走）")
    void apiVersionIsUniform() throws Exception {
        for (String svc : SERVICES.keySet()) {
            assertThat(constant(svc, "API_VERSION")).as("%s 服务的文档版本", svc).isEqualTo("v1");
        }
    }

    @Test
    @DisplayName("分组名与路径前缀对得上：{group} 服务的端点都在 /api/v1/{group}/** 下")
    void groupMatchesPathPrefix() throws Exception {
        for (String svc : SERVICES.keySet()) {
            String group = constant(svc, "GROUP");
            assertThat(SERVICES.get(svc))
                    .as("%s 服务的路径前缀必须与分组名同源，否则文档里整段路径缺失", svc)
                    .isEqualTo("/api/v1/" + group);
        }
    }

    // --- 夹具 ---

    private static String constant(String svc, String field) throws Exception {
        String fqn = String.format(CONFIG_FQN, svc);
        Class<?> type;
        try {
            type = Class.forName(fqn);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("缺少 " + fqn + "（tasks 4.8.2 要求六个服务各一份）", e);
        }
        Field f = type.getDeclaredField(field);
        f.setAccessible(true);
        return (String) f.get(null);
    }
}
