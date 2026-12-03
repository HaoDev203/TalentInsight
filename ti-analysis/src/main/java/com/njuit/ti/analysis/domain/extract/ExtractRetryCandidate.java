package com.njuit.ti.analysis.domain.extract;

import com.njuit.ti.common.enums.SkillExtractState;

import java.util.Objects;

/**
 * 待抽取行（tasks 5.7.3）。首抽需要 JD 正文，补抽只需要退避三列。
 *
 * <p>保留三参构造器供既有退避用例使用；生产视图没有职位名列，title 传空串
 * （{@link ExtractSource} 允许空串表达缺失，JD 才是唯一抽取依据）。
 */
public record ExtractRetryCandidate(long postId, String title, String jdText,
                                   SkillExtractState state, int retryCount) {

    public ExtractRetryCandidate(long postId, SkillExtractState state, int retryCount) {
        this(postId, "", "", state, retryCount);
    }

    public ExtractRetryCandidate {
        Objects.requireNonNull(title, "职位名不能为空（允许空串）");
        Objects.requireNonNull(jdText, "JD 原文不能为空（允许空串）");
        Objects.requireNonNull(state, "抽取状态不能为空");
        if (retryCount < 0) {
            throw new IllegalArgumentException("已重试次数不能为负：" + retryCount);
        }
    }

    public boolean retryable() {
        return state == SkillExtractState.NOT_EXTRACTED && retryCount < 5;
    }

    public ExtractSource toSource() {
        return new ExtractSource(postId, title, jdText);
    }
}
