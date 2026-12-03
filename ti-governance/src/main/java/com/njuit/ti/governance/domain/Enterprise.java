package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.Track;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;

/**
 * 企业（spec 附录 B.1、db-design §6.2.1 {@code ent_enterprise}）。
 *
 * <p>领域模型，**不是 ORM 实体**：无 {@code @Data}、无 {@code @TableName}（plan 3.8）。
 * 与表结构的映射在基础设施层另行完成，领域层只承载业务不变量，
 * 这样换存储、换框架都不必回头改这里。
 *
 * <p>三条不变量在构造期落下：
 * <ol>
 *   <li>名称归一后唯一——归一函数 {@link #normalizeName(String)} 把全半角与大小写抹平，
 *       唯一性本身靠仓储层查询 + 数据库唯一索引，领域层只保证「同一名称归一出同一个键」；</li>
 *   <li>信用代码可空，填写即必须 18 位（{@code ck_ent_06}）；</li>
 *   <li>所在省限定中国大陆 31 个省级行政区（{@code ck_ent_01}；v2.4 由长三角四地放宽，
 *       见 spec D-36），用 {@link Province} 枚举把约束前移到类型层。</li>
 * </ol>
 *
 * <p>{@code ent_enterprise.is_internal}（校内企业标记）未建模：它由 DB-TBD-03 / DBCR-03
 * 登记为「待裁决的归纳字段」，spec 附录 B.1 并未列出。等该待定项裁决后再补，避免把
 * 未定口径写进领域模型。
 *
 * <p>对应 tasks 2.2.1 / 2.2.2。
 */
public final class Enterprise {

    private final Long id;
    private final String name;
    private final String creditCode;
    private final Province province;
    private final String city;
    private final Track track;
    private final LocalDateTime firstSeenAt;
    private final SourceChannel sourceChannel;

    public Enterprise(Long id, String name, String creditCode, Province province, String city,
                      Track track, LocalDateTime firstSeenAt, SourceChannel sourceChannel) {
        this.id = id;
        this.name = requireText(name, "企业名称");
        this.creditCode = checkCreditCode(creditCode);
        this.province = Objects.requireNonNull(province, "所在省不能为空");
        this.city = requireText(city, "所在市");
        this.track = track;
        this.firstSeenAt = Objects.requireNonNull(firstSeenAt, "首次入库时间不能为空");
        this.sourceChannel = Objects.requireNonNull(sourceChannel, "数据来源不能为空");
    }

    /**
     * 名称归一：NFKC（全角转半角）→ 去首尾空白 → 压缩连续空白 → 转小写。
     *
     * <p>用 {@link Normalizer.Form#NFKC} 而不是手工替换全角字符表：NFKC 覆盖全角字母、
     * 数字、标点的完整映射，手写表迟早漏一种。转小写用 {@link Locale#ROOT}，
     * 避免土耳其语等区域下 {@code I} 的小写结果不同导致同一名称归一出两个键。
     */
    public static String normalizeName(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("企业名称不能为空");
        }
        return Normalizer.normalize(raw, Normalizer.Form.NFKC)
                .trim()
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
    }

    public Long id() {
        return id;
    }

    public String name() {
        return name;
    }

    /** 归一后的名称，供唯一性比较使用。 */
    public String normalizedName() {
        return normalizeName(name);
    }

    public String creditCode() {
        return creditCode;
    }

    public Province province() {
        return province;
    }

    public String city() {
        return city;
    }

    /** 可为 {@code null}：{@code null} = 未判定，与「其他」严格区分。 */
    public Track track() {
        return track;
    }

    public LocalDateTime firstSeenAt() {
        return firstSeenAt;
    }

    public SourceChannel sourceChannel() {
        return sourceChannel;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + "不能为空");
        }
        return value.trim();
    }

    private static String checkCreditCode(String creditCode) {
        if (creditCode == null) {
            return null;
        }
        String trimmed = creditCode.trim();
        if (trimmed.length() != 18) {
            throw new IllegalArgumentException("统一社会信用代码必须是 18 位，实际 " + trimmed.length() + " 位");
        }
        return trimmed;
    }
}
