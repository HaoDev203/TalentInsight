package com.njuit.ti.governance.domain.repository;

import java.util.List;

/**
 * AI 协同判定的代表 JD 取数端口（T-03；spec MET-03、D-35）。
 *
 * <p>一个岗位可能有上百条帖，全送模型会超上下文；按岗位取最近 N 条即可，N 由服务注入。
 * 本端口只读，不含任何判定逻辑——判定错了要能追到是取数错还是模型错。
 */
public interface AiJudgeSampleReader {

    /** @param limit 最近 N 条，必须为正 */
    List<String> samples(long positionId, int limit);
}
