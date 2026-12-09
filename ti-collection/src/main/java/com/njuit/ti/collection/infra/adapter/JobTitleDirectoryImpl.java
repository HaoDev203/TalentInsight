package com.njuit.ti.collection.infra.adapter;

import com.njuit.ti.collection.domain.repository.JobTitleDirectory;
import com.njuit.ti.collection.infra.mapper.EnterpriseLookupMapper;
import com.njuit.ti.collection.infra.mapper.JobTitleLookupMapper;
import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.enums.SourceChannel;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * {@link JobTitleDirectory} 的 MySQL 实现（tasks 5.1.1 查询、5.1.5 建档）。
 *
 * <p>两步查询而不是一条 JOIN：企业未建档时要能回答「是缺企业，还是缺职位」——
 * 合成一条 JOIN 后两种缺失都只剩 {@code null}，用户不知道该去补哪一条。
 *
 * <p><b>建档的并发处理。</b>企业表有唯一键 `uk_ent_name_norm(name_norm, is_deleted)`，
 * 两个导入线程同时建同一家企业时必有一条撞键；撞键不是错误，正说明别人已经建好了，
 * 所以捕获 `DuplicateKeyException` 后**重查一次**即可，不向上抛。
 * 职位表没有业务唯一键（db-design 明确「同一企业同名职位可多条」），故只能是「先查再插」，
 * 极端并发下可能建出两条同名职位——已登记为已知限制，不做分布式锁。
 *
 * <p><b>`name_norm` 只做去首尾空白</b>：与 `EnterpriseLookupMapper` 的查重键保持一致，
 * 两边口径一旦不同就会出现「插入成功但下次查不到」的静默重复。
 */
@Profile("!test")
@Repository
public class JobTitleDirectoryImpl implements JobTitleDirectory {

    private final EnterpriseLookupMapper enterprises;
    private final JobTitleLookupMapper titles;

    public JobTitleDirectoryImpl(EnterpriseLookupMapper enterprises, JobTitleLookupMapper titles) {
        this.enterprises = enterprises;
        this.titles = titles;
    }

    @Override
    public Optional<Long> findJobTitleId(String enterpriseName, String titleNameRaw) {
        if (isBlank(enterpriseName) || isBlank(titleNameRaw)) {
            return Optional.empty();
        }
        Long enterpriseId = enterprises.findIdByNameNorm(nameNormOf(enterpriseName));
        if (enterpriseId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(titles.findIdByEnterpriseAndName(enterpriseId, titleNameRaw.trim()));
    }

    @Override
    public long resolveOrCreate(String enterpriseName, String titleNameRaw, String city,
                                String province, SourceChannel channel) {
        if (isBlank(enterpriseName)) {
            throw new IllegalArgumentException("企业名称为空，无法建档");
        }
        if (isBlank(titleNameRaw)) {
            throw new IllegalArgumentException("职位名称为空，无法建档");
        }
        if (channel == null) {
            throw new IllegalArgumentException("建档必须带来源渠道（BI-01 的来源三要素）");
        }
        // 省份在 Controller 已校验过一次；这里再校验一次，是因为本端口也可能被别的调用方使用，
        // 而 province 非空且只接受 31 值是 D-36 的硬约束，绕过去会写出「江苏省」这类脏值
        String provinceCode = Province.of(province == null ? null : province.trim()).code();

        long enterpriseId = ensureEnterprise(enterpriseName.trim(), city, provinceCode, channel);
        return ensureJobTitle(enterpriseId, titleNameRaw.trim());
    }

    /** 企业：按归一名查，查不到就建。撞唯一键说明他人已建，重查取 id。 */
    private long ensureEnterprise(String name, String city, String province, SourceChannel channel) {
        String nameNorm = nameNormOf(name);
        Long existing = enterprises.findIdByNameNorm(nameNorm);
        if (existing != null) {
            return existing;
        }
        try {
            enterprises.insert(name, nameNorm, province, cityOf(city, province),
                    LocalDateTime.now().withNano(0), channel.code());
        } catch (DuplicateKeyException e) {
            // 并发建档：另一线程刚插入同一 name_norm，重查即可（不吞掉「重查也失败」的情况）
        }
        Long created = enterprises.findIdByNameNorm(nameNorm);
        if (created == null) {
            throw new IllegalStateException("企业建档后仍查不到 id：" + name);
        }
        return created;
    }

    /** 职位：按 (企业, 原文名称) 查，查不到就建。本表无业务唯一键，故无撞键分支。 */
    private long ensureJobTitle(long enterpriseId, String rawName) {
        Long existing = titles.findIdByEnterpriseAndName(enterpriseId, rawName);
        if (existing != null) {
            return existing;
        }
        titles.insert(enterpriseId, rawName);
        Long created = titles.findIdByEnterpriseAndName(enterpriseId, rawName);
        if (created == null) {
            throw new IllegalStateException("职位建档后仍查不到 id：" + rawName);
        }
        return created;
    }

    /** `ent_enterprise.city` 非空；模板没给城市时退回省名（省级粒度仍比编造一个城市诚实）。 */
    private static String cityOf(String city, String province) {
        return isBlank(city) ? province : city.trim();
    }

    /** 归一名：只去首尾空白，与查重键 `uk_ent_name_norm` 的口径保持一致。 */
    private static String nameNormOf(String name) {
        return name.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
