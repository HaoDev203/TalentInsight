package com.njuit.ti.resource.domain;

/**
 * 项目案例-知识技能点关联（db-design §6.2.1 {@code case_kp}）。
 *
 * <p>多对多必须由关联实体表达，**不落 JSON 数组**：数组无法被外键约束、无法建唯一索引，
 * 也无法反查「某个知识点被哪些案例复用」——而 D-30 的跨课程复用统计正是靠这个反查。
 *
 * <p>对应 tasks 2.2.18。
 */
public final class CaseKnowledgePoint {

    private final Long id;
    private final Long caseId;
    private final Long knowledgePointId;

    public CaseKnowledgePoint(Long id, Long caseId, Long knowledgePointId) {
        this.id = id;
        this.caseId = requireArg(caseId, "案例标识不能为空");
        this.knowledgePointId = requireArg(knowledgePointId, "知识技能点标识不能为空");
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    public Long id() {
        return id;
    }

    public Long caseId() {
        return caseId;
    }

    public Long knowledgePointId() {
        return knowledgePointId;
    }
}
