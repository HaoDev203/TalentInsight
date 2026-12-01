package com.njuit.ti.common.enums;

/**
 * 所在省（spec 附录 B.1、db-design §6.2.1 {@code ck_ent_01}）。
 *
 * <p>值域限定长三角四地——这是项目范围约束，不是数据质量问题：招聘数据只采长三角，
 * 省列出现第五个值意味着采集或归一出了错。故用枚举而非字符串把约束前移到编译期。
 *
 * <p>对应 tasks 2.2.1。
 */
public enum Province {

    JIANGSU("江苏"),
    ZHEJIANG("浙江"),
    SHANGHAI("上海"),
    ANHUI("安徽");

    private final String code;

    Province(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 按中文值反查枚举；非长三角省份直接拒绝。
     *
     * @throws IllegalArgumentException 值为空或不在四地之内
     */
    public static Province of(String code) {
        for (Province province : values()) {
            if (province.code.equals(code)) {
                return province;
            }
        }
        throw new IllegalArgumentException("非长三角省份，拒绝写入：" + code);
    }
}
