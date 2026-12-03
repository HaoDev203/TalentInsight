package com.njuit.ti.system.infra;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.RequireReview;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.application.ReviewService;
import com.njuit.ti.system.domain.repository.InMemoryReviewTaskRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 5.2.6 精简验证：未复核挂起 40901、复核通过放行、未标注方法不受影响。 */
@DisplayName("5.2.6 复核闸门（REQ-35 · AC-42）")
class ReviewRequiredInterceptorTest {

    private final InMemoryReviewTaskRepository repository = new InMemoryReviewTaskRepository();
    private final ReviewService reviewService = new ReviewService(repository);
    private final ReviewRequiredInterceptor interceptor = new ReviewRequiredInterceptor(reviewService);

    static class Probe {
        @RequireReview
        public void guarded() {
        }

        public void plain() {
        }
    }

    private static HandlerMethod method(String name) throws NoSuchMethodException {
        return new HandlerMethod(new Probe(), Probe.class.getMethod(name));
    }

    private static MockHttpServletRequest request(String reviewTaskId) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/system/export");
        if (reviewTaskId != null) {
            req.setParameter("reviewTaskId", reviewTaskId);
        }
        return req;
    }

    @Test
    @DisplayName("标注方法且复核未通过 → 40901（状态冲突，不是无权限）")
    void pendingReviewRejectedWith40901() throws Exception {
        long id = reviewService.submit(ApprovalBizType.REPORT_EXPORT, "report-2026", "{}", 11L);
        assertThatThrownBy(() -> interceptor.preHandle(request(String.valueOf(id)),
                new MockHttpServletResponse(), method("guarded")))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    @Test
    @DisplayName("复核通过后放行；未标注方法不查库、不受影响")
    void approvedPassesAndPlainUnaffected() throws Exception {
        long id = reviewService.submit(ApprovalBizType.REPORT_EXPORT, "report-2026", "{}", 11L);
        reviewService.approve(id, 22L);
        assertThat(interceptor.preHandle(request(String.valueOf(id)),
                new MockHttpServletResponse(), method("guarded"))).isTrue();
        assertThat(interceptor.preHandle(request(null),
                new MockHttpServletResponse(), method("plain"))).isTrue();
    }
}
