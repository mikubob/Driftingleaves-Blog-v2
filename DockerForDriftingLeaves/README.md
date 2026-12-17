# DriftingLeaves V2 Docker 部署

## 准备产物

首次从 GitHub 克隆后，将 `Backend/config/application.yml.example` 复制为 `Backend/server/src/main/resources/application.yml`，再运行后端构建。该基础配置会随 JAR 打包，提供 `/api/v1` 路径、会话及 MyBatis 设置；生产连接信息仍通过下文的外部配置注入。

| 构建产物 | 放到部署目录 |
| --- | --- |
| `Backend/server/target/server-2.0.0-SNAPSHOT.jar` | `backend/DriftingLeaves.jar` |
| `Front/Front-Home/dist/` | `html/Home/dist/` |
| `Front/Front-Blog/dist/` | `html/Blog/dist/` |
| `Front/Front-Admin/dist/` | `html/Admin/dist/` |
| `Front/Front-Cv/dist/` | `html/CV/dist/` |

后端在仓库根目录执行 `mvn -B -ntp -f Backend/pom.xml verify` 构建；打包时已自动排除本地 `application-*.yml`，JAR 不包含生产凭据。四个前端分别执行 `pnpm install --frozen-lockfile` 和 `pnpm build`。Home、CV 使用同源反代时，构建环境里的 `VITE_API_ORIGIN` 留空。上传部署目录时带上有效的 `SSL/` 证书和私钥。

在线人数更新时先部署后端，再发布 Home、Blog、CV 的构建产物。默认 HTTPS 站点共用 `driftingleaves.xyz` 域的在线统计 Cookie。更换域名时，在三站构建环境中将 `VITE_ONLINE_COOKIE_DOMAIN` 设为三个页面主机共用的父域名，同时让后端的 `HOME_BASE_URL`、`BLOG_BASE_URL`、`CV_BASE_URL` 匹配实际页面地址。该 Cookie 独立于博客登录会话。

## 首次启动

现有 `driftingleaves` 网络应包含 `mysql_8` 和 `redis_7`。后端容器以非 root 用户 `app` 和 `prd` 环境运行，连接的 V2 数据库须事先准备。用 [V2 SQL 基线](../sql/drifting_leaves_v2.sql) 初始化时，先确认目标为空库，库名和生产配置的 `DB_URL` 一致。

在服务器的部署目录首次配置时：

1. 将 `config/application-prd.yml.example` 复制为 `config/application-prd.yml`（挂载到容器 `/app/config/application-prd.yml`，由 Spring Boot 自动加载，不纳入 Git）。
2. 将 `.env.example` 复制为 `.env`，填写当前有效的数据库、Redis、SMTP、OSS AccessKey、OAuth 凭据和 `TRUSTED_PROXIES`。已有 `.env` 时只更新相关项，保留其他配置。Compose 将这些变量明确传入后端；仅在宿主机放置 `.env` 不会自动注入容器。启用 OSS 时，凭据为空会由应用启动校验报错；显式关闭 OSS 的行为保持不变。

在服务器的部署目录执行：

```bash
docker-compose config --quiet
docker-compose pull nginx
docker-compose up -d --build
docker-compose exec nginx nginx -t
docker-compose ps
```

后端的健康检查调用 `/api/v1/home/profile`，Nginx 在后端健康检查通过后启动（`condition: service_healthy`），其健康检查访问首页静态产物。挂载的 `uploads` 卷用于临时文件和本地附件，后端重建时保留。

后端应用日志写入 `backend-logs` 卷的 `/app/logs/backend.log`，按天和文件大小归档，保留最近 15 个归档日。容器控制台日志继续使用 Compose 的容量轮转。

### 已有 V2 库升级

2026-12-02 只读核对时，现网 `mysql_8` 容器中的 `driftingleaves` 使用 MySQL 8.0.45，已有 `blog_article_file` 与 `blog_file_deletion`，历史外键已移除。从该结构升级时，按[存量库迁移说明](../sql/README.md#存量库迁移与中断恢复)备份并暂停写入，执行[统一文件引用迁移](../sql/migrations/20261202_file_references.sql)，核对回填结果后启动新版后端。

## 配置可信代理

Nginx 启动后，查询它在同一个 Docker 网络上的地址：

```bash
docker inspect --format '{{with index .NetworkSettings.Networks "driftingleaves"}}{{.IPAddress}}{{end}}' driftingleaves-nginx
```

`TRUSTED_PROXIES` 不再内置固定单 IP 回退值，未配置时后端安全忽略转发头。请在部署目录的 `.env` 设置 `TRUSTED_PROXIES=<查到的 Nginx IP>`，执行 `docker-compose up -d --no-deps backend` 让后端加载。用 `docker exec driftingleaves-backend printenv TRUSTED_PROXIES` 核对容器实际收到的值，使限流和封禁按访客 IP 生效。以后若重建 Nginx，再查一次并按实际地址更新。

配置更新后用 `docker-compose up -d --no-deps backend` 重建后端容器，单独 `restart` 不会加载新的环境变量。通过公开域名产生一次新访问，检查访客 IP 和地域；已有的 Docker 内网访问记录无法还原当时的真实 IP，保留原记录。

## 可选运维入口与验收

主 `nginx/nginx.conf` 仅包含四端业务站点，并统一开启 `server_tokens off`、安全响应头（`nginx/security-headers.conf`）及四端 `index.html` 的 `no-cache`。如需反代独立运维面板，请在服务器将 `nginx/conf.d/ops.conf.example` 复制为 `nginx/conf.d/ops.conf`（已被 Git 忽略），填写实际域名、上游地址与受信 CA 证书，并保持 `proxy_ssl_verify on` 和 `Connection $connection_upgrade`。

OSS 验收需执行一次上传、读取和删除，确认私有对象经本站接口可读，并清理本次测试文件。`InvalidAccessKeyId` 表示云端不认可当前 AccessKey，需在阿里云确认凭据有效，不能通过更改 Bucket ACL 或切换本地存储解决。

公开音乐 GET `/api/v1/blog/music/files/{fileId}/content` 默认将已公开的 OSS 音频以 302 跳转到 15 分钟有效的 HTTPS 签名地址。旧 `.env` 无需修改。未配置 CDN 时，仅标准公网 `oss-*.aliyuncs.com` 地址参与签名，内网、IP 和自定义源站继续中转。签名过期后重新请求本站路径。若客户端无法访问目标站，清空 `OSS_CDN_DOMAIN`、设置 `OSS_PUBLIC_AUDIO_REDIRECT=false` 并重建后端容器即可恢复中转。

`OSS_ENABLED=true` 时可配置 `OSS_CDN_DOMAIN=cdn.example.com` 或 `https://cdn.example.com/`，不带端口、子路径、查询或片段。重建后端容器并同步 Home、Blog、Cv 的 dist。公开 JSON 中的展示图、文章封面与正文附件、音乐封面、音频和歌词使用 `https://cdn.example.com/{objectKey}`，包含原键前缀，不签名、不经过业务服务器。文章正文通过 `fileUrls` 映射。留空沿用本站接口。`OSS_PUBLIC_AUDIO_REDIRECT` 只控制旧音乐 GET 的音频跳转。

- 保持 Bucket 和对象私有，启用 CDN 私有回源、HTTPS 和 Range，正确返回 MIME。仅放行公开对象。普通附件与私密文件可能共用目录，不能按整个 Bucket 或音频、图片目录放行。Referer 可伪造，不能用于鉴权。无法限制对象访问时请留空。
- 固定地址不会自动到期。撤回文章、隐藏音乐、删除或转私密时同步撤销对应 CDN 路径并清缓存，已签发的 OSS 地址可能持续到过期。应用只控制后续响应中是否提供直链。
- Referer 白名单需包含三端来源（如 `driftingleaves.xyz` 与 `*.driftingleaves.xyz`）。歌词跨域 GET 允许 Blog 的 HTTPS Origin，匿名读取。拒绝空来源时，直接打开、外部阅读器或隐私插件可能收到 403，RSS 保留本站附件接口。

同时部署 `nginx/nginx.conf` 和 `nginx/security-headers.conf`，执行 `nginx -t` 后重载。公开音乐中转与后台预览均开启代理缓冲（64 KiB 首缓冲、16 × 128 KiB、忙缓冲上限 256 KiB），读取超时 180 秒。验收时用单区间 Range 检查跳转后目标站或中转接口返回 206 和正确的 Content-Range，确认歌词、封面和已授权后台预览无跳转。避免记录完整签名地址。

管理端 `/api/v1/admin/files` 和 `/api/v1/admin/files/display-images` 的 Nginx 请求体上限为 129 MiB，向上游发送和读取上游响应的超时均为 180 秒。文件列表 GET 共用第一个路径。更新部署目录的 `nginx/nginx.conf` 后，检查配置并重载 Nginx，再用接近 128 MiB 的音频验证浏览器到 100% 后能收到上传成功响应。确认超出 128 MiB 的音频被拒绝，再读取并删除本次上传的文件。

手机后台使用同一管理站 HTTPS 源。旧版继续调用 `/api/v1/mobile-admin/`，其专用图片上传入口向上游发送和读取响应的超时均为 180 秒。迁移后的客户端通过同一管理站的 `/api/v1/admin/` 反代调用[已登记的共享接口](../docs/API_MOBILE_ADMIN.md#mobile-reuse)。验证代理双向保留 `Authorization`、`X-Expected-User-Id`、`If-Revision`、`X-Revision` 和 `Cache-Control`，并核对附件响应字节和 MIME 类型。

```bash
docker-compose exec nginx nginx -t && docker-compose exec nginx nginx -s reload
```

首次部署后，从浏览器验证四端的静态页面和各自的 `/api/v1/` 请求，再检查 Blog 登录和在线人数连接。
