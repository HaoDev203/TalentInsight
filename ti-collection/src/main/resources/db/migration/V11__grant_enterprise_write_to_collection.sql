-- V11：导入时按「省份 + 城市」自动建档（tasks §0.1 P-42 裁决，2026-12-06）
--
-- 【为什么要有这一版】
-- 在此之前 ti_collection 对 ent_enterprise / job_title 只有 SELECT（V2 授权），
-- 于是「导入一份全新客户表」必然整批逐行拒收：job_post.job_title_id 是 NOT NULL 外键，
-- 而它指向的企业与职位在本库不存在、采集侧又写不进去。P-42 一直挂着这条。
-- 人类裁决（2026-12-06）：数据导入的语义就是「导入库里没有的数据」，故放开采集侧建档。
--
-- 【V2 / V9 注释里的旧口径由此失效，不是被忽视】
-- 那两版写着「企业/职位只由 ti_governance 写」，在 V11 之后对导入场景不再成立。
-- 迁移只前进、不改历史文件，口径订正记录在 db-design §6.4 与 tasks P-42 的结案说明里。
--
-- 【只授 INSERT，刻意不授 UPDATE / DELETE】
--   INSERT —— 建档所必需：按 name_norm 查不到就建一条（find-or-create）
--   UPDATE —— 不授：导入不修改既有企业/职位的属性，避免一次导入改掉存量主数据
--   DELETE —— 不授：D-41 规定业务表只做逻辑删除，物理 DELETE 仅有 sys_user_role 一个例外（V7）
-- 换言之，本次放开的是「能新建」，不是「能改写」，更不是「能删除」。

GRANT INSERT ON `talent_insight`.`ent_enterprise` TO 'ti_collection'@'%';
GRANT INSERT ON `talent_insight`.`job_title`     TO 'ti_collection'@'%';
