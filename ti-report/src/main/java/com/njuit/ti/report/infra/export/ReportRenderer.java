package com.njuit.ti.report.infra.export;

import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.ReportExporter;
import com.njuit.ti.report.domain.port.ReportExporter.Format;

import java.io.IOException;

/**
 * 单一格式的报告渲染器（tasks 5.3.5~5.3.7 的内部契约）。
 *
 * <p>{@link ReportExporter} 端口只有一个 {@code export(snapshot, format)} 方法，
 * 而 AC-38 要求三格式从同一份快照渲染。若把三个类都做成 {@code ReportExporter}，
 * 容器里就有三个同类型候选，按接口注入直接失败。故拆成「一个端口实现 + 三个渲染器」：
 * {@link FileReportExporter} 负责按 {@link Format} 分发、落盘、回填 location，
 * 三个渲染器只负责把快照变成字节，不碰文件与 Spring。
 *
 * <p><b>三格式数值一致</b>由此成为结构保证：三个渲染器拿到的是同一个
 * {@link ReportSnapshot} 对象，谁都不重新聚合指标（BI-11）。
 */
interface ReportRenderer {

    Format format();

    /** 该格式的文件扩展名（不含点）。 */
    String extension();

    byte[] render(ReportSnapshot snapshot) throws IOException;
}
