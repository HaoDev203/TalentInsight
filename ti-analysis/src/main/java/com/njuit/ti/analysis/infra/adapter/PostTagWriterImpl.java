package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.extract.RawTag;
import com.njuit.ti.analysis.domain.port.PostTagWriter;
import com.njuit.ti.analysis.infra.mapper.PostSkillTagMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 帖子标签写端口（tasks 5.1.3）。
 *
 * <p><b>显式失败，不写假 id。</b>{@link RawTag} 只有原文标签名与分类维度，
 * 而 post_skill_tag 存的是 {@code skill_tag_id}；中间那步「原文标签 → 标签库归一」是 T-02
 * 的职责，本期尚未接入。若在这里按名字猜一个 id 或直接丢弃，写进去的就是编造的关联，
 * 而 MET-07 热度与共现都读这张表 —— 错数据会一路扩散到看板。
 * 领域层本来就按「模型不可用时先入库标未抽取、事后补抽」设计，本方法在 LLM 占位实现下不会被调用。
 */
@Profile("!test")
@Repository
public class PostTagWriterImpl implements PostTagWriter {

    private final PostSkillTagMapper mapper;

    public PostTagWriterImpl(PostSkillTagMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void replaceTags(long postId, List<RawTag> tags) {
        throw new UnsupportedOperationException(
                "帖子标签写入尚未接入（tasks 5.1.3 缺口）：T-02 原文标签归一未落地，"
                        + "RawTag 只有名称、无法映射到 skill_tag.id");
    }
}
