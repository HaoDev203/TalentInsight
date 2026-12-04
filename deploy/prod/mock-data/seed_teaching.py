# -*- coding: utf-8 -*-
"""TalentInsight 教学侧演示数据（course / knowledge_point / kp_skill_tag）。

**只插数据，不建表**：三张表由 V3__teaching_schema.sql 建好并已冻结（plan 4.5），
本脚本一句 CREATE / ALTER 都没有。

## 为什么要有这批数据

`v_course_skill_coverage`（V3 §E）是 course ⋈ knowledge_point ⋈ kp_skill_tag ⋈ skill_tag
的三表投影。三张表一直是 0 行，于是课程缺口分析在 `CurriculumGapAnalyzer:129` 的
`supply.isEmpty()` 处直接落到「依据不足：课程技能标签基线为空」——供给侧一个输入都没有。

## 造完后会发生什么（重要，别误判成失败）

链路会**往前走一格**，但不会直接出结论：

| 关卡 | 造数前 | 造数后 |
| --- | --- | --- |
| supply.isEmpty()（Analyzer:129） | true → 依据不足 | false → 通过 |
| demand 标签 ≥ 3（Analyzer:134） | 9 个未映射外部标签 → 已通过 | 同左 |
| llm.call（Analyzer:144） | 走不到 | **未配置 ti.llm.base-url → 分析不可用** |

所以造完后页面上的文案会从「依据不足：课程技能标签基线为空」变成
「分析不可用：未配置 ti.llm.base-url」。**后者是造数成功的证据**，不是又一次失败。
要出真正的缺口结论，还需配置模型（ti.llm.base-url / model / key）。

## 数据的性质（必须如实声明）

**这是构造的教学演示数据，不是真实教务数据。** 课程名、学分、学时、知识点划分均按
「软件工程专业常见课程体系」拟定，用于演示「课程供给 ↔ 岗位需求」的对比关系；
真实课程数据应走导入流程（imp_task）落库。

设计上故意留 7 个课程技能标签无课程承载（Spring 框架 / 数据结构与算法 / Python 编程 /
机器学习基础 / C++ 程序设计 / Redis 缓存 / 微服务架构），使「课程缺口」有可讲的内容。

## 用法

    python seed_teaching.py --dry-run   # 只打印计划与将要影响的行数，不写库
    python seed_teaching.py             # 幂等重建（先删自己造的 7 门课，再插）

清理范围仅限 `COURSES` 里那 7 个课程名，且按外键反序：
kp_skill_tag → knowledge_point → course。不碰手工录入的其他课程。

依赖：pymysql（本机装在 D:\\_tmpdoc\\pylibs，运行时加 PYTHONPATH）
"""
from __future__ import annotations

import sys

DB = dict(host="192.168.74.200", port=3306, user="ti_migrator",
          password="TiDev#2026", database="talent_insight", charset="utf8mb4")

# ---------------------------------------------------------------------------
# 课程 → 知识点 → 技能标签
#
# 技能标签一律用**名称**引用，运行时按名查 id：seed_demo.py 里课程标签是按
# enumerate 硬编码 1..16 的，库重建或标签顺序变化后那个映射会静默错位——
# 错位不会报错，只会让「课程覆盖了哪些技能」变成另一批技能，最难发现。
# ---------------------------------------------------------------------------
COURSES = [
    dict(name="Java 程序设计", major="软件工程", credit=6.0, hours=96, status="在用",
         kps=[
             dict(code="KP-JAVA-01", name="面向对象与基础语法", tags=["Java 程序设计"]),
             dict(code="KP-JAVA-02", name="集合、异常与 IO", tags=["Java 程序设计"]),
         ]),
    dict(name="数据库原理与应用", major="软件工程", credit=4.0, hours=64, status="在用",
         kps=[
             dict(code="KP-DB-01", name="关系模型与 SQL", tags=["MySQL 数据库"]),
             dict(code="KP-DB-02", name="索引与事务", tags=["MySQL 数据库"]),
         ]),
    dict(name="Web 前端开发", major="软件工程", credit=4.0, hours=64, status="在用",
         kps=[
             dict(code="KP-WEB-01", name="HTML 与 CSS 布局", tags=["Web 前端开发"]),
             dict(code="KP-WEB-02", name="JavaScript 与 DOM", tags=["Web 前端开发"]),
             dict(code="KP-WEB-03", name="Vue 组件化", tags=["Vue 框架"]),
         ]),
    dict(name="软件测试技术", major="软件工程", credit=3.0, hours=48, status="在用",
         kps=[
             dict(code="KP-TEST-01", name="黑盒用例设计", tags=["软件测试基础"]),
             dict(code="KP-TEST-02", name="接口自动化测试", tags=["软件测试基础"]),
         ]),
    dict(name="计算机网络", major="软件工程", credit=3.5, hours=56, status="在用",
         kps=[
             dict(code="KP-NET-01", name="TCP/IP 协议栈", tags=["计算机网络"]),
             # 一个知识点挂两个标签：演示多对多，也是「HTTP 与安全」的真实形态
             dict(code="KP-NET-02", name="HTTP 与安全基础", tags=["计算机网络", "信息安全基础"]),
         ]),
    dict(name="Linux 与容器技术", major="软件工程", credit=3.0, hours=48, status="在用",
         kps=[
             dict(code="KP-LINUX-01", name="Shell 与系统管理", tags=["Linux 操作系统"]),
             dict(code="KP-LINUX-02", name="Docker 与容器编排", tags=["Docker 容器技术"]),
         ]),
    # 拟新增的课故意不给知识点：status 三态要有样例，且无 KP 时它不进覆盖视图
    dict(name="云原生微服务架构", major="软件工程", credit=3.0, hours=48, status="拟新增",
         kps=[]),
]


def plan() -> tuple[int, int, int]:
    """返回 (课程数, 知识点数, 关联数)，顺带校验数据自洽。"""
    courses = len(COURSES)
    kps = sum(len(c["kps"]) for c in COURSES)
    links = sum(len(k["tags"]) for c in COURSES for k in c["kps"])
    names = [c["name"] for c in COURSES]
    if len(set(names)) != courses:
        raise ValueError("课程名重复：uk_course_name(name,is_deleted) 会直接拒插")
    for c in COURSES:
        codes = [k["code"] for k in c["kps"]]
        if len(set(codes)) != len(codes):
            raise ValueError(f"课程「{c['name']}」内 code 重复：uk_kp_code(course_id,code)")
        if c["credit"] <= 0 or c["hours"] <= 0:
            raise ValueError(f"课程「{c['name']}」学分或学时非正：ck_course_35/36")
        if c["status"] not in ("在用", "停开", "拟新增"):
            raise ValueError(f"课程「{c['name']}」status 越界：ck_course_37")
    return courses, kps, links


def main(dry_run: bool) -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass

    courses, kps, links = plan()
    print(f"计划：课程 {courses} / 知识点 {kps} / 知识点-技能关联 {links}")

    import pymysql

    conn = pymysql.connect(**DB, autocommit=False)
    try:
        with conn.cursor() as cur:
            # ---- 1. 技能标签按名换 id，缺一个就中止 ----
            wanted = sorted({t for c in COURSES for k in c["kps"] for t in k["tags"]})
            placeholders = ",".join(["%s"] * len(wanted))
            cur.execute(
                "SELECT name, id FROM skill_tag "
                "WHERE is_deleted = 0 AND tag_type = '课程技能标签' AND name IN (" + placeholders + ")",
                wanted)
            tag_id = {name: tid for name, tid in cur.fetchall()}
            missing = [n for n in wanted if n not in tag_id]
            if missing:
                raise SystemExit(
                    "以下课程技能标签在库里不存在，先用 seed_demo.py 造标签基线：" + "、".join(missing))
            print(f"技能标签映射 {len(tag_id)} 个："
                  + "、".join(f"{n}={tag_id[n]}" for n in wanted))

            # ---- 2. 幂等清理：只删本脚本造的那 7 门课（外键反序）----
            names = [c["name"] for c in COURSES]
            ph = ",".join(["%s"] * len(names))
            cur.execute(f"SELECT id FROM course WHERE name IN ({ph})", names)
            old_ids = [r[0] for r in cur.fetchall()]

            if old_ids:
                id_ph = ",".join(["%s"] * len(old_ids))
                # 先删关联（kp_skill_tag 无 is_deleted，物理删）
                cur.execute(
                    "DELETE ks FROM kp_skill_tag ks JOIN knowledge_point kp "
                    "ON ks.knowledge_point_id = kp.id WHERE kp.course_id IN (" + id_ph + ")",
                    old_ids)
                n_link = cur.rowcount
                cur.execute(
                    "DELETE FROM knowledge_point WHERE course_id IN (" + id_ph + ")", old_ids)
                n_kp = cur.rowcount
                cur.execute("DELETE FROM course WHERE id IN (" + id_ph + ")", old_ids)
                n_course = cur.rowcount
                print(f"清理旧数据：课程 {n_course} / 知识点 {n_kp} / 关联 {n_link}")
            else:
                print("清理旧数据：无（首次造数）")

            if dry_run:
                conn.rollback()
                print("--dry-run：已回滚，未写库")
                return 0

            # ---- 3. 按 course → knowledge_point → kp_skill_tag 顺序插入 ----
            n_kp = n_link = 0
            for c in COURSES:
                cur.execute(
                    "INSERT INTO course (name, major, credit, hours, status) "
                    "VALUES (%s,%s,%s,%s,%s)",
                    (c["name"], c["major"], c["credit"], c["hours"], c["status"]))
                course_id = cur.lastrowid
                for k in c["kps"]:
                    cur.execute(
                        "INSERT INTO knowledge_point (course_id, code, name) VALUES (%s,%s,%s)",
                        (course_id, k["code"], k["name"]))
                    kp_id = cur.lastrowid
                    n_kp += 1
                    for tag_name in k["tags"]:
                        cur.execute(
                            "INSERT INTO kp_skill_tag (knowledge_point_id, skill_tag_id) "
                            "VALUES (%s,%s)", (kp_id, tag_id[tag_name]))
                        n_link += 1

            # ---- 4. 同事务内自检：视图必须与计划一致，否则整体回滚 ----
            cur.execute("SELECT COUNT(*) FROM v_course_skill_coverage")
            cov_rows = cur.fetchone()[0]
            cur.execute(
                "SELECT COUNT(DISTINCT course_id), COUNT(DISTINCT skill_tag_id) "
                "FROM v_course_skill_coverage")
            cov_courses, cov_tags = cur.fetchone()
            cur.execute(
                "SELECT COUNT(*) FROM skill_tag WHERE is_deleted=0 AND tag_type='课程技能标签'")
            all_course_tags = cur.fetchone()[0]

            if cov_rows != links:
                raise RuntimeError(f"视图行数 {cov_rows} 与计划关联数 {links} 不一致，已回滚")
            print(f"写入完成：课程 {courses} / 知识点 {n_kp} / 关联 {n_link}")
            print(f"覆盖视图：{cov_rows} 行，承载课程 {cov_courses} 门、技能标签 {cov_tags} 个"
                  f"（全部课程标签 {all_course_tags} 个，未覆盖 {all_course_tags - cov_tags} 个）")

            # ---- 5. 缺口链路体检：告知下一道闸在哪 ----
            cur.execute("SELECT COUNT(*) FROM skill_tag WHERE is_deleted=0 "
                        "AND tag_type='外部技能标签' AND mapped_to_id IS NULL")
            unmapped = cur.fetchone()[0]
            print(f"需求侧未映射外部标签 {unmapped} 个（阈值 ≥3：{'通过' if unmapped >= 3 else '不足'}）")
            print("下一步：缺口分析将不再报「课程基线为空」，而报「未配置 ti.llm.base-url」"
                  "——这是造数成功的标志，不是失败。")

        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()
    return 0


if __name__ == "__main__":
    sys.exit(main("--dry-run" in sys.argv))
