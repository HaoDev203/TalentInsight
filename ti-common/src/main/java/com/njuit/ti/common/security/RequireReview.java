package com.njuit.ti.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注「复核通过前不得生效」的写操作（tasks 5.2.6；REQ-35、AC-42、plan 7.2）。
 *
 * <p>与 {@code ReviewService.isEffective} 配套：拦截器读到本注解才去查复核状态，
 * <b>未标注的方法不受影响</b>——不过度拦截是 5.2.6 的判据之一。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireReview {

    /** 承载复核任务 id 的请求参数名。 */
    String value() default "reviewTaskId";
}
