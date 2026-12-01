package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.port.ShortageSource;
import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.util.List;
import java.util.Objects;

/**
 * 紧缺数量与下钻（tasks 3.4.10；SCN-03/04、REQ-38、AC-46、OI-09、D-23）。
 *
 * <p><b>只出数量与下钻，不做阈值分级</b>：结果类型上刻意没有「紧缺等级/指数/状态」字段
 * （D-23 已把指数移出本期），类型上写不出来比文档里写「不要用」可靠。
 *
 * <p><b>未维护 ≠ 零缺口</b>：课程标签或映射关系没建好时，数量必须是「不可计算」(null) + 原因，
 * 不能输出 0 让它看起来像「我们课程 fully covered」。这是 OI-09 未定分级阈值时唯一诚实的表达。
 */
public final class ShortageService {

    private final ShortageSource source;

    public ShortageService(ShortageSource source) {
        this.source = Objects.requireNonNull(source, "紧缺取数端口不能为空");
    }

    public ShortageResult shortage(MetricFilter filter) {
        ShortageSource.Snapshot snapshot = source.load(filter);
        return switch (snapshot.state()) {
            case READY -> new ShortageResult(snapshot.unmappedCount(), snapshot.rows(), null);
            case NO_COURSE_TAGS -> new ShortageResult(null, List.of(),
                    "课程技能标签尚未维护，紧缺数量不可计算（不是无缺口）");
            case NO_MAPPING_RULES -> new ShortageResult(null, List.of(),
                    "标签映射关系尚未维护，紧缺数量不可计算（不是无缺口）");
        };
    }

    public record ShortageResult(Integer count, List<ShortageSource.ShortageRow> rows, String reason) {
        public ShortageResult {
            rows = rows == null ? List.of() : List.copyOf(rows);
        }
    }
}
