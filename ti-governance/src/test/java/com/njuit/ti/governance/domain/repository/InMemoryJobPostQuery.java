package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.governance.domain.PostRecord;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link JobPostQuery} 的内存替身（tasks 2.5.2）。
 *
 * <p>复刻两条只能在 SQL 里体现的约定：
 * <ol>
 *   <li><b>同 id 只返回一次</b>——`IN (...)` 查询不会因为入参重复而返回重复行；</li>
 *   <li><b>结果按入参顺序</b>——调用方（检测服务）按下标把问题写回对应记录时不会错位。</li>
 * </ol>
 *
 * <p>不存在的 id 直接忽略，不抛异常：批次里某一行入库失败时，`imp_row_result.post_id` 为空，
 * 调用方本就只会传成功行的 id；真传了不存在的 id，正确行为是「少检一条」而不是「整批检测失败」。
 */
public final class InMemoryJobPostQuery implements JobPostQuery {

    private final Map<Long, PostRecord> rows = new LinkedHashMap<>();

    /** 供用例准备数据；id 已存在则覆盖（模拟同帖覆盖更新后的一帖一行）。 */
    public PostRecord insert(PostRecord post) {
        if (post == null) {
            throw new IllegalArgumentException("待插入的发布帖不能为空");
        }
        rows.put(post.id(), post);
        return post;
    }

    @Override
    public List<PostRecord> findByIds(Collection<Long> postIds) {
        if (postIds == null) {
            throw new IllegalArgumentException("帖子 id 集合不能为空");
        }
        List<PostRecord> found = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(postIds)) {
            if (id == null) {
                throw new IllegalArgumentException("帖子 id 不能为空");
            }
            PostRecord post = rows.get(id);
            if (post != null) {
                found.add(post);
            }
        }
        return found;
    }

    @Override
    public Optional<PostRecord> findById(long postId) {
        return Optional.ofNullable(rows.get(postId));
    }

    /** 清空：同一 Spring 上下文里多条用例共用这个替身。 */
    public void clear() {
        rows.clear();
    }
}
