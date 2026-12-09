package com.njuit.ti.collection.infra.po;

/**
 * 候选标签的只读投影（T-07 的 candidates 输入；tasks 5.3.9）。
 *
 * <p><b>刻意不含 {@code mapped_to_id} / {@code tag_type}</b>：打标只关心「有哪些词可选、
 * 各自属于哪个维度」，映射状态与层级都不是本步的输入——把它们读进来，迟早会有人在
 * 打标逻辑里顺手判一下映射，那就越过了 BI-10 划的界。
 */
public class SkillTagRefPO {

    public Long id;
    public String name;

    /** 归一后的名字，落库口径（BI-05）。服务端按它反查 id，模型只认 name。 */
    public String nameNorm;

    /** 技能 / 工具 / 工程能力（CK-31） */
    public String category;
}
