package com.njuit.ti.common.dedup;

import com.njuit.ti.common.enums.SourceChannel;

import java.util.Locale;
import java.util.Optional;

/**
 * 发布帖判重键 {@code (来源渠道, 原始链接)}（tasks 2.4.2 的归一口径）。
 *
 * <p><b>为什么在 {@code ti-common}。</b>采集侧入库判重（2.4.2 {@code DuplicateJudge}）与治理侧
 * 重复检测（3.2.4 {@code DuplicateDetector}）都要按同一口径成键，而 ArchUnit ① 规定业务模块之间
 * 零类引用。口径只留一份：两侧都调本类，谁也不许再写一套「差不多」的归一——两套略微不同的归一
 * 会让同一个帖子在采集侧判重、在治理侧却「不重复」，且没有任何报错提示。
 *
 * <p><b>归一只做「同一链接的不同写法」</b>：去首尾空白、去片段（{@code #apply} 之类）、
 * scheme 与 host 小写、去默认端口、去末尾斜杠。<b>不动查询串</b>——query 常承载岗位标识，
 * 删了会把不同岗位合成一帖，属「错合」，比「少合」的代价大得多。
 *
 * <p><b>不可成键返回 {@link Optional#empty()}，不是「不重复」</b>：无链接（接口接入用外部记录号
 * 替代）或渠道缺失时键无法成形，调用方应直接入库/跳过判重，由唯一索引兜底（P-18）。
 *
 * <p>对应 tasks 2.4.2（原 {@code DuplicateJudge.Key}）、3.2.4。
 */
public record SourceKey(SourceChannel channel, String value) {

    public SourceKey {
        if (channel == null) {
            throw new IllegalArgumentException("判重键的来源渠道不能为空");
        }
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("判重键的取值不能为空");
        }
        value = value.trim();
    }

    /**
     * 按渠道与原始链接成键。
     *
     * @param channel 来源渠道；为 {@code null} 时返回空（无渠道无法成键）
     * @param rawUrl  原始链接；空白或 {@code null} 时返回空
     * @return 归一键；无法成键时为空
     */
    public static Optional<SourceKey> of(SourceChannel channel, String rawUrl) {
        if (channel == null) {
            return Optional.empty();
        }
        String normalized = normalizeUrl(rawUrl);
        return normalized == null ? Optional.empty() : Optional.of(new SourceKey(channel, normalized));
    }

    /**
     * 链接归一。保留查询串，理由见类注释。
     *
     * @return 归一后的链接；空白或 {@code null} 入参返回 {@code null}
     */
    private static String normalizeUrl(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        int fragment = s.indexOf('#');
        if (fragment >= 0) {
            s = s.substring(0, fragment);
        }
        int q = s.indexOf('?');
        String head = q >= 0 ? s.substring(0, q) : s;
        String query = q >= 0 ? s.substring(q) : "";

        int schemeSep = head.indexOf("://");
        if (schemeSep > 0) {
            String scheme = head.substring(0, schemeSep).toLowerCase(Locale.ROOT);
            String rest = head.substring(schemeSep + 3);
            int slash = rest.indexOf('/');
            String authority = (slash >= 0 ? rest.substring(0, slash) : rest).toLowerCase(Locale.ROOT);
            String path = slash >= 0 ? rest.substring(slash) : "";
            if ("http".equals(scheme) && authority.endsWith(":80")) {
                authority = authority.substring(0, authority.length() - 3);
            } else if ("https".equals(scheme) && authority.endsWith(":443")) {
                authority = authority.substring(0, authority.length() - 4);
            }
            head = scheme + "://" + authority + path;
        }

        while (head.endsWith("/") && !head.endsWith("://")) {
            head = head.substring(0, head.length() - 1);
        }
        return head + query;
    }
}
