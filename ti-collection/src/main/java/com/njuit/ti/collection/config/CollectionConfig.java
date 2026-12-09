package com.njuit.ti.collection.config;

import com.njuit.ti.common.storage.DownloadTokenService;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.storage.LocalFileStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 采集域生产装配（tasks 5.1.1、5.3、5.4 的最小接线）。
 *
 * <p>四个 bean 都是「应用服务需要、但没有天然归属」的东西：
 * <ul>
 *   <li>{@code Clock}——{@code ExtractStateWriteBackService} 要注入时钟才能断言完成时刻；</li>
 *   <li>{@code headerAliases} / {@code requiredFields}——导入向导的模板口径；</li>
 *   <li>{@code FileStorage}——受理即落盘（异步导入的前提）。</li>
 * </ul>
 *
 * <p><b>{@code @Profile("!test")}</b>：测试用自己的内存实现，两者不能同时进容器
 * （同类型两个候选会让按接口注入直接失败）。测试侧通过 {@code @ActiveProfiles("test")} 排除本类。
 */
@Profile("!test")
@Configuration
public class CollectionConfig {

    /** 应用进程统一时钟：测试里可换固定时钟，生产走系统默认时区。 */
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    /**
     * 上传落盘根目录。
     *
     * <p>默认 {@code ./data/uploads} 而不是系统临时目录：临时目录会被清理进程删掉，
     * 而导入任务可能几分钟后才被异步读取，中途丢文件的表现是「排队中的任务莫名校验失败」。
     */
    @Bean
    public FileStorage fileStorage(@Value("${ti.storage.root:./data/uploads}") String root,
                                                DownloadTokenService tokens) {
        return new LocalFileStorage(Path.of(root), tokens);
    }

    @Bean
    public Map<String, List<String>> headerAliases() {
        return defaultHeaderAliases();
    }

    @Bean
    public Set<String> requiredFields() {
        return defaultRequiredFields();
    }

    /**
     * 系统列 → 模板里可能出现的表头写法（tasks 3.1.4 的别名表口径）。
     *
     * <p>标准表头自己也要列进来：业务方直接在模板里写「职位名称」时就该命中，
     * 不能因为「那是标准写法所以不用配」而落到人工映射。
     *
     * <p>用 {@link Map#ofEntries} 而不是 {@link Map#of}：后者最多十个键值对，
     * 多出来的参数只会报「找不到合适的方法」，不会告诉你是数量超了。
     *
     * <p>写成静态方法供测试复用：测试若各写一份，验的就不是生产口径，
     * 而「测试绿、线上映射错」这类问题只会在业务人员上传时暴露。
     */
    public static Map<String, List<String>> defaultHeaderAliases() {
        return Map.ofEntries(
                Map.entry("titleNameRaw", List.of("职位名称", "岗位名称", "招聘职位")),
                Map.entry("enterpriseNameRaw", List.of("企业名称", "公司名称", "单位名称")),
                Map.entry("workCity", List.of("工作城市", "城市", "工作地点")),
                Map.entry("sourceUrl", List.of("原始链接", "链接", "来源链接")),
                Map.entry("externalNo", List.of("外部编号", "岗位编号")),
                Map.entry("headcount", List.of("招聘人数", "人数")),
                Map.entry("salaryMin", List.of("薪资下限", "最低薪资")),
                Map.entry("salaryMax", List.of("薪资上限", "最高薪资")),
                Map.entry("education", List.of("学历要求", "学历")),
                Map.entry("experience", List.of("经验要求", "工作经验", "经验")),
                Map.entry("jdText", List.of("职位描述", "岗位职责", "JD")),
                Map.entry("originalPublishTime", List.of("发布时间", "发布日期")));
    }

    /** 模板必填列：缺任何一列，整批在格式级就失败（与逐行缺失区分）。 */
    public static Set<String> defaultRequiredFields() {
        return Set.of("titleNameRaw", "enterpriseNameRaw", "workCity");
    }
}
