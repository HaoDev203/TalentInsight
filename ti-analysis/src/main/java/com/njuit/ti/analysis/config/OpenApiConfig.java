package com.njuit.ti.analysis.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 文档配置（tasks 4.8.2；plan 6.2、6.4）。
 *
 * <p>三件事，缺一件文档就不能直接当契约用：
 * <ol>
 *   <li><b>分组</b>——分析服务只暴露 <code>/api/v1/analysis/**</code>。分组而不是「整台服务的全部端点」，
 *       是因为将来同进程挂第二个域时默认文档会把两个域的路径混在一张表里；</li>
 *   <li><b>JWT 安全方案</b>——网关与六个服务共用一套令牌，前端生成的 client 按
 *       <code>bearerAuth</code> 挂 <code>Authorization</code> 头，故六个服务里这个名字必须一致；</li>
 *   <li><b>示例值</b>——取 spec 附录 B 的真实验收数据，不用随机占位。理由：文档上的示例
 *       是前端联调时的第一份「期望响应」，<code>foo/123</code> 这类占位既不能验算也不能对账。</li>
 * </ol>
 *
 * <p>注意本服务**不重复验签**：令牌在网关校验后以 <code>X-User-*</code> 头下发（tasks 4.1.3），
 * 服务内只解析头。文档里的 <code>bearerAuth</code> 描述的是「调用方怎么带令牌」，
 * 不是「本服务怎么校验令牌」。
 */
@Configuration
public class OpenApiConfig {

    /**
     * 安全方案名。**六个服务与网关必须同名**：前端按名字挂头，
     * 改一处而漏其他处会表现为「某个服务的接口在 Swagger UI 里点不动」。
     */
    public static final String BEARER = "bearerAuth";

    /** 文档版本。取接口版本而非应用版本：<code>/api/v1</code> 变了才该变。 */
    public static final String API_VERSION = "v1";

    /** 分组名，与 <code>/v3/api-docs/{group}</code> 的路径段一致。 */
    public static final String GROUP = "analysis";

    @Bean
    public OpenAPI analysisOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("TalentInsight 分析服务")
                        .version(API_VERSION)
                        .description("分析域：九项指标（MET-01~04、06~10，MET-05 已裁撤）、趋势、多维查询、关联分析与课程缺口。示例数据取自 AC-47：AI 协同岗位 347 / 需求总量 1000 → MET-03 占比 34.7%，去年同期 28.5%，PP 差 6.2。"))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("网关签发与校验；非白名单路径缺令牌由网关直接返回 401。")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    @Bean
    public GroupedOpenApi analysisApi() {
        return GroupedOpenApi.builder()
                .group(GROUP)
                .pathsToMatch("/api/v1/analysis/**")
                .build();
    }
}
