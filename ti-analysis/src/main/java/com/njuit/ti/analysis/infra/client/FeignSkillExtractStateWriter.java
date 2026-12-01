package com.njuit.ti.analysis.infra.client;

import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.analysis.domain.port.SkillExtractStateWriter;
import com.njuit.ti.analysis.infra.client.dto.ExtractStateWriteRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

/**
 * 跨服务回写适配器（tasks 3.4.15；plan 6.2、S-06、E-02）。
 *
 * <p>注解只出现在本类，`application` 只依赖 `domain/port` 的 {@link SkillExtractStateWriter}。
 * 服务间令牌由 `ti-common` 的拦截器统一注入，客户端源码里不出现任何令牌字面量。
 *
 * <p>用接口的 default 方法做协议翻译：切批与重试留在应用层，这里只把四字段值对象
 * 转成报文模型。`nextRetryAt` 为 null 时原样传 null（转人工），不填空串或当前时间。
 */
@FeignClient(name = "ti-collection")
public interface FeignSkillExtractStateWriter extends SkillExtractStateWriter {

    @PutMapping("/api/v1/collection/posts/skill-extract-status")
    void send(@RequestBody ExtractStateWriteRequest request);

    @Override
    default void writeBatch(List<ExtractStateChange> changes) {
        if (changes == null || changes.isEmpty()) {
            throw new IllegalArgumentException("回写批次不能为空（空批不发请求）");
        }
        List<ExtractStateWriteRequest.Item> items = changes.stream()
                .map(c -> new ExtractStateWriteRequest.Item(
                        c.postId(),
                        c.state().code(),
                        c.retryCount(),
                        c.nextRetryAt() == null ? null : c.nextRetryAt().toString()))
                .toList();
        send(new ExtractStateWriteRequest(items));
    }
}
