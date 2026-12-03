-- =============================================================================
-- V6__widen_enterprise_province.sql
-- 承 spec v2.4（D-36）/ plan v0.32 / db-design v0.21：
-- `ent_enterprise.province` 值域由「江苏/浙江/上海/安徽」放宽到中国大陆 31 个省级行政区。
--
-- 为什么不直接改 V1：
--   V1 已在开发库与演示库执行过，改动它会让 flyway_schema_history 里的 checksum 与
--   磁盘文件对不上，下次启动直接 README 级报错：
--   "Migration checksum mismatch for migration version 1"。
--   放宽值域是**可累加的约束变更**，用新脚本 DROP + ADD 就能让「历史库升级」与
--   「全新库从 V1 顺序执行」走到同一终态，这是 Flyway 的正确用法。
--
-- 为什么不直接把 CHECK 删掉：
--   约束强度必须保住。放宽到 31 值是「白名单变长」，不是「不再校验」——
--   省列出现「郑州市」「江苏省」「纽约」这类值仍然是采集或归一的错误，
--   应当写入失败，而不是存进库等到质检环节才发现。故仍用枚举白名单。
--
-- 索引/视图影响：零。`ix_ent_prov_city (province, city)` 的查询形态不变，
--   值域变长不影响索引选择；`v_enterprise_for_report` 直接透传 province，无需重建。
-- =============================================================================

-- 1) 列注释同步（值域说明写在列上，避免下一个人读 COMMENT 得到过期信息）
ALTER TABLE `ent_enterprise`
    MODIFY COLUMN `province` VARCHAR(8) NOT NULL
    COMMENT '所在省（简称）；中国大陆 31 个省级行政区，v2.4 由长三角四地放宽（spec D-36）';

-- 2) 换约束：先删旧的再建新的（MySQL 8 不支持 ALTER CHECK 直接改值域）
ALTER TABLE `ent_enterprise` DROP CHECK `ck_ent_01`;

ALTER TABLE `ent_enterprise`
    ADD CONSTRAINT `ck_ent_01` CHECK (
        `province` IN (
            '北京','天津','河北','山西','内蒙古',
            '辽宁','吉林','黑龙江',
            '上海','江苏','浙江','安徽','福建','江西','山东',
            '河南','湖北','湖南','广东','广西','海南',
            '重庆','四川','贵州','云南','西藏',
            '陕西','甘肃','青海','宁夏','新疆'
        )
    );
