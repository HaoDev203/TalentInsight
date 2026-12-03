package com.njuit.ti.common.search;

/** ES HTTP 传输口子：生产用 JDK HttpClient，测试用假 transport，绝不真连网络。 */
@FunctionalInterface
public interface EsTransport {

    String send(String baseUrl, String path, String jsonBody, long timeoutMs) throws Exception;
}
