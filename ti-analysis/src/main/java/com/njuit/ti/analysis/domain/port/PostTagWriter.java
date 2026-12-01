package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.extract.RawTag;

import java.util.List;

/**
 * 帖子标签写端口（{@code post_skill_tag}，analysis 持有该表 DML）。
 *
 * <p><b>语义是覆盖而非追加</b>：首抽、补抽、重试三条路径都会对同一帖重复抽取，
 * 只有「先删该帖旧行再插」才能让重复执行不改变结果（3.4.1 的幂等判据）。
 * 端口因此不提供 `append`——留着它迟早有人在重试路径里误用。
 */
public interface PostTagWriter {

    /** 用给定标签整体替换该帖的标签；空列表表示清空（不写 null 标签行）。 */
    void replaceTags(long postId, List<RawTag> tags);
}
