package com.njuit.ti.governance.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 归一建议匹配器（tasks 2.4.3 / 2.4.4 · REQ-05 · AC-06 · plan 5.2 / 10.2 表 3）。
 *
 * <p>按 plan 5.2 的 <b>三级顺序</b>匹配，<b>前一级命中就停</b>：精确名 → 别名 → 关键词。
 * 归一是人工动作（D-11），本类只产出「建议 + 依据」，<b>不写库</b>——写入只由 governance 的
 * 归一服务在人工确认后执行（plan 5.2「归一结果只能由 governance 服务写入」）。
 *
 * <p>三处刻意为之：
 * <ol>
 *   <li><b>未命中返回空列表，不做「最近项」兜底</b>。硬凑一个建议会诱导人工确认，把错误固化进
 *       岗位库，比不给建议坏得多；空列表就是「进待归一区」的信号（AC-06）；</li>
 *   <li><b>每条建议带 {@link MatchReason}</b>。界面要显示「因为匹配到别名『Java 开发』」，
 *       这是 plan 5.2 对「建议必须可解释」的硬要求。db-design DB-CUT-03 裁掉的是别名<b>表</b>，
 *       不是可解释性；本期别名与关键词由调用方注入（基线数据），本类不假定它们存在哪张表；</li>
 *   <li><b>关键词用「声明 + 包含」而不是相似度算法</b>。从名称自动切词需要维护一份词典或停用词表，
 *       而「工程师 / 专员 / 经理」这类通用后缀参与相似度会让「前端工程师」误配到
 *       「Java 开发工程师」——错配的代价落在紧缺统计上（plan 5.2 对编辑距离的同类警告）。
 *       声明式关键词没有这个失效模式，且仍可解释。</li>
 * </ol>
 */
public final class NormalizeMatcher {

    /**
     * 匹配依据。
     *
     * <p>来源<b>只有三种</b>（tasks 2.4.4 判据）。plan 10.2 表 3 把「归一后精确」单列一格，
     * 它不是第四种来源，仍是精确名——故用 {@link #normalizedEqual()} 布尔区分「字面相同」与
     * 「归一后等同」，而不是新增枚举值（新增会与「三来源」的判据冲突）。
     */
    public record MatchReason(Source source, String matchedTerm, boolean normalizedEqual) {

        public enum Source {
            /** 标准岗位名精确命中。 */
            EXACT,
            /** 命中标准岗位的别名。 */
            ALIAS,
            /** 命中标准岗位声明的关键词。 */
            KEYWORD
        }

        public MatchReason {
            if (source == null) {
                throw new IllegalArgumentException("匹配来源不能为空");
            }
            if (matchedTerm != null && matchedTerm.trim().isEmpty()) {
                matchedTerm = null;
            }
        }

        /** 可直接落到 {@code job_title.suggestion_reason} 的说明文本（db-design §6.2.1）。 */
        public String describe() {
            return switch (source) {
                case EXACT -> normalizedEqual
                        ? "归一后精确（大小写、全半角）：命中「" + matchedTerm + "」"
                        : "精确名";
                case ALIAS -> "别名「" + matchedTerm + "」";
                case KEYWORD -> "关键词「" + matchedTerm + "」";
            };
        }
    }

    /**
     * 候选标准岗位。
     *
     * <p>别名与关键词随候选注入，不在本类里假设它们落哪张表（别名表已由 DB-CUT-03 裁撤）。
     */
    public record Candidate(Long positionId, String name, List<String> aliases, List<String> keywords) {

        public Candidate {
            if (positionId == null) {
                throw new IllegalArgumentException("候选岗位 id 不能为空");
            }
            if (name == null || name.trim().isEmpty()) {
                throw new IllegalArgumentException("候选岗位名称不能为空");
            }
            if (aliases == null) {
                throw new IllegalArgumentException("候选别名集合不能为空（无别名请给空集合）");
            }
            if (keywords == null) {
                throw new IllegalArgumentException("候选关键词集合不能为空（无关键词请给空集合）");
            }
            name = name.trim();
            aliases = List.copyOf(aliases);
            keywords = List.copyOf(keywords);
        }

        /** 无别名、无关键词的候选（仅按精确名与自身名称匹配）。 */
        public Candidate(Long positionId, String name) {
            this(positionId, name, List.of(), List.of());
        }
    }

    /** 一条归一建议。 */
    public record Match(Long positionId, String positionName, MatchReason reason, double score) {

        public Match {
            if (positionId == null || positionName == null || reason == null) {
                throw new IllegalArgumentException("建议的岗位与依据不能为空");
            }
        }
    }

    /**
     * 产出归一建议。
     *
     * @param rawName    职位名称原文（{@code job_title.raw_name}，不可改写）
     * @param candidates 候选标准岗位；为空表示基线无岗位，返回空建议
     * @return 精确/别名命中时<b>至多一条</b>；关键词命中时按贴合度降序的多条；都不命中为空列表
     * @throws IllegalArgumentException 名称为空、候选集合为 {@code null}
     */
    public List<Match> suggest(String rawName, List<Candidate> candidates) {
        String normalized = requireName(rawName);
        if (candidates == null) {
            throw new IllegalArgumentException("候选岗位集合不能为空（无候选请给空集合）");
        }
        if (candidates.isEmpty()) {
            return List.of();
        }

        Match exact = matchExact(rawName, normalized, candidates);
        if (exact != null) {
            return List.of(exact);
        }
        Match alias = matchAlias(normalized, candidates);
        if (alias != null) {
            return List.of(alias);
        }
        return matchKeyword(normalized, candidates);
    }

    /**
     * 名称归一，<b>同时是 {@code std_position.name_norm} 的唯一算法</b>（UK-04）。
     *
     * <p>只做「同一名称的不同写法」：全角转半角、去全部空白、转小写。归一规则若在「入库算
     * {@code name_norm}」与「匹配时比较」两处各写一遍，迟早会漂移，届时精确匹配会静默失效
     * （不报错，只是从此都走关键词级）。
     *
     * <p><b>不做</b>同义词替换、去括号、去通用后缀——那些属于别名与关键词级，混进归一会让
     * 「归一后精确」失去意义。
     *
     * @throws IllegalArgumentException 归一后为空
     */
    public static String normalizeName(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("职位名称不能为空");
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch >= '\uFF01' && ch <= '\uFF5E') {
                ch = (char) (ch - 0xFEE0);          // 全角 ASCII → 半角
            } else if (ch == '\u3000') {
                ch = ' ';                            // 全角空格
            }
            if (Character.isWhitespace(ch)) {
                continue;
            }
            sb.append(Character.toLowerCase(ch));
        }
        String normalized = sb.toString();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("职位名称不能为空");
        }
        return normalized;
    }

    private static String requireName(String rawName) {
        return normalizeName(rawName);
    }

    /** 一级：精确名。字面相同与归一后等同都算，区别记在 {@code normalizedEqual}。 */
    private static Match matchExact(String rawName, String normalized, List<Candidate> candidates) {
        String raw = rawName.trim();
        for (Candidate candidate : candidates) {
            if (normalizeName(candidate.name()).equals(normalized)) {
                boolean literal = candidate.name().equals(raw);
                MatchReason reason = new MatchReason(MatchReason.Source.EXACT, candidate.name(), !literal);
                return new Match(candidate.positionId(), candidate.name(), reason, 1.0);
            }
        }
        return null;
    }

    /** 二级：别名。 */
    private static Match matchAlias(String normalized, List<Candidate> candidates) {
        for (Candidate candidate : candidates) {
            for (String alias : candidate.aliases()) {
                if (normalizeName(alias).equals(normalized)) {
                    MatchReason reason = new MatchReason(MatchReason.Source.ALIAS, alias, false);
                    return new Match(candidate.positionId(), candidate.name(), reason, 1.0);
                }
            }
        }
        return null;
    }

    /**
     * 三级：关键词。
     *
     * <p>单字关键词不参与匹配：中文职位名里单字（「师」「员」「工」）几乎必然误配，
     * 而这一级的输出会直接影响人工确认的选择。
     */
    private static List<Match> matchKeyword(String normalized, List<Candidate> candidates) {
        List<Match> matches = new ArrayList<>();
        for (Candidate candidate : candidates) {
            String best = null;
            for (String keyword : candidate.keywords()) {
                String nk = normalizeName(keyword);
                if (nk.length() < 2 || !normalized.contains(nk)) {
                    continue;
                }
                if (best == null || nk.length() > best.length()) {
                    best = nk;
                }
            }
            if (best != null) {
                double score = Math.round(best.length() * 100.0 / normalized.length()) / 100.0;
                matches.add(new Match(candidate.positionId(), candidate.name(),
                        new MatchReason(MatchReason.Source.KEYWORD, best, false), score));
            }
        }
        matches.sort(Comparator.comparingDouble(Match::score).reversed()
                .thenComparing(Match::positionId));
        return List.copyOf(matches);
    }
}
