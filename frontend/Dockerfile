# =============================================================================
# frontend/Dockerfile — 纯静态 SPA（Vue 3 + Vite 8）的容器化打包
#
# 运行模式判定：**纯静态站点**，用 nginx 静态托管，不用 Node 进程。
#   依据（都在仓库里，不是猜的）：
#     · vite.config.ts 只有 build.outDir='dist'，无 SSR / 无 server 端渲染配置；
#     · package.json 的依赖里没有 nuxt / next / @vue/server-renderer；
#     · 产物是 index.html + assets/，与 deploy/prod/nginx.conf 的
#       `try_files $uri $uri/ /index.html` 完全对应（plan 6.3：20 个视图全走前端路由）。
#
# ★ Node 版本的依据 —— 这里必须说清楚「不确定」的部分：
#   仓库里**没有** engines / .nvmrc / .node-version / .npmrc / packageManager 字段，
#   也就是说项目自己没声明 Node 版本。能确认的只有各依赖自己声明的 engines，
#   取三者交集（这是最硬的间接依据，比「我本机是 v22.x」可靠得多）：
#     vite    8.4.0 → ^20.19.0 || >=22.12.0
#     vitest  5.1.2 → ^22.12.0 || ^24.0.0 || >=26.0.0
#     jsdom   31.0.1 → ^22.22.2
#   → 下限 22.22.2，本机 v22.23.4 落在区间内。
#   取 node:22.22-alpine 而不是 22.12：虽然 `npm run build` 用不到 vitest/jsdom，
#   但 `npm ci` 安装全部依赖时会逐个做 engines 校验，低于 22.22.2 会刷一片
#   EBADENGINE 警告；若有人开了 engine-strict，则直接失败。
#   **不追本机小版本 22.23.4**：追小版本会让「半年后重新构建」拿到另一个 Node，
#   产物不再可复现。若将来 package.json 补了 engines，以 engines 为准并改这一行。
#
# 用法：
#   docker build -t talentinsight/frontend:0.1.0-SNAPSHOT ./frontend
#   docker run --rm -p 8088:80 talentinsight/frontend:0.1.0-SNAPSHOT
# =============================================================================

# ---------------------------------------------------------------------------
# builder：只在这里出现 Node
# ---------------------------------------------------------------------------
FROM node:22.22-alpine AS builder

WORKDIR /build

# ---- 依赖层：锁文件驱动，先于源码复制 -------------------------------------
# 只有 package.json 与 lock 变了这一层才失效，改源码不必重装依赖。
# 仓库里是 package-lock.json（无 pnpm-lock.yaml），包管理器因此确定为 npm。
COPY package.json package-lock.json ./

# npm ci 严格按 lock 安装；package.json 与 lock 不一致时**直接失败**，
# 这正是我们要的：宁可构建挂掉，也不要一个「装了和锁文件不同的依赖」的镜像。
# --no-audit/--no-fund 只是省掉两次无用的网络往返。
#
# ★ 换 npm 源 —— 与后端 Dockerfile 换 Maven 源是同一个原因，且数字同样悬殊
#   （虚机实测，同一时段）：registry.npmjs.org 264 kB/s，registry.npmmirror.com
#   4.18 MB/s。前端整套依赖约 300 MB，不换源要二十分钟以上且大概率中途断流。
#   用 ARG 暴露，海外构建机传 --build-arg NPM_REGISTRY=... 覆盖即可。
#   注意：换源只影响**下载**，装出来的树仍由 package-lock.json 决定 ——
#   ci 的完整性校验用的是 lock 里的 sha512，换源不改产物。
ARG NPM_REGISTRY=https://registry.npmmirror.com
RUN npm config set registry "$NPM_REGISTRY" \
 && npm config set fund false \
 && npm config set audit false

RUN --mount=type=cache,target=/root/.npm \
    npm ci --no-audit --no-fund

COPY . .

# .env.production（VITE_API_BASE_URL=/api/v1）随上下文带入，vite build 默认
# --mode production 会自动读取它。产物里不写死任何主机名 —— 那行注释明写
# 「换部署机器不需要重新构建」，所以**不需要**运行时注入，也不该加。
# 注意 `npm run build` 就是纯 `vite build`，不含 vue-tsc：
# 本机 ts 7.0.2 与 vue-tsc 3.3.14 不兼容的问题不会在构建里复现。
RUN npm run build

# ---------------------------------------------------------------------------
# runtime：静态资源 + nginx，不含 Node、不含 node_modules、不含源码
# ---------------------------------------------------------------------------
# ★ 必须是 `nginx:1.25`（debian），**不是** `nginx:1.25-alpine`。
#   两个原因，第二个是硬约束：
#     1. 与 docker-compose.prod.yml 里的 nginx 镜像**逐字相同**。写成 -alpine
#        就是「镜像里的 nginx」与「编排里的 nginx」成为两个事实，升版本时必漏
#        一处 —— 这条约束在注释里写着却写错成 alpine，是自相矛盾的。
#     2. 虚机本地只缓存了 `nginx:1.25`，`:1.25-alpine` 要重新拉整整一个基础层，
#        而出网实测只有几十 kB/s。
#   两者都提供 /docker-entrypoint.sh 与 /etc/nginx/templates/*.template
#   （templates 机制从 1.19 起两系都有），所以下面的 COPY 目标路径不变。
FROM nginx:1.25
#
# ★ 这里只放一份**最小 fallback** 站点配置，**不**内置项目那份生产 nginx.conf。
#   两个理由：
#     1. 生产那份的 upstream 是 `server ti-gateway:8080`（compose 网络内的服务名），
#        脱离 compose 单独 docker run 必然解析失败；
#     2. 照抄一份完整的又会变成「nginx 改一次、网关改一次」的双份契约 ——
#        deploy/prod/nginx.conf:106-108 专门反对这件事。
#   所以权威只有一份：compose 挂载的 deploy/prod/nginx.conf（覆盖主配置
#   /etc/nginx/nginx.conf，而那份里**没有** include conf.d，所以本模板不会
#   与之冲突）。镜像内这份的职责只有一条：单独 docker run 时能看到登录页。
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template

COPY --from=builder /build/dist /usr/share/nginx/html

# ★ master 进程保持 root —— 这是 prompt「优先非 root」在本项目做不到的地方，
#   原因写在这里而不是含糊过去：
#     · 生产要监听 443（tasks 7.1.2 判据「只监听 443」，nginx.conf:16-18 明写
#       不开 80，因为登录口令会明文过一次网络），绑定特权端口需要 root 或
#       CAP_NET_BIND_SERVICE；
#     · 读 /etc/nginx/certs/server.key 也需要文件权限。
#   官方镜像的标准形态就是 master(root) + worker(nginx)，worker 已是非特权用户。
#   要全非 root 只能把生产改成 8443，但那会直接违反上面的判据 —— 两害相权。
#   本镜像内的 fallback 监听 80（属特权端口，但 master 为 root，符合官方模式），
#   单独运行时无需任何额外 capability。

# 上游地址由环境变量注入，默认用 compose 网络内的服务名。
# 单独 docker run 时覆盖它即可（容器内访问宿主机要用 host.docker.internal，
# Linux 上还需 --add-host=host.docker.internal:host-gateway）。
ENV TI_UPSTREAM=http://ti-gateway:8080

EXPOSE 80

# 不写 ENTRYPOINT/CMD：nginx 官方镜像的 /docker-entrypoint.sh 里，
# 20-envsubst-on-templates.sh 会先做 `${TI_UPSTREAM}` 替换、再 exec nginx。
# 自己写 ENTRYPOINT 会绕过这个顺序，配错时 nginx 会带着空 upstream 静默启动。
