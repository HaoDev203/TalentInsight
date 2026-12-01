package com.njuit.ti.governance.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.3：归一建议匹配（REQ-05 · AC-06 · plan 5.2 / 10.2 表 3）。
 *
 * <p>对齐 plan 10.2 表 3 的五种输入。三条口径不能凭感觉改：
 * <ul>
 *   <li><b>三级、且前一级命中就停</b>（plan 5.2）：精确名 &gt; 别名 &gt; 关键词。若三级都返回，
 *       精确命中的那条会和「关键词凑出来的」挤在一起，人工确认时反而更难选；</li>
 *   <li><b>建议必须可解释</b>（plan 5.2 末段、D-11）：每条建议都要能回答「凭什么推荐它」——
 *       命中的是别名还是关键词、归一后是否精确。db-design §12.7 DB-CUT-03 裁掉的是别名<b>表</b>，
 *       不是「可解释」这个要求本身；</li>
 *   <li><b>未命中返回空，不返回「最接近的一个」</b>（AC-06）：D-11 说系统只给建议、人工确认，
 *       硬塞一个错的建议比不给建议更坏——它会诱导确认，把错误固化进岗位库。</li>
 * </ul>
 */
@DisplayName("2.4.3 归一建议匹配（REQ-05 · AC-06 · plan 5.2 / 10.2 表 3）")
class NormalizeMatcherTest {

    private final NormalizeMatcher matcher = new NormalizeMatcher();

    /** 基线：一个精确 + 一条别名 + 两个关键词候选，覆盖 10.2 表 3 的前四行。 */
    private static final List<NormalizeMatcher.Candidate> BASELINE = List.of(
            new NormalizeMatcher.Candidate(1L, "Java 开发工程师",
                    List.of("Java开发", "Java工程师"), List.of("Java", "后端")),
            new NormalizeMatcher.Candidate(2L, "技术支持工程师",
                    List.of("售后技术支持"), List.of("技术支持")),
            new NormalizeMatcher.Candidate(3L, "售前咨询顾问",
                    List.of(), List.of("售前")));

    @Test
    @DisplayName("表 3 第 1 行：精确名命中 → 唯一建议，依据为「精确名」")
    void exactNameMatches() {
        List<NormalizeMatcher.Match> matches = matcher.suggest("Java 开发工程师", BASELINE);

        assertThat(matches).hasSize(1);
        NormalizeMatcher.Match best = matches.get(0);
        assertThat(best.positionId()).isEqualTo(1L);
        assertThat(best.positionName()).isEqualTo("Java 开发工程师");
        assertThat(best.reason().source()).isEqualTo(NormalizeMatcher.MatchReason.Source.EXACT);
        assertThat(best.reason().normalizedEqual()).isFalse();
        assertThat(best.reason().describe()).isEqualTo("精确名");
        assertThat(best.score()).isEqualTo(1.0);
    }

    @Nested
    @DisplayName("表 3 第 3 行：归一后精确（大小写、全半角、空白）")
    class NormalizedExact {

        @Test
        @DisplayName("大写、全角、全角空格、多余空白都归一到同一个标准岗位")
        void caseAndWidthVariantsAreExact() {
            for (String variant : List.of(
                    "JAVA 开发工程师",
                    "java开发工程师",
                    "Ｊａｖａ　开发工程师",
                    "  Java  开发工程师  ")) {
                List<NormalizeMatcher.Match> matches = matcher.suggest(variant, BASELINE);

                assertThat(matches).as("变体 %s 应命中同一岗位", variant).hasSize(1);
                assertThat(matches.get(0).positionId()).isEqualTo(1L);
                assertThat(matches.get(0).reason().source())
                        .isEqualTo(NormalizeMatcher.MatchReason.Source.EXACT);
                // 来源仍是「精确名」，只是不是字面相等 —— 界面上要能区分这两种情况
                assertThat(matches.get(0).reason().normalizedEqual()).isTrue();
                assertThat(matches.get(0).reason().describe()).startsWith("归一后精确");
            }
        }

        @Test
        @DisplayName("归一函数与 name_norm 同源：同一函数算出的两个名字，归一后必然相等")
        void normalizeNameIsTheSingleDefinition() {
            assertThat(NormalizeMatcher.normalizeName("Ｊａｖａ　开发工程师"))
                    .isEqualTo(NormalizeMatcher.normalizeName("Java 开发工程师"))
                    .isEqualTo("java开发工程师");
        }
    }

    @Test
    @DisplayName("表 3 第 2 行：别名命中 → 依据写明命中的是哪一条别名")
    void aliasMatches() {
        List<NormalizeMatcher.Match> matches = matcher.suggest("Java开发", BASELINE);

        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).positionId()).isEqualTo(1L);
        assertThat(matches.get(0).reason().source()).isEqualTo(NormalizeMatcher.MatchReason.Source.ALIAS);
        assertThat(matches.get(0).reason().matchedTerm()).isEqualTo("Java开发");
        assertThat(matches.get(0).reason().describe()).isEqualTo("别名「Java开发」");
    }

    @Test
    @DisplayName("表 3 第 4 行：无匹配 → 空建议进待归一区，不返回「最接近的一个」")
    void noMatchReturnsEmpty() {
        // 基线里没有任何前端相关岗位：此时必须返回空，而不是把「Java 开发工程师」当最近项塞回来
        assertThat(matcher.suggest("前端工程师", BASELINE)).isEmpty();
        assertThat(matcher.suggest("会计", BASELINE)).isEmpty();
    }

    @Test
    @DisplayName("表 3 第 5 行：关键词命中多条 → 候选列表按分排序，各带命中关键词")
    void keywordReturnsRankedCandidates() {
        List<NormalizeMatcher.Match> matches = matcher.suggest("售前技术支持", BASELINE);

        assertThat(matches).hasSize(2);
        assertThat(matches).allSatisfy(m ->
                assertThat(m.reason().source()).isEqualTo(NormalizeMatcher.MatchReason.Source.KEYWORD));
        // 「技术支持」4 字命中 > 「售前」2 字命中
        assertThat(matches.get(0).positionId()).isEqualTo(2L);
        assertThat(matches.get(0).reason().matchedTerm()).isEqualTo("技术支持");
        assertThat(matches.get(0).reason().describe()).isEqualTo("关键词「技术支持」");
        assertThat(matches.get(1).positionId()).isEqualTo(3L);
        assertThat(matches.get(1).reason().matchedTerm()).isEqualTo("售前");
        assertThat(matches.get(0).score()).isGreaterThan(matches.get(1).score());
    }

    @Nested
    @DisplayName("前一级命中就停（plan 5.2）")
    class LevelsStopAtFirstHit {

        @Test
        @DisplayName("精确名压过别名：同一名字既是 A 的精确名又是 B 的别名时，只返回 A")
        void exactBeatsAlias() {
            List<NormalizeMatcher.Candidate> baseline = List.of(
                    new NormalizeMatcher.Candidate(9L, "后端开发工程师", List.of("Java 开发工程师"), List.of()),
                    new NormalizeMatcher.Candidate(1L, "Java 开发工程师", List.of(), List.of()));

            List<NormalizeMatcher.Match> matches = matcher.suggest("Java 开发工程师", baseline);

            assertThat(matches).hasSize(1);
            assertThat(matches.get(0).positionId()).isEqualTo(1L);
            assertThat(matches.get(0).reason().source()).isEqualTo(NormalizeMatcher.MatchReason.Source.EXACT);
        }

        @Test
        @DisplayName("别名压过关键词：别名命中后不再返回关键词候选")
        void aliasStopsKeyword() {
            List<NormalizeMatcher.Candidate> baseline = List.of(
                    new NormalizeMatcher.Candidate(1L, "Java 开发工程师（后端）", List.of("JAVA开发"), List.of()),
                    new NormalizeMatcher.Candidate(2L, "Java 开发工程师", List.of(), List.of("Java")));

            List<NormalizeMatcher.Match> matches = matcher.suggest("JAVA开发", baseline);

            assertThat(matches).hasSize(1);
            assertThat(matches.get(0).positionId()).isEqualTo(1L);
            assertThat(matches.get(0).reason().source()).isEqualTo(NormalizeMatcher.MatchReason.Source.ALIAS);
        }

        @Test
        @DisplayName("同分按岗位 id 升序，保证同一输入的建议顺序稳定（人工改选率才有意义）")
        void equalScoreIsOrderedByPositionId() {
            List<NormalizeMatcher.Candidate> baseline = List.of(
                    new NormalizeMatcher.Candidate(8L, "技术支持专员", List.of(), List.of("技术支持")),
                    new NormalizeMatcher.Candidate(2L, "技术支持工程师", List.of(), List.of("技术支持")));

            List<NormalizeMatcher.Match> matches = matcher.suggest("技术支持", baseline);

            assertThat(matches).extracting(NormalizeMatcher.Match::positionId).containsExactly(2L, 8L);
        }
    }

    @Nested
    @DisplayName("输入与候选的边界")
    class Boundaries {

        @Test
        @DisplayName("职位名为空 → IAE（业务数据缺失不是 500）")
        void blankRawNameRejected() {
            assertThatThrownBy(() -> matcher.suggest(null, BASELINE))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> matcher.suggest("   ", BASELINE))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("候选集合为 null → IAE；为空 → 空建议（基线为空是合法状态，不是错误）")
        void candidateCollectionBoundary() {
            assertThatThrownBy(() -> matcher.suggest("Java 开发工程师", null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(matcher.suggest("Java 开发工程师", List.of())).isEmpty();
        }

        @Test
        @DisplayName("候选自身的名称为空、别名集合为 null → IAE，不静默跳过")
        void candidateValidation() {
            assertThatThrownBy(() -> new NormalizeMatcher.Candidate(1L, "  ", List.of(), List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new NormalizeMatcher.Candidate(null, "Java 开发工程师", List.of(), List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new NormalizeMatcher.Candidate(1L, "Java 开发工程师", null, List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("空别名/空关键词是常态：两参构造即可，缺省为空集合")
        void candidateWithoutAliasesOrKeywords() {
            NormalizeMatcher.Candidate bare = new NormalizeMatcher.Candidate(5L, "数据标注员");

            assertThat(bare.aliases()).isEmpty();
            assertThat(bare.keywords()).isEmpty();
            assertThat(matcher.suggest("数据标注员", List.of(bare))).hasSize(1);
        }
    }
}
