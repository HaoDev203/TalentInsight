package com.njuit.ti.common.enums;

/**
 * 企业赛道（spec 附录 B.1、db-design §6.2.1 {@code ck_ent_02}）。
 *
 * <p>五个枚举值是「判过且属五类之一」的情形；**「未判定」不是枚举成员，用 {@code null} 承载**
 * （db-design §8.3 第 17 行：{@code track IS NULL} = 未判定）。这一点与「其他」严格区分：
 * 「其他」是判过但不属四类，「未判定」是判不出，MET-04 目标企业占比只算前者。
 *
 * <p>对应 tasks 2.2.1。
 */
public enum Track {

    SOFTWARE("软件"),
    DATA("数据"),
    INTELLIGENT("智能"),
    CLOUD("云计算"),
    OTHER("其他");

    private final String code;

    Track(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 按中文值反查枚举；「未判定」不在值域内，调用方应直接传 {@code null}。
     *
     * @throws IllegalArgumentException 值为空或不在五值之内
     */
    public static Track of(String code) {
        for (Track track : values()) {
            if (track.code.equals(code)) {
                return track;
            }
        }
        throw new IllegalArgumentException("赛道取值不在五类之内：" + code);
    }
}
