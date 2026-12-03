package com.njuit.ti.arch;

import com.njuit.ti.analysis.infra.client.FeignSkillExtractStateWriter;
import com.njuit.ti.analysis.infra.client.dto.ExtractStateWriteRequest;
import com.njuit.ti.collection.interfaces.PostController;
import com.njuit.ti.collection.interfaces.dto.ExtractStateWriteBackRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.8.7 抽取状态回写契约（tasks 5.8.7；SCN-01、AC-03、plan 6.1/6.2、E-02）。
 *
 * <p><b>纯反射比对，不启第二个 Spring 上下文、不连库、不发 HTTP。</b>
 * 客户端 {@link FeignSkillExtractStateWriter}（ti-analysis）与服务端
 * {@link PostController}（ti-collection）分属两个进程，真实联调要起两个服务，超出课程项目的
 * 集成测试基线；而绝大多数跨服务故障其实是<b>路径 / HTTP 方法 / 报文字段漂移</b>，
 * 这些用反射就能挡住。ti-arch-test 的 pom 以 test scope 依赖全部业务模块，因此可以
 * 同时引用两端，而业务模块之间仍保持「零类引用」（S-02，由 {@code ArchitectureTest} 守）。
 *
 * <p>判据（SDD 5.8.7）：路径去掉 {@code /api/v1} 前缀后相等、HTTP 方法相等、
 * 报文字段名集合<b>恰好四个</b>——多一个 {@code extractAt} 也算漂移（它是服务端置的事实，
 * 不信任调用方时钟）。另把四字段的类型对齐逐一点明：
 * {@code nextRetryAt} 客户端是 ISO-8601 {@code String}、服务端是 {@link LocalDateTime}，
 * 这是 JSON 层的刻意映射，不是漂移，故断言「字段名一致 + 各自类型被钉住」而非强求类型相同。
 *
 * <p>对应 tasks 5.8.7。
 */
@DisplayName("5.8.7 抽取状态回写契约（Feign ↔ PostController · 纯反射）")
class ExtractWriteBackContractIT {

    private static final String API_PREFIX = "/api/v1";
    private static final String EXPECTED_PATH = "/collection/posts/skill-extract-status";
    private static final String REQUEST_BODY = "org.springframework.web.bind.annotation.RequestBody";
    private static final List<String> FOUR_FIELDS =
            List.of("postId", "state", "retryCount", "nextRetryAt");

    @Test
    @DisplayName("① 路径与 HTTP 方法一致：Feign 的 PUT 全路径 == Controller 类级+方法级路径")
    void pathsAndHttpMethodMatch() throws Exception {
        FeignClient feign = FeignSkillExtractStateWriter.class.getAnnotation(FeignClient.class);
        assertThat(feign).isNotNull();
        assertThat(feign.name()).as("S-06：按服务名调用 ti-collection").isEqualTo("ti-collection");

        PutMapping clientPut = clientSend().getAnnotation(PutMapping.class);
        assertThat(clientPut).as("客户端 send 必须是 PUT").isNotNull();

        RequestMapping classMapping = PostController.class.getAnnotation(RequestMapping.class);
        assertThat(classMapping).isNotNull();
        PutMapping serverPut = serverMethod().getAnnotation(PutMapping.class);
        assertThat(serverPut).as("服务端回写端点必须是 PUT（不是 POST/GET）").isNotNull();

        String clientPath = sole(clientPut.value());
        String serverPath = sole(classMapping.value()) + sole(serverPut.value());
        assertThat(serverPath)
                .as("类级 @RequestMapping + 方法级 @PutMapping 必须拼成客户端的 @PutMapping")
                .isEqualTo(clientPath);
        assertThat(stripApiPrefix(clientPath)).isEqualTo(EXPECTED_PATH);
        assertThat(stripApiPrefix(serverPath)).isEqualTo(EXPECTED_PATH);
    }

    @Test
    @DisplayName("② 报文字段名集合恰好四个：两端 Item + 顶层 items 逐一对齐")
    void payloadHasExactlyFourMatchingFields() {
        assertThat(recordFields(ExtractStateWriteRequest.Item.class))
                .containsExactlyElementsOf(FOUR_FIELDS);
        assertThat(recordFields(ExtractStateWriteBackRequest.Item.class))
                .containsExactlyElementsOf(FOUR_FIELDS);
        assertThat(recordFields(ExtractStateWriteRequest.class)).containsExactly("items");
        assertThat(recordFields(ExtractStateWriteBackRequest.class)).containsExactly("items");
    }

    @Test
    @DisplayName("③ 两端都以 @RequestBody 承载报文，且入参类型正是各自的 DTO")
    void bothSidesUseRequestBodyWithMatchingDto() throws Exception {
        Method client = clientSend();
        Method server = serverMethod();

        assertThat(client.getParameterTypes()).containsExactly(ExtractStateWriteRequest.class);
        assertThat(annotationsOf(client, 0)).contains(REQUEST_BODY);
        assertThat(server.getParameterTypes())
                .containsExactly(String.class, ExtractStateWriteBackRequest.class);
        assertThat(annotationsOf(server, 1)).contains(REQUEST_BODY);
    }

    @Test
    @DisplayName("④ 四字段类型对齐：前三个严格一致，nextRetryAt 为 String ↔ LocalDateTime 的 JSON 映射")
    void fourFieldsAlignAcrossTheWire() {
        Class<?> clientItem = ExtractStateWriteRequest.Item.class;
        Class<?> serverItem = ExtractStateWriteBackRequest.Item.class;

        for (String field : List.of("postId", "state", "retryCount")) {
            assertThat(componentType(clientItem, field))
                    .as("%s 两端类型必须一致", field)
                    .isEqualTo(componentType(serverItem, field));
        }
        assertThat(componentType(clientItem, "postId")).isEqualTo(long.class);
        assertThat(componentType(clientItem, "state")).isEqualTo(String.class);
        assertThat(componentType(clientItem, "retryCount")).isEqualTo(int.class);

        assertThat(componentType(clientItem, "nextRetryAt"))
                .as("客户端按 ISO-8601 字符串发出（null = 转人工）")
                .isEqualTo(String.class);
        assertThat(componentType(serverItem, "nextRetryAt"))
                .as("服务端由 Jackson 反序列化成 LocalDateTime")
                .isEqualTo(LocalDateTime.class);
    }

    // ------------------------------------------------------------------ 反射辅助

    private static Method clientSend() throws NoSuchMethodException {
        return FeignSkillExtractStateWriter.class.getMethod("send", ExtractStateWriteRequest.class);
    }

    private static Method serverMethod() throws NoSuchMethodException {
        return PostController.class.getMethod("writeBackExtractState",
                String.class, ExtractStateWriteBackRequest.class);
    }

    private static String sole(String[] values) {
        assertThat(values).hasSize(1);
        return values[0];
    }

    private static String stripApiPrefix(String path) {
        return path.startsWith(API_PREFIX) ? path.substring(API_PREFIX.length()) : path;
    }

    private static List<String> recordFields(Class<?> type) {
        assertThat(type.isRecord()).as("%s 必须是 record 报文模型", type.getSimpleName()).isTrue();
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).toList();
    }

    private static Class<?> componentType(Class<?> record, String name) {
        return Arrays.stream(record.getRecordComponents())
                .filter(component -> component.getName().equals(name))
                .findFirst().orElseThrow(() -> new AssertionError(record + " 缺少字段 " + name))
                .getType();
    }

    private static List<String> annotationsOf(Method method, int parameterIndex) {
        return Arrays.stream(method.getParameterAnnotations()[parameterIndex])
                .map(annotation -> annotation.annotationType().getName())
                .toList();
    }
}
