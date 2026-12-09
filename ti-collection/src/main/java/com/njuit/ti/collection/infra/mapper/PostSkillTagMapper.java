package com.njuit.ti.collection.infra.mapper;

import com.njuit.ti.collection.infra.po.PostSkillTagRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 帖子—技能标签关联的写入（tasks 5.3.10；V13 授了 {@code INSERT ON post_skill_tag}）。
 *
 * <p><b>只有 INSERT，没有 update/delete</b>：与授权一致（D-41 白名单不扩）。
 * 同一帖子重复导入时，`job_post` 走「判重覆盖」保留 id，关联行会重复累积——
 * 这是已知限制，处置办法是写前按 {@code post_id} 判存，而不是靠 DELETE 回滚。
 * 本期不改写已有行：`POST /import-tasks` 的判重覆盖本来就只在同一个来源链接上发生，
 * 且 {@code post_skill_tag} 的行级去重属「重抽」范畴（T-01 路径），不归导入管。
 */
@Mapper
public interface PostSkillTagMapper {

    @Insert("""
            <script>
            INSERT INTO post_skill_tag (post_id, skill_tag_id, mention_count, evidence_text, extract_source)
            VALUES
            <foreach collection="rows" item="r" separator=",">
              (#{r.postId}, #{r.skillTagId}, 1, #{r.evidenceText}, '系统抽取')
            </foreach>
            </script>
            """)
    int insertBatch(@Param("rows") List<PostSkillTagRow> rows);
}
