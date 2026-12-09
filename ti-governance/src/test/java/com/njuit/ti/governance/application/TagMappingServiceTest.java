package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.MappingBaseline;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.InMemorySkillTagRepository;
import com.njuit.ti.governance.infra.llm.FakeLlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 标签映射建议与人工确认（tasks 3.4.5/3.4.6；SCN-04、REQ-15/16、AC-20/21/54/55、BI-10、DC-06）。
 *
 * <p>四条主线：① 精确词形（归一后）直接给建议、**不调模型**；② 模型只能从课程标签候选里选，
 * 编造 id 整条丢弃；③ 建议不等于映射——`mapped_to_id` 只在人工确认时写；
 * ④ 方向只能外部→课程，反向与同类都报 40001。词表由构造注入（导入数据），代码里无字面词表。
 */
class TagMappingServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T02:00:00Z"), ZoneOffset.UTC);

    private InMemorySkillTagRepository repository;
    private FakeLlmClient llm;
    private TagMappingService service;

    @BeforeEach
    void setUp() {
        repository = new InMemorySkillTagRepository();
        llm = new FakeLlmClient();
        // 基线来自导入数据，不在服务里内置词表。
        List<MappingBaseline> baseline = List.of(
                new MappingBaseline("SpringBoot2.x", 301L),
                new MappingBaseline("K8s", 303L),
                new MappingBaseline("Java", 301L));
        service = new TagMappingService(repository, llm, baseline, CLOCK);
    }

    private SkillTag course(long id, String name) {
        return repository.insertWithId(id, name, TagType.COURSE);
    }

    @Test
    @DisplayName("归一名精确相等：直接建议，不调模型")
    void exactNameSkipsModel() {
        SkillTag external = repository.insert(tag("ＪＡＶＡ", TagType.EXTERNAL));
        course(301L, "Java语言");

        List<TagMappingService.MappingSuggestion> suggestions = service.suggest(10).suggestions();

        assertThat(suggestions).singleElement().satisfies(s -> {
            assertThat(s.targetTagId()).isEqualTo(301L);
            assertThat(s.reason()).contains("精确");
            assertThat(s.lowConfidence()).isFalse();
        });
        assertThat(llm.callCount()).isZero();
        assertThat(external.isMapped()).isFalse();
    }

    @Test
    @DisplayName("模型建议在课程候选内 → 落建议列，但 mapped_to_id 仍为空（AC-55）")
    void suggestionIsNotMapping() {
        SkillTag external = repository.insert(tag("SpringBoot", TagType.EXTERNAL));
        course(301L, "Spring Boot");
        llm.returning("""
                {"items":[{"tagId":%d,"name":"SpringBoot2.x","decision":"suggest",
                  "candidates":[{"targetTagId":301,"confidence":0.91,"reason":"具体版本写法"}],
                  "splitHint":false}]}
                """.formatted(external.id()));

        List<TagMappingService.MappingSuggestion> suggestions = service.suggest(10).suggestions();

        assertThat(suggestions).singleElement().satisfies(s -> {
            assertThat(s.targetTagId()).isEqualTo(301L);
            assertThat(s.confidence()).isEqualTo(0.91);
            assertThat(s.decision()).isEqualTo("suggest");
        });
        assertThat(repository.suggestionOf(external.id())).isPresent();
        assertThat(repository.findById(external.id()).orElseThrow().isMapped()).isFalse();
        assertThat(repository.findUnmappedExternal(0, 10).items()).hasSize(1);
    }

    @Test
    @DisplayName("模型编造的目标 id 整条丢弃，不落建议（ai-prompts §2.4 最危险一类）")
    void fabricatedTargetDropped() {
        repository.insert(tag("K8s简称", TagType.EXTERNAL));
        course(303L, "容器化部署");
        llm.returning("""
                {"items":[{"tagId":1,"name":"K8s","decision":"suggest",
                  "candidates":[{"targetTagId":9999,"confidence":0.99,"reason":"编造"}],
                  "splitHint":false}]}
                """);

        assertThat(service.suggest(10).suggestions()).singleElement()
                .satisfies(s -> assertThat(s.targetTagId()).isNull());
    }

    @Test
    @DisplayName("低置信度只给建议并标低置信，不默认选中")
    void lowConfidenceIsMarked() {
        repository.insert(tag("K8s简称", TagType.EXTERNAL));
        course(303L, "容器化部署");
        llm.returning("""
                {"items":[{"tagId":1,"name":"K8s","decision":"suggest",
                  "candidates":[{"targetTagId":303,"confidence":0.42,"reason":"拿不准"}],
                  "splitHint":false}]}
                """);

        assertThat(service.suggest(10).suggestions()).singleElement()
                .satisfies(s -> assertThat(s.lowConfidence()).isTrue());
    }

    @Test
    @DisplayName("非技能词与需拆分词都不给映射建议（不硬塞）")
    void nonSkillAndSplitAreNotMapped() {
        repository.insert(tag("吃苦耐劳", TagType.EXTERNAL));
        repository.insert(tag("Java和Spring Cloud", TagType.EXTERNAL));
        course(301L, "Spring Boot");
        llm.returning("""
                {"items":[
                  {"tagId":1,"name":"吃苦耐劳","decision":"not_a_skill","candidates":[],"splitHint":false},
                  {"tagId":2,"name":"Java和Spring Cloud","decision":"suggest","candidates":[],"splitHint":true}
                ]}
                """);

        assertThat(service.suggest(10).suggestions())
                .allSatisfy(s -> assertThat(s.targetTagId()).isNull());
    }

    @Test
    @DisplayName("模型不可用：结果带原因、不写建议，不抛异常")
    void unavailableReturnsReason() {
        repository.insert(tag("K8s简称", TagType.EXTERNAL));
        course(303L, "容器化部署");
        llm.failing("timeout:trace-2");

        TagMappingService.SuggestionBatch batch = service.suggest(10);

        assertThat(batch.suggestions()).isEmpty();
        assertThat(batch.reason()).contains("trace-2");
        assertThat(llm.callCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("T-02 请求携带 prompts/T-02.md 正文，不再传空串（plan 5.3.1 偏差关闭）")
    void promptBodyIsSentToModel() {
        repository.insert(tag("SpringBoot", TagType.EXTERNAL));
        course(301L, "Spring Boot");
        llm.returning("{\"items\":[]}");

        service.suggest(10);

        assertThat(llm.callCount()).isEqualTo(1);
        assertThat(llm.promptTexts()).singleElement()
                .as("空正文会让客户端直接降级，模型等于没收到这份模板")
                .satisfies(text -> assertThat(text).isNotBlank().contains("courseTags"));
    }

    @Test
    @DisplayName("人工确认外部→课程：写 mapped_to_id 与确认人，之后不再进未映射队列")
    void confirmWritesMapping() {
        SkillTag external = repository.insert(tag("SpringBoot2.x", TagType.EXTERNAL));
        SkillTag target = course(301L, "Spring Boot");

        service.confirm(external.id(), target.id(), 9L);

        SkillTag reloaded = repository.findById(external.id()).orElseThrow();
        assertThat(reloaded.mappedToId()).isEqualTo(target.id());
        assertThat(reloaded.mapConfirmedBy()).isEqualTo(9L);
        assertThat(reloaded.mapConfirmedAt()).isNotNull();
        assertThat(repository.findUnmappedExternal(0, 10).items()).isEmpty();
    }

    @Test
    @DisplayName("同一外部标签二次确认返回 40901（人工改选不覆盖已确认结果）")
    void secondConfirmRejected() {
        SkillTag external = repository.insert(tag("K8s简称", TagType.EXTERNAL));
        SkillTag target = course(303L, "容器化部署");
        service.confirm(external.id(), target.id(), 9L);

        assertThatThrownBy(() -> service.confirm(external.id(), target.id(), 8L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    @Test
    @DisplayName("反方向（课程→外部）抛 40001，不是状态冲突")
    void reverseDirectionRejected() {
        SkillTag external = repository.insert(tag("K8s简称", TagType.EXTERNAL));
        SkillTag target = course(303L, "容器化部署");

        assertThatThrownBy(() -> service.confirm(target.id(), external.id(), 9L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("基线词表从入参整批导入，服务内无硬编码词表")
    void importsBaselineFromInput() {
        service.importBaseline(List.of(
                new SkillTag(null, "Spring Boot", TagType.COURSE, TagDimension.TOOL,
                        TagCreatedSource.COURSE_MAINTAINED),
                new SkillTag(null, "容器化部署", TagType.COURSE, TagDimension.SKILL,
                        TagCreatedSource.COURSE_MAINTAINED)));

        assertThat(repository.findCourseTags(10)).hasSize(2);
    }

    private static SkillTag tag(String name, TagType type) {
        return new SkillTag(null, name, type, TagDimension.SKILL, TagCreatedSource.EXTRACTED);
    }
}
