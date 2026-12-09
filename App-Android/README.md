# 漂流叶后台（Android）

独立的 Expo Android 管理端。接口字段和权限见[移动端接口文档](../docs/API_MOBILE_ADMIN.md)，页面及小组件的视觉验收见[Android UI 与交互规范](../docs/Android-UI.md)。

## 代码结构

| 目录 | 职责 |
| --- | --- |
| `src/app/` | Expo Router 入口、导航和深链，路径对应已有页面。 |
| `src/features/` | 按登录、工作台、账号、审核、文章分目录，存放页面及各功能独用的组件。 |
| `src/components/`、`src/hooks/`、`src/constants/` | 跨页面复用的 UI、主题与路由常量。 |
| `src/session/` | 登录状态、会话恢复、权限及账号切换时的清理。 |
| `src/api/`、`src/lib/api-client.ts` | 按业务整理接口和校验，统一解析原生模块的响应与错误。 |
| `modules/app-build-info/` | Android 平台能力。`MobileSessionModule.kt` 接收 JS 调用，`MobileHttp.kt` 发 HTTP 请求，`MobileCredentials.kt` 管理加密凭据。`MobileSummary.kt` 提供共享快照，桌面组件和提醒消费该快照。 |

界面控件沿用项目 Web 端黑白极简与苹果层级风格，主题色板与圆角阶梯定义在 `src/constants/theme.ts`，由 `src/app/_layout.tsx` 注入导航主题；通用按钮、弹性开关、不透明底部抽屉、状态标签、分段控件、骨架屏与浮动提示统一封装在 `src/components/` 中复用。

编辑文章从 `features/articles/article-editor-screen.tsx` 追到 `api/article.ts`。审核从 `features/review/` 追到 `api/review.ts`。查登录或换号问题时，先看 `session/session.tsx` 的恢复步骤，再看原生层如何在请求前后检查账号代次。

## Windows 开发环境

本地构建使用 Node.js 24、JDK 21 和 Android SDK。Expo SDK 58 生成的宿主使用 compile SDK 37、target SDK 36 和 NDK 27.1.12297006。

在仓库根目录的 PowerShell 7 中加载本机 SDK 配置，再安装并检查依赖。

```powershell
& .\App-Android\scripts\Set-AndroidSdk.ps1 -ConfigPath 'D:\CodeEnvironment\DriftingLeavesV2.Android.psd1'
Set-Location .\App-Android
npm.cmd ci
npx.cmd expo install --check
npm.cmd run lint
npx.cmd tsc --noEmit
npx.cmd expo config --type public
```

首次安装依赖与构建需要下载 npm、Gradle 和 Android 工具链组件。开发客户端在手机上加载 JS 时需要能访问开发机的 Metro。

`npm.cmd run lint` 检查 Android 项目源码、本地模块的 TypeScript 入口和应用配置。lint 和类型检查都略过 `*.web.ts` 和 `*.web.tsx`。

## 修改 TypeScript 或样式

已安装开发包时，在 `App-Android` 启动 Metro。更改 TS、TSX 或样式后保存，开发包通过 Fast Refresh 载入改动。需重新加载时，在 Expo 终端按 `r`。

```powershell
npx.cmd expo start --dev-client --localhost --port 8081
```

在另一个已加载 SDK 的终端用 `adb devices -l` 确认设备序列号，再建立转发。将示例设备序列号替换为实际设备。

```powershell
$device = '127.0.0.1:16832'
adb -s $device reverse tcp:8081 tcp:8081
adb -s $device shell am start -W -a android.intent.action.VIEW -d 'driftingleaves-admin-dev://expo-development-client/?url=http%3A%2F%2F127.0.0.1%3A8081' xyz.driftingleaves.admin.dev
```

并行验证两个源码目录时，为第二个 Metro 换用空闲端口，同时修改转发两端和启动链接里的端口。

## 修改 Kotlin 或原生配置

修改 `modules/app-build-info` 的 Kotlin、原生依赖、配置插件或 `app.json` 的 Android 配置后，重新生成宿主、编译 APK 并覆盖安装。首次构建时从干净目录执行以下命令。若开发目录已有生成的 `android/`，在 Prebuild 命令加 `--clean` 重新生成。

```powershell
npx.cmd expo prebuild --platform android --no-install
Push-Location android
.\gradlew.bat -I ../scripts/windows-cmake-paths.init.gradle :app:assembleDebug -PreactNativeArchitectures=x86_64 --console=plain
Pop-Location
$device = '127.0.0.1:16832'
adb -s $device install -r android/app/build/outputs/apk/debug/app-debug.apk
adb -s $device shell dumpsys package xyz.driftingleaves.admin.dev | Select-String 'versionName|versionCode'
```

命令以 MuMu 的 `x86_64` 为例。其他设备先用 `adb -s $device shell getprop ro.product.cpu.abi` 确认 ABI，再调整 Gradle 参数。Windows 下将源码放在短路径，Gradle 初始化脚本会缩短 CMake 生成路径，避免 Ninja 遇到路径长度限制。安装成功后，用上节命令连接 Metro，打开「我的」核对「版本与构建」和 Android 包管理器读数。

已缓存工具链与依赖时，可用 `$env:EXPO_OFFLINE = '1'` 离线运行 Expo，并在 Gradle 命令追加 `--offline`。宿主由 Prebuild 生成，原生模块由 Expo 自动链接。

## 开发包

- 显示名为「漂流叶后台（开发）」，Android applicationId 为 `xyz.driftingleaves.admin.dev`，链接 scheme 为 `driftingleaves-admin-dev`。
- 公开配置的 `extra.environment` 为 `development`。启动 Metro 前用 `EXPO_PUBLIC_API_BASE_URL` 设置站点源地址，例如 `https://api.example.test`。Android 原生层按受控业务入口分别请求 `/api/v1/admin`（共享业务接口）与 `/api/v1/mobile-admin`（保留的 6 条手机专用接口），开发包还允许通过 adb reverse 连接 `http://127.0.0.1:<端口>`。工作台和我的在会话恢复后显示，审核和文章依据本站授权显示。审核从[待审列表](../docs/API_MOBILE_ADMIN.md#mobile-review)进入完整对话，获准账号可审核节点或回复已通过的留言。开发包需要连接支持[共享与手机接口](../docs/API_MOBILE_ADMIN.md#mobile-reuse)的后端。
- Android 使用 Keystore 加密本机凭据。本人、能力和菜单在每次启动时向服务器校验，短时断网可重试。验证码答案、账号密码及手机令牌不写入 JS 持久状态。
- Android 宿主由 Expo Prebuild 生成。本地模块的 Manifest、布局和资源在 Gradle 构建时合并到宿主。正式包名、签名和发布环境的 HTTPS 检查随分发任务确认。

「文章」支持状态筛选、搜索、草稿、插图、封面和发布。保存草稿后可用 Android 系统文件选择器选图，正文或封面的文件引用随文章保存。发布失败时可在同一草稿重试，编辑冲突时可核对服务器最新内容后确认合并。开发包需要连接支持[手机文章接口](../docs/API_MOBILE_ADMIN.md#mobile-articles)的后端。

正文工具作用于当前选区，列表、标题和引用作用于整行。撤销与重做用于本轮工具操作，继续键入后开始新的一轮。切换到预览会渲染当前输入，返回编辑保留光标和滚动位置。文章详情的只读预览也使用同一套渲染，展示已保存的完整正文。预览排版保存在设备上。

Gradle 从 `preview/` 和 `package-lock.json` 生成 APK 内的预览 HTML、CSS 和 JS。修改这些资源或 Android 预览视图后应重建 APK。Markdown、代码高亮和目录可离线使用。未保存的本机插图从选择器读取，已保存的图片由原生层按当前文章和账号读取，单张失败可重试。可用 `node --test preview/article-writing.test.mjs` 检查选区工具。

「工作台」的系统组按当前授权提供用户和手机会话、角色的 ALL/SELF 与完整授权、权限字典、分层菜单及操作日志。「我的」进入账号设置，可修改本人资料、换绑邮箱、设置或清除密码以及查询或解绑第三方账号。密码或解绑成功后需要重新登录。[手机系统接口](../docs/API_MOBILE_ADMIN.md#mobile-system)

## 登录与第三方账号绑定

登录页支持「账号密码」和「邮箱验证码」。邮箱登录先用图形验证码发送邮件，再填写邮件中的六位验证码和新图形验证码。账号须启用并具备后台访问权限。[手机邮箱登录接口](../docs/API_MOBILE_ADMIN.md#mobile-email-login)

账号设置支持查看和解除已有第三方绑定；新增绑定请在网页管理端的账号设置中完成。

## 正式发布包与一致签名

正式包名为 `xyz.driftingleaves.admin`（应用名「漂流叶后台」，scheme 为 `driftingleaves-admin`），默认读取 `App-Android/.env` 中的 `EXPO_PUBLIC_API_BASE_URL`（示例见 `.env.example`），强制使用 HTTPS。

签名密钥库与口令保存在仓库之外的 `D:\CodeEnvironment\DriftingLeavesV2-Android-Signing\`（`release.jks` 与 `signing.psd1`），**请妥善备份，切勿提交到 Git**。后续每次发版使用同一脚本打包即可保持签名指纹完全一致；覆盖升级时只需递增 `-VersionCode`：

```powershell
# 首次打包（arm64-v8a，适配绝大多数真机）
& .\App-Android\scripts\Build-ReleaseApk.ps1 -Variant release -VersionCode 1

# 后续更新包（递增 VersionCode，与旧包同包名同签名，可直接覆盖安装）
& .\App-Android\scripts\Build-ReleaseApk.ps1 -Variant release -VersionCode 2
```

构建产物默认输出在 `App-Android/build/`（已加入 `.gitignore`），脚本会自动完成 `expo prebuild --clean`、Gradle `:app:assembleRelease`、`zipalign` 对齐、`apksigner sign` 签名与 `apksigner verify` 证书验签，并校验本地原生模块已打入 APK。

默认只打包 `arm64-v8a`，供 ARM64 真机安装。MuMu 等 `x86_64` 模拟器使用单独的兼容包，避免给真机包加入额外架构而增大体积；两个包使用相同包名、版本号和签名：

```powershell
# VersionCode 替换为大于已发布版本的整数；两个架构包使用同一个版本号。
& .\App-Android\scripts\Build-ReleaseApk.ps1 -Variant release -VersionCode 9 -Architectures arm64-v8a
& .\App-Android\scripts\Build-ReleaseApk.ps1 -Variant release -VersionCode 9 -Architectures 'arm64-v8a,x86_64' -OutputDir .\App-Android\build\universal
```

## 内部签名包

在独立构建目录设置 `DL_ANDROID_VARIANT=internal` 和 `EXPO_PUBLIC_API_BASE_URL`，再生成宿主和编译 release APK。内部包 `xyz.driftingleaves.admin.internal` 可与开发包同时安装，内置 JS bundle，站点必须使用 HTTPS。对 `127.0.0.1` 隔离站点，可用 `DL_ANDROID_FIXTURE_CERT` 指定该站点的本地证书。连接物理手机可访问的隔离 HTTPS 站点时，使用 Android 信任的证书链。

1. 在独立构建目录运行 `npm.cmd ci` 与 `npx.cmd expo prebuild --platform android --no-install`。用上文相同 ABI 参数和 Gradle 初始化脚本，将 `:app:assembleDebug` 换成 `:app:assembleRelease`。
2. 用 Android SDK Build Tools 的 `apksigner sign` 给 release APK 签名，再执行 `apksigner verify --verbose --print-certs`。覆盖安装沿用原应用 ID 和签名，并递增 `versionCode`。签名材料保存在版本库之外。

## 桌面小组件

在「我的 → 桌面小组件」点「添加桌面小组件」，在系统弹窗确认。返回应用时会重新读取桌面实例数，取消后可以再次发出请求。当前桌面不支持从应用添加时，长按桌面空白处，打开小组件列表并拖入「漂流叶待办」。紧凑版可横向拉宽。

登录后，工作台和桌面共用原生摘要。组件可刷新、打开工作台，或点击有权限的待审磁贴打开对应队列。「我的」可关闭桌面数字。摘要只在设备本机保留站点、账号代次、统计日期、服务端生成时间、最近成功时间、授权计数和刷新结果。

## 后台待办提醒

在「我的 → 提醒与后台检查」分别开启待审评论或待审留言提醒。首次成功检查记录现有待办，从后续检查发现新增待办时才发送本地通知。通知显示站点、事项和当前数量，点击打开对应队列。「立即检查」使用与工作台和桌面相同的原生摘要。

有桌面组件或开启任一提醒时，WorkManager 保留一份需要联网的 30 分钟周期工作，实际运行时间由 Android 调度。关闭最后一种提醒并移除所有组件后取消这份工作。
