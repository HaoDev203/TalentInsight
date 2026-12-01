package com.njuit.ti.analysis.domain.extract;

import java.util.Objects;

/**
 * 抽取输入：一帖的编号、岗位名与 JD 原文（ai-prompts T-01 §1.1）。
 *
 * <p>标题只作上下文、不参与推断技能；JD 正文是唯一抽取依据。类型上不携带「技能」字段，
 * 就是为了让「从标题猜技能」这件事写不出来。
 */
public record ExtractSource(long postId, String title, String jdText) {

    public ExtractSource {
        Objects.requireNonNull(title, "岗位名不能为空（允许空串，由调用方表达缺失）");
        Objects.requireNonNull(jdText, "JD 原文不能为空（允许空串，由调用方表达缺失）");
    }
}
