/**
 * 跨模块共用的判重口径（{@link com.njuit.ti.common.dedup.SourceKey}）。
 *
 * <p>依据：plan 5.1「以 {@code (source_channel, source_url)} 判重」、AC-07/AC-08；
 * tasks 3.2.4 要求治理侧重复检测复用采集侧口径（不开第二套），而 plan 2.6 S-02 禁止业务模块
 * 互相引用，故下沉到本包。
 */
package com.njuit.ti.common.dedup;
