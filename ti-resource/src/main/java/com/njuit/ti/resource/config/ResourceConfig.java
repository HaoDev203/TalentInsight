package com.njuit.ti.resource.config;

import com.njuit.ti.common.storage.DownloadTokenService;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.storage.LocalFileStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.nio.file.Path;

/**
 * 资源域的容器装配（tasks 5.1.4）。
 *
 * <p>只有一件东西不是 {@code @Service}：文件存储。它属于 ti-common 的公共件
 * （tasks 5.4.2），根路径来自配置，不该让业务模块自己 new。
 *
 * <p>{@code @Profile("!test")}：测试用 {@code FakeFileStorage} 替身，
 * 真实现会在测试里创建目录，属于测试污染。
 */
@Profile("!test")
@Configuration
public class ResourceConfig {

    /**
     * 本地文件存储（plan 9.7：{@code /opt/talentinsight/...}）。
     *
     * <p>默认值落在工作目录下的 {@code data} 而不是绝对路径：本机与虚机的部署根不同，
     * 写死绝对路径会让「本机能跑、虚机报权限错」这种问题在部署当天才暴露。
     */
    @Bean
    public FileStorage fileStorage(@Value("${ti.storage.root:./data}") String root,
                                                DownloadTokenService tokens) {
        return new LocalFileStorage(Path.of(root), tokens);
    }
}
