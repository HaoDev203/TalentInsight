package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.JobPostRepository;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 抽取状态回写的被调方（tasks 4.2.4；plan 6.2 的 E-02、plan 6.1 的四点设计）。
 *
 * <p>分析域抽完一批帖，把「状态 + 重试簿记」推回来；本类负责把它落到 {@code job_post} 的三列上。
 * 字段留在拥有方、跨服务只走接口——这是同时满足「详情字段归采集」「analysis 不得写 collection 表」
 * 「不引消息队列」三条约束的唯一做法（plan 6.2 的 E-02 说明）。
 *
 * <p>四条纪律：
 * <ol>
 *   <li><b>整批一个事务</b>：先把全部行读齐、全部算好，最后一次 {@code saveAll}。
 *       逐行提交会在第 300 条失败时留下 299 条已改、1 条未改的半批，
 *       而调用方重放整批又会把已改的行再改一遍（虽然幂等，但「哪批成功过」就说不清了）；</li>
 *   <li><b>置值不自增</b>：{@code retryCount} 取报文绝对值（见 {@code JobPost#withExtractState}）；</li>
 *   <li><b>{@code extract_at} 服务端置</b>：只有 {@code 已抽取 / 无可抽取内容} 是完成态，
 *       此时写 {@code clock} 的当前时刻；{@code 未抽取} 一律为空——它还会再抽一次，
 *       带完成时刻会让「多久没抽出来」的统计读到假数据；</li>
 *   <li><b>不触碰 {@code post_skill_tag}</b>：标签由 analysis 自己写（plan 6.2）。</li>
 * </ol>
 *
 * <p>对应 tasks 4.2.4。
 */
@Service
public final class ExtractStateWriteBackService {

    /**
     * 单批上限，与 plan 6.2 的报文约束逐字一致（≤500）。
     *
     * <p><b>服务端不代切批</b>：切批属调用方（{@code ExtractWriteBackService}），
     * 因为「某批失败只重试该批」的边界只能由发起方掌握；服务端替它切，
     * 调用方就永远不知道自己发的是几批、哪批失败了。
     */
    public static final int MAX_BATCH = 500;

    private final JobPostRepository posts;
    private final Clock clock;

    public ExtractStateWriteBackService(JobPostRepository posts, Clock clock) {
        this.posts = requireArg(posts, "发布帖仓储不能为空");
        this.clock = requireArg(clock, "时钟不能为空（完成时刻由服务端置，必须可注入以便断言）");
    }

    /**
     * 按报文把一批帖子的抽取状态置为给定值。
     *
     * @return 实际更新的行数（等于入参条数；任一条不存在则整批 40401，不返回部分成功）
     * @throws BusinessException {@code PARAM_INVALID}：条数超 500；{@code NOT_FOUND}：帖子不存在
     */
    public int writeBack(List<Item> items) {
        if (items == null || items.isEmpty()) {
            return 0;
        }
        if (items.size() > MAX_BATCH) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "单批最多 %s 条，收到 %s 条（切批由调用方负责）", MAX_BATCH, items.size());
        }

        LocalDateTime now = LocalDateTime.now(clock);
        List<JobPost> updated = new ArrayList<>(items.size());
        for (Item item : items) {
            if (item == null || item.postId() <= 0) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "报文含空的或将 postId 置为非正数的条目");
            }
            JobPost post = posts.findById(item.postId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                            "发布帖不存在：%s", item.postId()));
            updated.add(post.withExtractState(item.state(), item.retryCount(),
                    item.nextRetryAt(), completedAt(item.state(), now)));
        }
        posts.saveAll(updated);
        return updated.size();
    }

    /** 完成态写服务端时刻；未抽取不写（见类注释第 3 条）。 */
    private static LocalDateTime completedAt(SkillExtractState state, LocalDateTime now) {
        return state == SkillExtractState.NOT_EXTRACTED ? null : now;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 一条回写（报文 {@code items[]} 的元素）。
     *
     * <p>字段与 plan 6.2 的四字段逐字对应，**没有 {@code extractAt}**：那是服务端事实。
     *
     * @param retryCount  调用方算出的绝对次数（不是增量）
     * @param nextRetryAt {@code null} = 转人工，不是「立刻重试」
     */
    public record Item(long postId, SkillExtractState state, int retryCount, LocalDateTime nextRetryAt) {
        public Item {
            if (state == null) {
                throw new IllegalArgumentException("抽取状态不能为空");
            }
        }
    }
}
