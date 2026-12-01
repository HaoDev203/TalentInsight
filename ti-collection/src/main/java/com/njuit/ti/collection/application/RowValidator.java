package com.njuit.ti.collection.application;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 逐行校验器（tasks 3.1.6；SCN-01、REQ-01、AC-02/AC-09、DC-01、plan 10.2 表 1）。
 *
 * <p><b>返回行级结果集合，从不抛整批异常。</b>AC-02 要求「3 行拒收、17 行入库」，
 * 只要有一行不合规就 {@code throw}，调用方只能整批回退——那正是 plan 5.1 明确否掉的
 * 「整批原子」。所以每个 {@link Row} 都得到一条 {@link RowVerdict}，好坏都在里面。
 *
 * <p><b>一行只报第一处错误。</b>多处不合规时若把全部原因塞进一条消息，用户在界面上
 * 看到的是一段散文，改完一个还有下一个；逐条报反而需要多轮。取确定的第一处、按固定顺序，
 * 重跑时原因稳定（两条入口的一致性靠这一点，见 3.1.11）。
 *
 * <p><b>校验顺序</b>（与 plan 10.2 表 1 的行序一致）：来源渠道 → 采集时间 → 原始出处 →
 * 发布时间（可解析且不晚于采集）→ 三个必填文本 → 人数 → 薪资 → 学历/经验取值。
 * 来源三要素排在最前，因为它们是 DC-01 的硬要求，缺了连「这条数据从哪来」都答不上。
 *
 * <p><b>可选字段缺失不拒收</b>：人数、薪资、学历、经验在 DDL 里都可空或带默认
 * （{@code headcount} 记 NULL、{@code education} 记「未标注」），缺失是正常情况，
 * 拒收会把「没写薪资」的完整帖子挡在门外。
 *
 * <p>对应 tasks 3.1.6。
 */
@Service
public final class RowValidator {

    /**
     * 校验一批行。
     *
     * @throws BusinessException 40001 仅当入参本身为空（`null` 批次是调用方编程错误，不是脏数据）
     */
    public List<RowVerdict> validate(List<Row> rows) {
        if (rows == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "待校验的行批次不能为空");
        }
        List<RowVerdict> verdicts = new ArrayList<>(rows.size());
        for (Row row : rows) {
            if (row == null) {
                throw new IllegalArgumentException("行批次里含 null 元素");
            }
            verdicts.add(check(row));
        }
        return List.copyOf(verdicts);
    }

    private RowVerdict check(Row row) {
        Map<String, String> values = row.values() == null ? Map.of() : row.values();

        String channel = ImportValues.text(values, "sourceChannel");
        if (channel == null) {
            return reject(row, "sourceChannel", "缺少来源渠道（BI-01）");
        }

        String collectTimeText = ImportValues.text(values, "collectTime");
        if (collectTimeText == null) {
            return reject(row, "collectTime", "缺少采集时间（BI-01）");
        }
        LocalDateTime collectTime = ImportValues.parseDateTime(collectTimeText);
        if (collectTime == null) {
            return reject(row, "collectTime", "采集时间格式无法识别：" + collectTimeText);
        }

        String sourceUrl = ImportValues.text(values, "sourceUrl");
        String externalNo = ImportValues.text(values, "externalNo");
        if (sourceUrl == null && externalNo == null) {
            return reject(row, "sourceUrl", "缺少原始出处：原始链接与外部记录号至少填一个（DC-01）");
        }

        String publishText = ImportValues.text(values, "originalPublishTime");
        if (publishText == null) {
            return reject(row, "originalPublishTime", "缺少发布时间");
        }
        LocalDateTime publishTime = ImportValues.parseDateTime(publishText);
        if (publishTime == null) {
            return reject(row, "originalPublishTime", "发布时间格式无法识别：" + publishText);
        }
        if (publishTime.isAfter(collectTime)) {
            return reject(row, "originalPublishTime",
                    "发布时间晚于采集时间，时序矛盾（DC-01）");
        }

        if (ImportValues.text(values, "enterpriseNameRaw") == null) {
            return reject(row, "enterpriseNameRaw", "缺少企业名称");
        }
        if (ImportValues.text(values, "titleNameRaw") == null) {
            return reject(row, "titleNameRaw", "缺少职位名称");
        }
        if (ImportValues.text(values, "workCity") == null) {
            return reject(row, "workCity", "缺少工作城市");
        }

        String headcountText = ImportValues.text(values, "headcount");
        if (headcountText != null) {
            Integer headcount = ImportValues.parseInt(headcountText);
            if (headcount == null) {
                return reject(row, "headcount", "招聘人数不是整数：" + headcountText);
            }
            if (headcount < 1) {
                return reject(row, "headcount", "招聘人数必须 ≥ 1，缺失请留空（DC-07）");
            }
        }

        String salaryMinText = ImportValues.text(values, "salaryMin");
        String salaryMaxText = ImportValues.text(values, "salaryMax");
        if ((salaryMinText == null) != (salaryMaxText == null)) {
            return reject(row, salaryMinText == null ? "salaryMin" : "salaryMax",
                    "薪资上下限必须成对填写");
        }
        if (salaryMinText != null) {
            Integer min = ImportValues.parseInt(salaryMinText);
            Integer max = ImportValues.parseInt(salaryMaxText);
            if (min == null) {
                return reject(row, "salaryMin", "薪资下限不是整数：" + salaryMinText);
            }
            if (max == null) {
                return reject(row, "salaryMax", "薪资上限不是整数：" + salaryMaxText);
            }
            if (min > max) {
                return reject(row, "salaryMin", "薪资下限大于上限：" + min + " > " + max);
            }
        }

        String educationText = ImportValues.text(values, "education");
        if (educationText != null && EducationLevel.of(educationText).isEmpty()) {
            return reject(row, "education", "无法识别的学历取值：" + educationText);
        }

        String experienceText = ImportValues.text(values, "experience");
        if (experienceText != null && ExperienceLevel.of(experienceText).isEmpty()) {
            return reject(row, "experience", "无法识别的经验取值：" + experienceText);
        }

        return new RowVerdict(row.rowNo(), true, null, null, null);
    }

    private static RowVerdict reject(Row row, String field, String reason) {
        return new RowVerdict(row.rowNo(), false,
                String.valueOf(ErrorCode.PARAM_INVALID.code()), field, reason);
    }

    /**
     * 待校验的一行。
     *
     * @param rowNo  文件内行号，从 1 起（与 `imp_row_result.row_no` 同口径）
     * @param values 系统列名 → 单元格原始文本；空串与缺失等价
     */
    public record Row(int rowNo, Map<String, String> values) {
    }

    /**
     * 行级校验结论。
     *
     * @param errorCode `imp_row_result.error_code` 的存储值；通过时为 null
     */
    public record RowVerdict(int rowNo, boolean accepted,
                             String errorCode, String errorField, String errorMessage) {
    }
}
