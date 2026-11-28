package com.njuit.ti.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import java.util.Arrays;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 分层与模块引用门禁（tasks.md 1.1.12）。
 *
 * <p><b>为什么这些规则必须存在</b>：plan 4.1 的 R1「禁止跨服务写库」在运行期由 MySQL 账号权限守
 * （{@code DbPrivilegeTest}），但账号权限拦不住「代码已经写成跨模块直连」这件事——必须先有引用、
 * 才会有越权调用。所以账号权限管运行时、本类管编译期，两层都要有（plan 4.1 原文）。
 *
 * <p><b>为什么业务模块之间是「零类引用」而不是「只禁 Mapper 与 Entity」</b>：plan 4.1 明写
 * 「{@code ti-X} 不得 import {@code ti-Y} 的任何类（不只是 Mapper 与 Entity），因此也不存在跨模块
 * 共享的 DTO」；plan 2.6 的 S-02 同义。tasks.md 1.1.12 ① 只写了 {@code ..infra.mapper..} 与
 * {@code ..domain..}，是 S-02 的弱化表述——本类按上游（plan）实现，规则只会更严，不会放过违规。
 * tasks.md 的措辞已在 §变更记录登记为待回写项。
 *
 * <p><b>为什么排除测试类</b>：{@code ImportOption.DoNotIncludeTests}。Phase 2 起各模块
 * {@code src/test} 会与主源集同包（plan 2.6 的测试源集镜像），其中的 Mockito 替身必然要引用
 * {@code infra.mapper} 的类型来打桩；若把测试类纳入扫描，③ 会把「测试里 mock 了 Mapper」
 * 误判成「interfaces 依赖了 Mapper」。
 */
@AnalyzeClasses(packages = "com.njuit.ti", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    /** 六个业务模块（ti-common 与 ti-gateway 不在其列：前者允许被全体依赖，后者不得依赖任何业务模块）。 */
    private static final String[] BUSINESS_MODULES = {
            "com.njuit.ti.collection..",
            "com.njuit.ti.governance..",
            "com.njuit.ti.analysis..",
            "com.njuit.ti.resource..",
            "com.njuit.ti.report..",
            "com.njuit.ti.system..",
    };

    private static final String GATEWAY = "com.njuit.ti.gateway..";

    /**
     * ① 业务模块之间零类引用（plan 2.6 S-02、plan 4.1）。
     *
     * <p>逐模块断言「本模块不得依赖其余五个模块」。不能写成一条
     * {@code resideInAnyPackage(全部).should().dependOnClassesThat().resideInAnyPackage(全部)}——
     * 那样会把「同模块内类互相引用」也算违规，规则永远红。
     */
    @ArchTest
    static void businessModulesMustNotReferenceEachOther(JavaClasses classes) {
        for (String module : BUSINESS_MODULES) {
            noClasses()
                    .that().resideInAPackage(module)
                    .should().dependOnClassesThat().resideInAnyPackage(otherModulesOf(module))
                    .as("① S-02：业务模块之间零类引用——" + module + " 不得引用其余业务模块（plan 4.1）")
                    .check(classes);
        }
    }

    /** ② 网关不得依赖任何业务模块（plan 2.6 S-02、9.1 决定 0：网关独立进程，不与业务服务同进程）。 */
    @ArchTest
    static final ArchRule gatewayMustNotDependOnBusinessModules = noClasses()
            .that().resideInAPackage(GATEWAY)
            .should().dependOnClassesThat().resideInAnyPackage(BUSINESS_MODULES)
            .as("② 网关不得依赖任何业务模块（plan 2.6 S-02）");

    /** ③ 契约层不得直接依赖持久化层（plan 2.6 S-01：interfaces → application → domain，跳过 application 即违反）。 */
    @ArchTest
    static final ArchRule interfacesMustNotDependOnMappers = noClasses()
            .that().resideInAPackage("com.njuit.ti..interfaces..")
            .should().dependOnClassesThat().resideInAPackage("com.njuit.ti..infra.mapper..")
            .as("③ interfaces 不得直接依赖 infra.mapper，必须经 application（plan 2.6 S-01）");

    /**
     * ④ 除网关外不得出现响应式 Web 类型（tasks.md 1.1.12 ④）。
     *
     * <p>业务服务是 Servlet 栈（plan 9.1 决定 0：WebFlux 与 Servlet 不能同进程）。业务模块一旦引用
     * {@code org.springframework.web.reactive}（{@code WebClient}、{@code ServerWebExchange} 等），
     * 就把响应式栈拖进了 Servlet 进程，与 P-10 是同一类事故。业务侧的 {@code @RestController}
     * 属 {@code org.springframework.web.bind.annotation}，不在本规则射程内。
     */
    @ArchTest
    static final ArchRule onlyGatewayMayUseReactiveWeb = noClasses()
            .that().resideInAPackage("com.njuit.ti..")
            .and().resideOutsideOfPackage(GATEWAY)
            .should().dependOnClassesThat().resideInAPackage("org.springframework.web.reactive..")
            .as("④ 除网关外不得引用响应式 Web 类型 org.springframework.web.reactive（plan 9.1 决定 0）");

    /** ⑤a 出站调用（Feign）只出现在 infra.client（plan 2.6 S-06）。 */
    @ArchTest
    static final ArchRule feignOnlyInInfraClient = noClasses()
            .that().resideInAPackage("com.njuit.ti..")
            .and().resideOutsideOfPackage("com.njuit.ti..infra.client..")
            .should().dependOnClassesThat().resideInAPackage("org.springframework.cloud.openfeign..")
            .as("⑤ S-06：@FeignClient 只能出现在 infra.client（plan 2.6 S-06）");

    /** ⑤b 应用层只依赖 domain 端口，不依赖 Feign 适配器（plan 2.6 S-06）。 */
    @ArchTest
    static final ArchRule applicationMustNotDependOnInfraClient = noClasses()
            .that().resideInAPackage("com.njuit.ti..application..")
            .should().dependOnClassesThat().resideInAPackage("com.njuit.ti..infra.client..")
            .as("⑤ S-06：application 只依赖 domain/port，不得依赖 infra.client（plan 2.6 S-06）");

    /**
     * ⑥ 网关不得引用 {@code ti-common} 的 {@code web} 子包（P-10）。
     *
     * <p>该子包依赖 Servlet（{@code ApiResponse} 之外的 {@code GlobalExceptionHandler}、
     * {@code PageQuery} 都挂 servlet 类型），WebFlux 网关加载即冲突。网关只能复用
     * {@code common.security} 与 {@code common.enums}。
     */
    @ArchTest
    static final ArchRule gatewayMustNotDependOnCommonWeb = noClasses()
            .that().resideInAPackage(GATEWAY)
            .should().dependOnClassesThat().resideInAPackage("com.njuit.ti.common.web..")
            .as("⑥ 网关不得引用 ti-common 的 web 子包（含 Servlet 类型，P-10）");

    /** S-01（plan 2.6）：domain 不依赖任何外层，依赖方向单向。 */
    @ArchTest
    static final ArchRule domainMustNotDependOnOuterLayers = noClasses()
            .that().resideInAPackage("com.njuit.ti..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.njuit.ti..application..",
                    "com.njuit.ti..infra..",
                    "com.njuit.ti..interfaces..")
            .as("S-01：domain 不得依赖 application/infra/interfaces（plan 2.6 S-01）");

    /** S-01（plan 2.6）：application 不得反向依赖 interfaces。 */
    @ArchTest
    static final ArchRule applicationMustNotDependOnInterfaces = noClasses()
            .that().resideInAPackage("com.njuit.ti..application..")
            .should().dependOnClassesThat().resideInAPackage("com.njuit.ti..interfaces..")
            .as("S-01：application 不得依赖 interfaces（plan 2.6 S-01）");

    /**
     * S-03（plan 2.6）：domain 不出现持久化痕迹——{@code @TableName}、{@code @Mapper}、{@code IService}。
     *
     * <p>注解用字符串形式传类型名，避免 ArchUnit 提前解析 MyBatis-Plus 类（无该依赖的模块会
     * {@code NoClassDefFoundError}，与 P-13 同类）。
     */
    @ArchTest
    static final ArchRule domainMustBeFreeOfPersistenceTraces = noClasses()
            .that().resideInAPackage("com.njuit.ti..domain..")
            .should().beAnnotatedWith("com.baomidou.mybatisplus.annotation.TableName")
            .orShould().beAnnotatedWith("org.apache.ibatis.annotations.Mapper")
            .orShould().dependOnClassesThat()
                    .haveFullyQualifiedName("com.baomidou.mybatisplus.extension.service.IService")
            .as("S-03：domain 不得出现 @TableName / @Mapper / IService（plan 2.6 S-03）");

    private static String[] otherModulesOf(String module) {
        return Arrays.stream(BUSINESS_MODULES)
                .filter(candidate -> !candidate.equals(module))
                .toArray(String[]::new);
    }
}
