package com.njuit.ti.governance.application;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.DqTrace;
import com.njuit.ti.governance.domain.PostRecord;
import com.njuit.ti.governance.domain.PostTrace;
import com.njuit.ti.governance.domain.repository.DqIssueRepository;
import com.njuit.ti.governance.domain.repository.JobPostQuery;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * 质量问题台账与逐条溯源服务（tasks 3.2.10；SCN-02、REQ-09、AC-12、BI-01）。
 *
 * <p><b>台账只增不删。</b>本类不提供、也不委托任何 `delete` / `remove`：问题一旦被发现就是
 * 既成事实，删掉一行等于把「系统曾经脏过」从记录里抹掉，下一轮质检还会再发现同一处。
 * 排除误报的正确做法是结案为「已忽略」并写清理由（{@code DqIssue.handle}），而不是抹掉记录——
 * 前者留下的是判断，后者留下的是空白。这条在 3.2.9 里由反射断言守着。
 *
 * <p><b>回溯沿「渠道 → 采集时间 → 原始出处」走端口，不跨服务直连。</b>`job_post` 归
 * {@code ti_collection}，治理侧只有 SELECT（`V2` B-2 段）且不许引用其类（plan 2.6 S-02）；
 * 故回溯读 {@link JobPostQuery} 的只读投影。若这里改成直连查询或跨服务调用，
 * 前者越权、后者把一次页面点击变成跨服务链路，两种都不该出现在「查台账」这个动作里。
 *
 * <p><b>查不到就是 40001。</b>不返回空对象、不返回 200：台账 id 来自列表页的链接，
 * 查不到只可能是链接过期或传错，静默返回空会让前端显示一片空白且无从判断。
 *
 * <p>对应 tasks 3.2.10。
 */
@Service
public final class DqTraceService {

    private final DqIssueRepository issues;
    private final JobPostQuery posts;

    public DqTraceService(DqIssueRepository issues, JobPostQuery posts) {
        if (issues == null) {
            throw new IllegalArgumentException("质量问题仓储不能为空");
        }
        if (posts == null) {
            throw new IllegalArgumentException("发布帖查询端口不能为空");
        }
        this.issues = issues;
        this.posts = posts;
    }

    /**
     * 取一条台账并回溯其原始出处。
     *
     * @param issueId 台账问题 id
     * @throws BusinessException 40001 当 id 非正或问题不存在
     */
    public DqTrace trace(long issueId) {
        if (issueId <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "台账问题 id 必须为正：" + issueId);
        }
        DqIssue issue = issues.findById(issueId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PARAM_INVALID, "台账问题不存在：" + issueId));
        Optional<PostRecord> post = issue.recordId() == null
                ? Optional.empty()
                : posts.findById(issue.recordId());
        return new DqTrace(issue, post);
    }

    /**
     * 台账默认视图：未结案的问题（待处理 / 处理中），按检出顺序。
     *
     * @param limit 取数条数，必须为正
     * @throws BusinessException 40001 当 limit 非正
     */
    public List<DqIssue> openIssues(int limit) {
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "台账取数条数必须为正：" + limit);
        }
        return issues.findPage(null, null, 0, limit).items();
    }

    /**
     * 以发布帖为起点的溯源链（tasks 4.3.3、P-60 ①）。
     *
     * <p><b>与 {@link #trace(long)} 的主键相反，这是刻意的。</b>台账行展开问的是「这条问题出自
     * 哪条采集记录」，帖子视角问的是「这条记录被改过什么」；把两者塞进同一方法，调用方要
     * 先猜 id 是哪种，猜错时的表现是「查到了另一条记录」而不是报错——最难发现的一类错。
     *
     * @param postId 发布帖 id
     * @throws BusinessException 40001 当 id 非正或帖子不存在
     */
    public PostTrace tracePost(long postId) {
        if (postId <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "发布帖 id 必须为正：" + postId);
        }
        PostRecord post = posts.findById(postId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PARAM_INVALID, "发布帖不存在：" + postId));
        return new PostTrace(post, issues.findByRecordId(postId));
    }
}
