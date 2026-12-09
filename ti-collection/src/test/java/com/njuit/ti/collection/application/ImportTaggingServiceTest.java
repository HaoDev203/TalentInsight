package com.njuit.ti.collection.application;

import com.njuit.ti.collection.infra.po.SkillTagRefPO;
import com.njuit.ti.common.infra.llm.ExtractResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.3.8 导入期打标（T-07；REQ-50、AC-72/73、BI-13）。
 *
 * <p><b>本类守的是「三种状态不许合并」</b>：命中、未命中、未打标。前两者是结论，
 * 后者是故障；把它们压成同一个空值，界面上就分不出「AI 认为无关」与「AI 根本没跑」。
 */
@DisplayName("5.3.8 导入期打标（v4.91）")
class ImportTaggingServiceTest {

    private static final SkillTagRefPO JAVA = ref(1L, "Java", "技能");
    private static final SkillTagRefPO MYSQL = ref(2L, "MySQL", "工具");
    private static final SkillTagRefPO SPRING = ref(3L, "Spring Boot", "技能");

    @Test
    @DisplayName("命中：候选集内的标签按 name 反查成 id")
    void hitsInsideCandidateSet() {
        ImportTaggingService service = service("""
                {"items":[{"id":1,"tags":[{"name":"Java","evidence":"熟练掌握 Java"}]}]}
                """, new AtomicInteger(), List.of(JAVA, MYSQL, SPRING));

        Map<Integer, ImportTaggingService.RowTags> result = service.tag(List.of(item(1)));

        ImportTaggingService.RowTags row = result.get(1);
        assertThat(row.failed()).isFalse();
        assertThat(row.hit()).isTrue();
        assertThat(row.hits()).singleElement()
                .satisfies(hit -> {
                    assertThat(hit.tagId()).isEqualTo(1L);
                    assertThat(hit.name()).isEqualTo("Java");
                    assertThat(hit.evidence()).isEqualTo("熟练掌握 Java");
                });
        assertThat(row.tagNames()).isEqualTo("Java");
    }

    @Test
    @DisplayName("越界：候选集之外的词一律丢弃，不落库（BI-13）")
    void dropsTagsOutsideCandidateSet() {
        ImportTaggingService service = service("""
                {"items":[{"id":1,"tags":[{"name":"Rust"},{"name":"Java"}]}]}
                """, new AtomicInteger(), List.of(JAVA, MYSQL, SPRING));

        ImportTaggingService.RowTags row = service.tag(List.of(item(1))).get(1);

        // Rust 不在候选集：丢弃，但剩下的 Java 照常命中——不是整行作废
        assertThat(row.hits()).extracting(ImportTaggingService.TagHit::name).containsExactly("Java");
    }

    @Test
    @DisplayName("未命中：模型返回空数组是「判定为无关」，不是失败")
    void emptyTagsMeanNoMatchNotFailure() {
        ImportTaggingService service = service("""
                {"items":[{"id":1,"tags":[]}]}
                """, new AtomicInteger(), List.of(JAVA));

        ImportTaggingService.RowTags row = service.tag(List.of(item(1))).get(1);

        assertThat(row.failed()).isFalse();
        assertThat(row.hit()).isFalse();
        assertThat(row.tagNames()).isNull();
    }

    @Test
    @DisplayName("去重与截断：同帖重复按标签去重，超 8 条截断")
    void dedupesAndTruncates() {
        List<SkillTagRefPO> candidates = candidates(10);
        StringBuilder tags = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            if (i > 0) {
                tags.append(',');
            }
            tags.append("{\"name\":\"标签").append(i).append("\"}");
        }
        // 第 0 条重复一次，用来验去重
        String json = "{\"items\":[{\"id\":1,\"tags\":[" + tags + ",{\"name\":\"标签0\"}]}]}";

        ImportTaggingService service = service(json, new AtomicInteger(), candidates);
        ImportTaggingService.RowTags row = service.tag(List.of(item(1))).get(1);

        assertThat(row.hits()).hasSize(ImportTaggingService.MAX_TAGS_PER_ROW);
        assertThat(row.hits()).extracting(ImportTaggingService.TagHit::name).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("模型不可用：每一行都带原因，且不是「未命中」")
    void unavailableModelMarksEveryRow() {
        ImportTaggingService service = new ImportTaggingService(
                request -> ExtractResult.unavailable("连接超时"),
                () -> List.of(JAVA));

        Map<Integer, ImportTaggingService.RowTags> result =
                service.tag(List.of(item(1), item(2), item(3)));

        assertThat(result).hasSize(3);
        assertThat(result.values()).allSatisfy(row -> {
            assertThat(row.failed()).isTrue();
            assertThat(row.error()).contains("模型不可用").contains("连接超时");
            assertThat(row.tagNames()).isNull();
        });
    }

    @Test
    @DisplayName("候选集为空：一次模型都不调，逐行记原因")
    void emptyCandidateSetSkipsModel() {
        AtomicInteger calls = new AtomicInteger();
        ImportTaggingService service = service("{}", calls, List.of());

        Map<Integer, ImportTaggingService.RowTags> result = service.tag(List.of(item(1), item(2)));

        assertThat(calls.get()).isZero();
        assertThat(result.values()).allSatisfy(row -> {
            assertThat(row.failed()).isTrue();
            assertThat(row.error()).contains("候选集为空");
        });
    }

    @Test
    @DisplayName("模型漏行：按未打标记，不当作未命中")
    void missingRowIsFailure() {
        ImportTaggingService service = service("""
                {"items":[]}
                """, new AtomicInteger(), List.of(JAVA));

        ImportTaggingService.RowTags row = service.tag(List.of(item(1))).get(1);

        assertThat(row.failed()).isTrue();
        assertThat(row.error()).contains("模型未返回该行");
    }

    private static ImportTaggingService service(String response, AtomicInteger calls,
                                                List<SkillTagRefPO> candidates) {
        return new ImportTaggingService(
                request -> {
                    calls.incrementAndGet();
                    return ExtractResult.ok(response);
                },
                () -> candidates);
    }

    private static ImportTaggingService.Item item(int rowNo) {
        return new ImportTaggingService.Item(rowNo, "Java 后端开发工程师",
                "岗位职责：负责后端服务开发。任职要求：熟练掌握 Java 与 Spring Boot，熟悉 MySQL。");
    }

    private static List<SkillTagRefPO> candidates(int size) {
        List<SkillTagRefPO> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(ref(100L + i, "标签" + i, "技能"));
        }
        return list;
    }

    private static SkillTagRefPO ref(long id, String name, String category) {
        SkillTagRefPO po = new SkillTagRefPO();
        po.id = id;
        po.name = name;
        po.nameNorm = name.toLowerCase();
        po.category = category;
        return po;
    }
}
