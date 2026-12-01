package com.njuit.ti.report.interfaces.dto;

import java.util.List;

/**
 * 生成年度报告请求（`POST /report/generate`；plan 6.2；tasks 3.10.5）。
 *
 * <p>一年一份（D-17）：同年再生成走覆盖（版本 +1），不新建并列行。formats 为空时按默认三格式。
 */
public record ReportGenerateRequest(int reportYear, List<String> formats) {
}
