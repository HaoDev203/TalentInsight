package com.njuit.ti.report.domain;

import com.njuit.ti.common.enums.ReportState;

import java.time.LocalDateTime;

/**
 * 年度报告（`db-design` §6.2.6 {@code annual_report}；REQ-30/31/32、D-17、plan 5.5）。
 *
 * <p><b>一年一份</b>（{@code UK-31}）：重跑不新建行，走 {@link #reissue} 把同一行版本 +1 并换上新快照。
 * 这才是「一年一份」与「口径可演进」同时成立的唯一形态——另起一行会让「2026 年度报告」有两个版本
 * 并存，报表到底引用哪一份就取决于查询运气。
 *
 * <p><b>归档是时间戳，不是第五个状态</b>：{@code CK-67} 只有四态。归档后冻结全部修改入口
 * （重新生成、挂文件、改状态），否则 D-17 的「当时口径」可被回写，审计价值归零。
 *
 * <p><b>三格式用三列</b>（{@code docx/pdf/xlsx} 各一份，同源生成）：列本身单值，天然保证
 * 「同一格式只有一份」，比 {@code report_file} 的联合唯一索引更强，且读取不必 join 三行拼装。
 *
 * <p>对应 tasks 2.3.12。
 */
public final class AnnualReport {

    private final Long id;
    private final int reportYear;
    private final String title;
    private final Long generatedBy;

    private ReportSnapshot snapshot;
    private int reportVersion;
    private ReportState status;
    private String docxPath;
    private String pdfPath;
    private String xlsxPath;
    private LocalDateTime archivedAt;

    public AnnualReport(Long id, int reportYear, String title, ReportSnapshot snapshot, Long generatedBy) {
        if (reportYear <= 0) {
            throw new IllegalArgumentException("报告年度必须为正整数：" + reportYear);
        }
        this.id = id;
        this.reportYear = reportYear;
        this.title = requireText(title, "报告标题不能为空");
        this.snapshot = requireArg(snapshot, "口径快照不能为空（CK-66）");
        this.generatedBy = generatedBy;
        this.reportVersion = 1;
        this.status = ReportState.GENERATING;
    }

    /**
     * 按 {@link ReportState} 的转移表改状态。四态之间允许回到「生成中」（重复生成覆盖同一版本），
     * 不是终态机——别把导入任务的「终态不可逆」套过来。
     */
    public void transitTo(ReportState target) {
        requireNotArchived();
        this.status = status.transitTo(target);
    }

    /**
     * 重新生成：版本 +1、换上新口径快照、清空三格式路径。
     *
     * <p>清空路径是必须的：旧文件是按旧口径出的，留着它，界面上「下载 PDF」会给出与当前版本
     * 不一致的内容，而且没有任何痕迹说明它对不上。
     */
    public void reissue(ReportSnapshot next) {
        requireNotArchived();
        this.snapshot = requireArg(next, "新口径快照不能为空");
        this.reportVersion = reportVersion + 1;
        this.docxPath = null;
        this.pdfPath = null;
        this.xlsxPath = null;
        this.status = ReportState.GENERATING;
    }

    public void attachDocx(String relativePath) {
        requireNotArchived();
        this.docxPath = requireText(relativePath, "docx 路径不能为空");
    }

    public void attachPdf(String relativePath) {
        requireNotArchived();
        this.pdfPath = requireText(relativePath, "pdf 路径不能为空");
    }

    public void attachXlsx(String relativePath) {
        requireNotArchived();
        this.xlsxPath = requireText(relativePath, "xlsx 路径不能为空");
    }

    /**
     * 归档。归档后可读不可改：再归档一次也拒绝（重复归档会覆盖首次归档时间，
     * 而「什么时候定的稿」正是审计要看的那一项）。
     */
    public void archive(LocalDateTime at) {
        if (archivedAt != null) {
            throw new IllegalStateException("报告已归档，不可重复归档");
        }
        this.archivedAt = requireArg(at, "归档时间不能为空");
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    private void requireNotArchived() {
        if (archivedAt != null) {
            throw new IllegalStateException("报告已归档（" + archivedAt + "），不可再修改");
        }
    }

    public Long id() {
        return id;
    }

    public int reportYear() {
        return reportYear;
    }

    public String title() {
        return title;
    }

    public ReportSnapshot snapshot() {
        return snapshot;
    }

    public int reportVersion() {
        return reportVersion;
    }

    public ReportState status() {
        return status;
    }

    public String docxPath() {
        return docxPath;
    }

    public String pdfPath() {
        return pdfPath;
    }

    public String xlsxPath() {
        return xlsxPath;
    }

    public Long generatedBy() {
        return generatedBy;
    }

    public LocalDateTime archivedAt() {
        return archivedAt;
    }

    /** 必填引用缺失按「业务数据不合法」处理（IAE），不抛 NPE：{@code null} 来自调用方漏填，
     *  不是空指针解引用事故，前端应拿到 400 而不是 500。 */
    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
