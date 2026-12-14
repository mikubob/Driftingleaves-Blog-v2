# DriftingLeavesV2

漂流叶个人站点由主页、博客、在线简历、网页管理端和 Android 管理端组成。五个客户端连接同一个 Spring Boot 后端。博客提供文章、评论、留言、RSS 和邮件订阅，公开站点的内容与配置由管理端维护。

## 线上入口

| 客户端 | 访问地址 | 职责 | 同源 API |
| --- | --- | --- | --- |
| Home | [driftingleaves.xyz](https://driftingleaves.xyz/) | 个人资料和社交导航 | `/api/v1/home/` |
| Blog | [blog.driftingleaves.xyz](https://blog.driftingleaves.xyz/) | 文章、归档、分类与标签、评论与留言、音乐、订阅 | `/api/v1/blog/` |
| Cv | [cv.driftingleaves.xyz](https://cv.driftingleaves.xyz/) | 公开履历与技能，支持 A4 打印 | `/api/v1/cv/` |
| Admin | [admin.driftingleaves.xyz](https://admin.driftingleaves.xyz/) | 文章与附件、互动审核、站点资料、账号与权限、访问统计 | `/api/v1/admin/` |
| Android | 安装 APK，连接同一管理站 HTTPS 地址 | 工作台、审核与留言回复、文章编辑与发布、站点和用户管理、桌面小组件与提醒 | `/api/v1/admin/` 的已登记接口和 `/api/v1/mobile-admin/` |

Nginx 处理 HTTPS、HTTP 跳转和四站静态资源。各站从根路径提供页面，页面路由回退至 `index.html`，API 按表中前缀转发并保留原路径。`www.driftingleaves.xyz` 跳转到 Home 主域。Home、Blog、Cv 共用在线统计 Cookie，`/api/v1/<站点>/ws/online` 的 WebSocket 握手使用独立票据，代理转发握手时移除 Cookie。Admin 和 Blog 分别使用各自站点的会话 Cookie，Android 使用独立的 Bearer 会话。配置见 [Nginx 配置](DockerForDriftingLeaves/nginx/nginx.conf)和[接口通用协议](docs/API.md)。

## 目录与技术栈

| 路径 | 内容 |
| --- | --- |
| [Backend/](Backend/) | Maven 多模块后端，JDK 21、Spring Boot 4.1.2、Spring MVC、MyBatis-Plus、Druid、Sa-Token |
| [Front/](Front/) | 四个独立的 Vue 3、Vite 7、pnpm 工程，各自维护源码、资源、环境配置和锁文件，可分别安装、构建和部署 |
| [App-Android/](App-Android/) | Expo SDK 58、Expo Router、React Native 0.88、TypeScript，Kotlin 原生模块负责会话、文章预览、桌面小组件和后台提醒 |
| [DockerForDriftingLeaves/](DockerForDriftingLeaves/) | Docker Compose、后端运行镜像定义、Nginx 和生产配置模板 |
| [sql/](sql/) | 空库基线、增量迁移、数据库说明和可选演示数据 |
| [docs/](docs/) | 接口、后端开发及 Android 交互文档 |

后端的 [common](Backend/common/) 提供响应、配置、会话和通用工具，[entity](Backend/entity/) 定义实体、DTO 和 VO，[server](Backend/server/) 负责 HTTP、WebSocket、鉴权和业务持久化。MySQL 8.0.16+ 保存业务数据，Redis 保存会话、缓存、限流记录和短期票据。附件支持阿里云 OSS 或本地存储。邮件通过 SMTP 发送，网页第三方登录通过 JustAuth 接入 GitHub、Gitee 和 QQ，按环境启用。

## 开发入口

### 后端

1. 准备 JDK 21、Maven、隔离的 MySQL 和 Redis。空库手动导入 [SQL 基线](sql/drifting_leaves_v2.sql)，已有 V2 库按[存量库迁移说明](sql/README.md#存量库迁移与中断恢复)升级。应用配置禁用了启动时的 SQL 自动初始化。
2. 将[基础配置模板](Backend/config/application.yml.example)复制到 `Backend/server/src/main/resources/application.yml`。在同目录准备本机的 `application-dev.yml`，可按[外部配置模板](DockerForDriftingLeaves/config/application-prd.yml.example)的结构填写 MySQL、Redis 和站点参数。四个站点地址按下表填写，使用模板变量时从本机环境传入。开发环境无需邮件和对象存储时，将 `MAIL_ENABLED`、`OSS_ENABLED` 设为 `false`，并配置可写的 `UPLOAD_ROOT`。
3. 在仓库根目录构建并启动。后端默认端口为 `5922`，接口统一以 `/api/v1` 开头。

```powershell
mvn -B -ntp -f Backend/pom.xml verify
java -jar Backend/server/target/server-2.0.0-SNAPSHOT.jar --spring.profiles.active=dev --spring.config.additional-location=file:./Backend/server/src/main/resources/application-dev.yml
```

JAR 打包时排除各环境的 `application-*.yml`。上述启动命令显式加载本机开发配置。

### Web 前端

需要 Node.js `^22.18.0 || >=24.12.0` 和 pnpm `11.9.0`。进入对应项目目录执行 `pnpm install --frozen-lockfile` 和 `pnpm dev`，用 `pnpm build` 生成该端的 `dist/`。

| 工程 | 默认开发地址 | 后端站点变量 | 页面依赖 |
| --- | --- | --- | --- |
| [Front-Home](Front/Front-Home/README.md) | `http://127.0.0.1:5173` | `HOME_BASE_URL` | Vue |
| [Front-Blog](Front/Front-Blog/README.md) | `http://127.0.0.1:5174` | `BLOG_BASE_URL` | Vue Router、Pinia、Element Plus、Sass |
| [Front-Cv](Front/Front-Cv/README.md) | `http://127.0.0.1:5175` | `CV_BASE_URL` | Vue、GitHub Markdown CSS |
| [Front-Admin](Front/Front-Admin/README.md) | `http://127.0.0.1:5176` | `ADMIN_BASE_URL` | Vue Router、Element Plus、ECharts |

Vite 将本端 API 转发到 `http://localhost:5922`。后端地址不同时，按各端 `.env.example` 在 `.env.local` 设置 `API_PROXY_TARGET`。修改页面协议、主机名或端口时，同步修改后端对应的站点地址。联调三站在线人数时，在同一浏览器中用相同主机名打开 Home、Blog 和 Cv。

### Android

Windows 开发使用 PowerShell 7、Node.js 24、pnpm 11.9.0、JDK 21 和 Android SDK。Expo Prebuild 生成原生宿主，Gradle 编译 APK。SDK 与 NDK 版本见 [Android 开发环境](App-Android/README.md#windows-开发环境)，ABI 选择、生成宿主和安装开发包的步骤见[原生构建说明](App-Android/README.md#修改-kotlin-或原生配置)。

1. 通过 [SDK 配置脚本](App-Android/scripts/Set-AndroidSdk.ps1)加载本机 Android 工具链，在 `App-Android/` 执行 `pnpm.cmd install --frozen-lockfile`。
2. 参照 [Android 环境模板](App-Android/.env.example)设置 `EXPO_PUBLIC_API_BASE_URL`，填写可访问的后端源地址，省略 `/api/v1`。开发包可通过 `adb reverse` 连接本机 HTTP，正式包要求 HTTPS。
3. 首次构建并安装开发包后，运行 `pnpm.cmd exec expo start --dev-client --localhost --port 8081`，按 [Metro 和 adb 步骤](App-Android/README.md#修改-typescript-或样式)连接设备。修改 Kotlin 或 Android 配置后重新构建并安装 APK。

## 构建与发布

Web 和后端按[部署说明](DockerForDriftingLeaves/README.md)构建并上传。将 Maven 生成的 JAR 放入部署目录的 `backend/DriftingLeaves.jar`，四端的 `dist/` 分别放入 `html/Home/`、`html/Blog/`、`html/CV/` 和 `html/Admin/`。生产同源部署时，Home 和 Cv 的 `VITE_API_ORIGIN` 留空。

[Compose 配置](DockerForDriftingLeaves/docker-compose.yml)管理 Nginx 和后端容器。Nginx 对公网提供 HTTP 和 HTTPS，后端以非 root 用户运行 Java 21 JRE、加载 `prd` 配置，并将宿主机端口绑定到回环地址。MySQL 和 Redis 由部署环境提供，通过外部 Docker 网络连接。后端的上传目录和日志使用持久卷，Nginx 等后端健康检查通过后启动。镜像定义见 [DockerFile](DockerForDriftingLeaves/DockerFile)。

在部署机准备数据库，并按 [Compose 环境模板](DockerForDriftingLeaves/.env.example)和[生产 YAML 模板](DockerForDriftingLeaves/config/application-prd.yml.example)配置连接、各站地址、所需外部服务及可信代理。准备 TLS 文件后，用 `docker-compose config --quiet` 校验配置，再执行 `docker-compose up -d --build`。发布后检查 Nginx 配置、容器健康状态、各端页面与同源 API。变更接口时同步更新后端和相应客户端。仓库中的 Web 发布流程使用手动构建与 Compose，Android 使用本地脚本。

Android 正式包使用 [Build-ReleaseApk.ps1](App-Android/scripts/Build-ReleaseApk.ps1)生成并签名，产物默认在 `App-Android/build/`。覆盖升级沿用签名并递增 `VersionCode`，详见[正式发布包说明](App-Android/README.md#正式发布包与一致签名)。

## 文档与维护

- [接口索引](docs/API_INDEX.md)和[通用协议](docs/API.md)提供分端路由、鉴权、请求和响应说明，手机共享接口见 [Android 管理接口](docs/API_MOBILE_ADMIN.md#mobile-reuse)。
- [接口开发约定](docs/API_CONTRACT.md)和[后端编写与接口文档同步规范](docs/后端编写与接口文档同步规范.md)记录服务编写、并发控制、资源访问与接口变更的文档要求。
- [数据库说明](sql/README.md)和[演示数据](sql/README.md#演示数据)记录建库、初始化授权、迁移和隔离验证流程。
- [Android 界面与交互规范](docs/Android-UI.md)记录移动端页面及小组件验收要求。
- 修改接口时，同步检查调用方、对应端文档与索引。按改动运行 Maven 验证、对应前端构建或 Android 的 `pnpm.cmd run lint` 和 `pnpm.cmd exec tsc --noEmit`。数据库验证使用隔离环境。
- 版本库保留源码、锁文件、配置模板与迁移脚本。实际环境配置、凭据、证书、APK 签名材料和构建产物按 [Git 忽略规则](.gitignore)留在本地或部署环境。
