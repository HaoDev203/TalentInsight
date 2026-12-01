package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.extract.ExtractStateChange;

import java.util.List;

/**
 * 抽取状态跨服务回写端口（plan 6.2、E-02；analysis → collection）。
 *
 * <p>端口在 `domain/port/`，入参是四字段值对象，**零 HTTP/Feign 注解**——
 * 协议翻译只允许在 `infra/client` 的适配器里做（S-06）。
 */
public interface SkillExtractStateWriter {

    /** 一次写一批（≤500 条）；失败抛异常，由应用层决定是否重试该批。 */
    void writeBatch(List<ExtractStateChange> changes);
}
