# =============================================================================
# Dockerfile — 后端 6 个 Spring Boot 服务的**单一**构建定义（多阶段）
#
# 为什么是一份 Dockerfile + ARG SERVICE，而不是 6 份：
#   6 个可运行模块（ti-gateway / collection / governance / analysis / resource /
#   system）共享同一个 parent pom、同一个 Boot 版本、同一个 JRE，差异只有模块名
#   与 jar 名。分 6 份会让「升一次版本改 6 个文件、漏一个就出两套运行时」成为常态。
#
# ★ ARG SERVICE 只声明在 runtime 阶段，**不**在 builder 阶段。
#   ARG 一旦在某阶段被声明且值变化，该阶段之后的层缓存全部失效。若把 ARG 放在
#   builder，6 次构建会各自重新下载一遍 Spring Cloud 全套依赖（首次构建尤其明显）。
#   放在 runtime，builder 阶段与 SERVICE 无关 —— 第 2~6 次构建直接命中缓存。
#
# ★ 必须 -DskipTests，且与 deploy/dev/build.sh:31 保持同一个命令：
#   根 pom 的 surefire 把 **/*IT.java 放进了 includes（刻意的，为了让 mvn package
#   这一条命令就跑集成测试，见 pom.xml:239-256）。容器里没有库、没有 Nacos，
#   那些 IT 必然失败并中止构建。用同一个命令是为了「镜像里的 jar」与
#   「build.sh 产出的 jar」在字节层面可互相替代。
#
# ★ 依赖 BuildKit（--mount=type=cache）。Docker 23+ 默认开启；
#   DOCKER_BUILDKIT=0 的旧环境会在 RUN 处报 "unknown flag: --mount"。
#   刻意不写 `# syntax=docker/dockerfile:1` —— 那会让构建先去 docker.io 拉
#   前端语法镜像，在离线/校园网环境是最常见的失败点。
#
# 用法（6 个模块各一次，SERVICE 取值见 deploy/dev/build.sh:21 的 MODULES）：
#   docker build --build-arg SERVICE=ti-gateway -t talentinsight/ti-gateway:0.1.0-SNAPSHOT .
# 或一次全建（推荐，见 deploy/prod/docker-compose.build.yml）：
#   docker compose -f docker-compose.prod.yml -f docker-compose.build.yml build
# =============================================================================

# ---------------------------------------------------------------------------
# builder：完整 JDK + Maven，只用来产出 *-exec.jar，最终镜像里不留痕迹
#
# 用 3.9-eclipse-temurin-17 而不是 -21：项目 <java.version>17</java.version>
# （pom.xml:35）。拿 21 编 target 17 能过，但会留下一批 toolchain 警告，
# 且 Boot 3.5 在 21 上的反射/代理提示更多，构建输出不再干净。
# 项目**没有 mvnw**（根目录既无 wrapper 也无 .mvn），所以只能用镜像自带的 mvn ——
# 这不是偷懒，是仓库里确实没有可以用的 wrapper。
# ---------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS builder

# ★ 给 Maven 堆封顶，不是性能调优，是**防被 OOM kill**。
#   构建机（虚机）总内存 8 GiB，且构建时还有约 10 个业务容器在跑（实测
#   available 仅 4.3 GiB）。JVM 默认按容器可用内存的比例取上限，-T1C 在
#   8 核上并行编译 6 个模块会一路涨到把宿主机吃空，表现为构建进程被内核
#   SIGKILL、日志停在某一模块且没有任何 Java 异常。
#   1500m 够 6 模块并行编译（每模块 javac 是独立进程内编译，不吃大堆）；
#   MaxMetaspaceSize 一并封顶，避免大量反射/注解处理器把元空间撑爆。
#   构建机内存充裕时这两条也不会拖慢速度。
ENV MAVEN_OPTS="-Xmx1500m -XX:MaxMetaspaceSize=512m"

# ★ 换 Maven 镜像源 —— 这不是"可选优化"，是能否构建完成的前提。
#   虚机实测（同一台 8 核虚机，同一时段）：
#     repo.maven.apache.org         6 ~ 224 kB/s（抖动极大，多数时刻在 10 kB/s 级）
#     maven.aliyun.com/.../public   3.0 MB/s（1.9 MB 的 spring-core jar 实测 0.65 s）
#   全套 Spring Cloud 依赖约 500 MB：前者要几十小时，后者 3 分钟。
#   不换源就永远构建不完，而现象是"构建还在跑"，不是报错 —— 最容易误判成卡死。
#
#   写到 Maven 的**全局** conf（/usr/share/maven/conf/settings.xml）而不是
#   ~/.m2/settings.xml：下面的 RUN 用了 --mount=type=cache,target=/root/.m2，
#   把 settings.xml 放进那个缓存卷，会让"缓存被 prune 之后设置凭空消失"
#   成为一个隐式依赖。
#   ARG 暴露是为了让它可覆盖：海外构建机传 --build-arg MAVEN_MIRROR=... 即可。
ARG MAVEN_MIRROR=https://maven.aliyun.com/repository/public
RUN printf '%s\n' \
      '<?xml version="1.0" encoding="UTF-8"?>' \
      '<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">' \
      '  <mirrors><mirror>' \
      '    <id>build-mirror</id><name>build mirror</name>' \
      '    <mirrorOf>central</mirrorOf>' \
      "    <url>${MAVEN_MIRROR}</url>" \
      '  </mirror></mirrors>' \
      '</settings>' \
      > /usr/share/maven/conf/settings.xml

WORKDIR /build

# ---- 依赖层：只复制 pom，先把 .m2 灌热 -------------------------------------
# 多模块**不能只复制根 pom**：ti-common 是兄弟依赖，各模块 pom 里的
# <dependency> 要靠子模块 pom 才能解析出坐标。少复制一个，go-offline 会
# 报 "Could not resolve com.njuit.ti:ti-xxx"。
# ti-arch-test 也在这里：它在 <modules> 里（pom.xml:31），聚合构建必须看到它。
COPY pom.xml                ./
COPY ti-common/pom.xml      ti-common/pom.xml
COPY ti-gateway/pom.xml     ti-gateway/pom.xml
COPY ti-collection/pom.xml  ti-collection/pom.xml
COPY ti-governance/pom.xml  ti-governance/pom.xml
COPY ti-analysis/pom.xml    ti-analysis/pom.xml
COPY ti-resource/pom.xml    ti-resource/pom.xml
COPY ti-system/pom.xml      ti-system/pom.xml
COPY ti-arch-test/pom.xml   ti-arch-test/pom.xml

# go-offline 在聚合 pom 上失败率不低（它会尝试解析全部插件与兄弟模块的传递依赖，
# 而此时兄弟模块的 jar 还不存在）。**允许它失败**：这一层只是为了在「pom 没变、
# 源码变了」时省掉重复下载；真缺依赖时下面的 package 会补上。
# 日志里出现 ERROR 不代表构建失败，看最后一行的 BUILD SUCCESS/FAILURE。
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -T1C -pl ti-common,ti-gateway,ti-collection,ti-governance,ti-analysis,ti-resource,ti-system -am \
        dependency:go-offline -DskipTests || true

# ---- 源码层：pom 变了才失效；只改源码时从这一层往上重跑 ---------------------
# 上下文已被根 .dockerignore 收敛到「源码 + pom」，frontend/、target/、
# node_modules/、deploy/dev/app/、.workbuddy/ 都在外面。
COPY . .

# ★ 用 -pl ... -am 显式列出要构建的模块，**刻意排除 ti-arch-test**：
#   它是纯架构约束测试模块（AchUnit），运行镜像不需要它的任何字节；
#   而 -DskipTests 只跳「运行」、仍会「编译」它的上百个测试类，白白多下载
#   archunit/junit 并拖长构建。它在 <modules> 里（pom.xml:31），所以上面
#   必须保留它的 pom.xml —— 少了那份，Maven 解析聚合 reactor 时会直接报
#   "Child module ti-arch-test of .../pom.xml does not exist"。
#   -am 会自动把 ti-common 这类被依赖的兄弟模块拉进来，不需要在列表里额外说明。
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -T1C -pl ti-common,ti-gateway,ti-collection,ti-governance,ti-analysis,ti-resource,ti-system -am \
        package -DskipTests

# ---------------------------------------------------------------------------
# runtime：只要一个 exec jar + JRE
# ---------------------------------------------------------------------------
# ★ tag 必须与编排里写的**逐字相同**：docker-compose.prod.yml 用的是
#   `eclipse-temurin:17-jre`，不是 `:17-jre-jammy`。两者是不同 tag（前者是
#   jammy 的别名发布，但本地可能只缓存了其中一个），写错就要多拉 47 MB 基础层，
#   而虚机出网只有几十 kB/s。commit 前用 `docker images | grep eclipse-temurin` 核对。
FROM eclipse-temurin:17-jre

# 为什么是 jammy 而不是 alpine：
#   项目挂了 logstash-logback-encoder（pom.xml:51）且容器 TZ=Asia/Shanghai。
#   musl 与 glibc 在时区解析、strftime 上有已知差异，日志时间偶发偏移 ——
#   这是交付现场最难查的一类问题（数据看着对，时间戳差 8 小时）。
#   而且现有编排（dev/prod 两套 compose）全部用 17-jre(jammy)，
#   runtime 换成 alpine 会让「镜像里的运行时」与「文档写的运行时」不一致。
#   代价：base layer 约多 80 MB，但 6 个镜像共享同一份，磁盘实际只多一次。
#
# ★ 非 root：UID/GID 10001。
#   只在这里建目录与属主是不够的 —— 见文件末尾的「部署侧必须配合」。
RUN groupadd --gid 10001 app \
 && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin app \
 && mkdir -p /app/logs \
 && chown -R 10001:10001 /app

WORKDIR /app

# ★ 只在这里声明：builder 阶段不受它影响，6 次构建复用同一份编译缓存
ARG SERVICE

# 产物路径与 build.sh:35 的 $ROOT/$m/target/$m-0.1.0-SNAPSHOT-exec.jar 完全一致。
# 必须是 *-exec.jar：Boot repackage 前的薄 jar 没有 Main-Class/Start-Class，
# java -jar 会报 "no main manifest attribute"（build.sh:12-15 有同样的告诫）。
COPY --from=builder --chown=10001:10001 \
     /build/${SERVICE}/target/${SERVICE}-0.1.0-SNAPSHOT-exec.jar /app/app.jar

USER 10001:10001

# 容器语义的默认值，不依赖使用者记得手传：
#   NACOS_DISCOVERY_ENABLED 在 bootstrap.yml:25 缺省 false（那是为了本机
#   `java -jar` 调试，注释写得很清楚「日常不该为中间件没起付启动失败的代价」）。
#   但镜像一出厂就是容器形态，默认必须反过来，否则 docker run 起来后网关
#   解析不了 lb://（gateway-routes.yml 全部是 lb://），表现为全站 503。
ENV TZ=Asia/Shanghai \
    LOG_DIR=/app/logs \
    NACOS_ADDR=nacos:8848 \
    NACOS_DISCOVERY_ENABLED=true \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70"

# 刻意不写 EXPOSE：6 个服务端口各不相同（8080 / 8101~8106，8105 已随 ti-report
# 空出且不复用），由编排的 SERVER_PORT 注入。写死一个只会误导下一个读者
# —— 这也正是 build.sh:12-15 关于「文件名对不上」那类事故的同构版本。

ENTRYPOINT ["java", "-jar", "/app/app.jar"]

# =============================================================================
# ★ 部署侧必须配合的两件事（否则「非 root」会静默失效）
#
#   1. compose 里显式 user: "10001"（或让镜像 ENV 生效后不再设 user）。
#   2. 宿主机日志目录属主要改成 10001：
#        sudo chown -R 10001:10001 ./logs
#      编排里是 ${LOG_ROOT:-./logs}:/app/logs，宿主机目录属主默认是部署用户
#      （通常 UID 1000），容器内 10001 写不进去。
#
#   后果不是「启动失败」，而是：应用照常启动、接口照常响应、**日志全丢**，
#   只在 stderr 闪一条 permission denied。这类问题在演示现场极难发现，
#   因为界面上一切正常。
# =============================================================================
