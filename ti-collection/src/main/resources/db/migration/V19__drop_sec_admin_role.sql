-- V19__drop_sec_admin_role.sql
-- 裁撤「安全管理员」角色与 sec 账号（spec v3.22 / plan v0.72 / db-design v0.36 / tasks 1.3.19）
--
-- 用户裁决（2026-12-10）：「把这个角色删除吧，不需要了」。
-- 连带裁决：sec 账号一并软删；三员分立（BI-07）条款不动，只注记「角色本期不设」。
--
-- 为什么删行必须走迁移、而不能由接口做：
--   V2 只给 ti_system 授了 sys_role 的 SELECT / INSERT / UPDATE；
--   V7 的物理 DELETE 白名单只有 sys_user_role（D-41）。
--   角色是封闭枚举，其收缩属 DDL 级变更，必须由 ti_migrator 在迁移通道里完成——
--   这是 D-41 的一处有据例外（一次性字典收缩 + 可审计），不是扩权。
--
-- 为什么角色行物理删、账号软删：
--   sys_role 没有 is_deleted 列，也不该加：软删会让 RoleCode.valueOf('SEC_ADMIN')
--   读出一个枚举里已不存在的值（SysRoleRepositoryImpl#toDomain 正是这么解析的），
--   于是 GET /system/roles 直接 500。角色是封闭枚举，删掉就是删掉。
--   账号是「人」，走 sys_user.is_deleted，历史操作日志与审计链保留。
--
-- 顺序不可反：fk_ur_56 是 ON DELETE RESTRICT，先删 sys_user_role 再删 sys_role，
--   否则报 1451（Cannot delete or update a parent row）。
--
-- 不改 ck_role_71 的四个值：「安全管理」类别保留——三员分立条款未撤，
--   SeparationOfDutyValidator 的 SECURITY 核心权限集与 PermissionCode.SECURITY_POLICY_CONFIGURE
--   一并保留，只是本期没有任何角色能持有它。恢复角色时只需补一枚举值 + 一行种子。
--
-- 幂等：重复执行时两个 DELETE 影响 0 行、UPDATE 因 is_deleted=0 条件不再命中，均不报错。

DELETE ur FROM sys_user_role ur
    JOIN sys_role r ON r.id = ur.role_id
    WHERE r.code = 'SEC_ADMIN';

DELETE FROM sys_role WHERE code = 'SEC_ADMIN';

UPDATE sys_user
SET is_deleted = 1,
    status     = '停用'
WHERE username = 'sec'
  AND is_deleted = 0;
