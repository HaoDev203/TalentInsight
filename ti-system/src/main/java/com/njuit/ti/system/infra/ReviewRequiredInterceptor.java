package com.njuit.ti.system.infra;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.RequireReview;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.application.ReviewService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 复核闸门（tasks 5.2.6；REQ-35、AC-42、plan 7.2 三员分立）。
 *
 * <p>标注 {@link RequireReview} 的写操作在复核通过前挂起，返回 {@code 40901}
 * （{@link ErrorCode#STATE_CONFLICT}：「已提交待复核」是状态冲突，不是无权限）。
 * 判定直接复用 {@link ReviewService#isEffective}——该方法的注释早已预留本拦截器，
 * 不另写一套「什么算通过」的口径。
 *
 * <p><b>未标注方法一律放行</b>：这是 5.2.6 的「不过度拦截」判据。拦截器只在
 * {@code HandlerMethod} 带注解时才查库，静态资源、未标注端点零开销、零影响。
 */
public class ReviewRequiredInterceptor implements HandlerInterceptor {

    private final ReviewService reviewService;

    public ReviewRequiredInterceptor(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequireReview annotation = method.getMethodAnnotation(RequireReview.class);
        if (annotation == null) {
            return true;
        }
        String raw = request.getParameter(annotation.value());
        long reviewTaskId;
        try {
            reviewTaskId = Long.parseLong(raw);
        } catch (NumberFormatException | NullPointerException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "关键操作必须携带复核任务标识 %s", annotation.value());
        }
        if (!reviewService.isEffective(reviewTaskId)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "复核任务 %s 尚未通过，该操作暂不生效", reviewTaskId);
        }
        return true;
    }
}
