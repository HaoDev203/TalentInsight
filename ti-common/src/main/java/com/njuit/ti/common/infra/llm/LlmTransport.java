package com.njuit.ti.common.infra.llm;

/**
 * 一次模型 HTTP 调用的传输抽象（tasks 5.5.1）。
 *
 * <p>抽出来只为让三类故障（超时 / 429 / 5xx）能<b>不真发网络请求</b>就验证降级出口；
 * 生产实现用 JDK {@code java.net.http.HttpClient}，零新增依赖。
 * 抛出的任何异常都代表「传输故障」（超时/IO），由客户端统一降级。
 */
@FunctionalInterface
public interface LlmTransport {

    /** @return 响应状态码与正文；非 2xx 也算一次故障，由调用方判定。 */
    LlmHttpResponse send(String requestJson, long timeoutMs) throws Exception;

    /** 传输结果。 */
    record LlmHttpResponse(int status, String body) {
    }
}
