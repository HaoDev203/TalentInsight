package com.njuit.ti.common.enums;

/**
 * 来源渠道（spec 附录 B.8「来源渠道」；db-design §8.1）。
 *
 * <p>{@code code()} 的返回值即写入数据库的值，与 {@code V1__init_schema.sql} 的
 * {@code ck_post_dict01}（及 {@code ck_ent_dict01} / {@code ck_impt_dict01}）逐字一致。
 * 按 Q2 裁决：中文映射与 DB 存储值是同一个值，不另设第二套英文码；取值只认
 * {@code code}，不依赖 {@code ordinal()}。
 *
 * <p>对应 tasks 2.1.2。
 */
public enum SourceChannel {

    RECRUITMENT_PLATFORM("招聘平台公开信息"),
    INDUSTRY_MATERIAL("行业资料"),
    PUBLIC_STATISTICS("统计公开数据"),
    BUYER_PROVIDED("采购人提供资料"),
    TEMPLATE_IMPORT("模板导入"),
    API_INTEGRATION("接口接入"),
    MANUAL_ENTRY("手工补录");

    private final String code;

    SourceChannel(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
