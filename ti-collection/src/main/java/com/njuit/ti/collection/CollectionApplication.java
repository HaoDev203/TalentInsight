package com.njuit.ti.collection;

import com.njuit.ti.common.config.MybatisPlusConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

// 不放宽 scanBasePackages：ti-common 的公共件（异常映射、Jackson 定制、traceId 过滤器）
// 由自动配置注册（META-INF/spring/...AutoConfiguration.imports）。
// 宽扫描会把 common 中依赖 optional 组件的配置类（如 MybatisPlusConfig）一并拖入，
// 未引该依赖的服务启动即 NoClassDefFoundError——已实测，见 tasks P-13。
//
// MybatisPlusConfig 用 @Import 显式引入（tasks 1.2.12 的约定：MyBatis-Plus 不进自动配置，
// 由需要数据库的模块各自装配）。不写这一行的后果不是启动失败，而是**时间字段填充与逻辑删除
// 静默不生效**：created_at/updated_at 被 DDL 的 DEFAULT CURRENT_TIMESTAMP(3) 兜住，
// 表面看一切正常，等到补偿导入带原始时间、或某次「删除」把数据物理抹掉才发现。
@SpringBootApplication
@Import(MybatisPlusConfig.class)
public class CollectionApplication {

    public static void main(String[] args) {
        SpringApplication.run(CollectionApplication.class, args);
    }
}