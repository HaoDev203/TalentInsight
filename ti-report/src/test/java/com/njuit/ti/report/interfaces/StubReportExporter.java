package com.njuit.ti.report.interfaces;

import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.ReportExporter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@link ReportExporter} 的测试替身（tasks 4.6.1）。
 *
 * <p>与 3.8.4 的 `FakeReportExporter` 不同：那份只记录引用、不产生文件，用来验「三格式同源」；
 * 下载端点要**读出字节**，所以这份真往临时目录写文件，`location` 指向可读的真实路径。
 * 不这么做，4.6.2 的「流式输出」只能靠 mock 断言调用，等于没验。
 */
public final class StubReportExporter implements ReportExporter {

    private final Path dir;
    private final List<Format> calls = new ArrayList<>();
    private boolean missing;

    public StubReportExporter() {
        try {
            this.dir = Files.createTempDirectory("ti-report-4.6");
        } catch (IOException e) {
            throw new UncheckedIOException("无法创建报告临时目录", e);
        }
    }

    @Override
    public ExportResult export(ReportSnapshot snapshot, Format format) {
        calls.add(format);
        Path file = dir.resolve("report-" + format.name().toLowerCase(Locale.ROOT));
        if (!missing) {
            try {
                Files.write(file, payloadOf(format).getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException("写临时报告文件失败", e);
            }
        }
        return new ExportResult(format, snapshot.metrics(), file.toString());
    }

    /** 每格式一段可辨认的内容，用例据此断言「下载到的确实是这一种格式」。 */
    public static String payloadOf(Format format) {
        return "stub-report-" + format.name();
    }

    /** 模拟 Phase 5 的「导出成功但文件未落盘」：`location` 指向不存在的路径。 */
    public StubReportExporter setMissing(boolean missing) {
        this.missing = missing;
        return this;
    }

    public List<Format> calls() {
        return List.copyOf(calls);
    }

    /** 复位：清掉调用记录、撤掉 missing 标记、删除上一轮的临时文件（避免上一轮的残留让本轮假通过）。 */
    public StubReportExporter clear() {
        calls.clear();
        missing = false;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("清理报告临时目录失败", e);
        }
        return this;
    }
}
