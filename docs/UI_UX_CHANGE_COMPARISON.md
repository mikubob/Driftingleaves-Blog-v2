# DriftingLeavesV2 全端 UI/UX 改造前后对比报告

> **关联审查基线**：[UI_UX_AUDIT_AND_IMPROVEMENT.md](./UI_UX_AUDIT_AND_IMPROVEMENT.md)
>
> **覆盖范围**：安卓管理端（`App-Android`，已在 MuMu `#14` `DriftingLeaves Android QA` Android 15 模拟器实机安装构建号 `10` 验证）、网页管理端（`Front-Admin`）、博客前台（`Front-Blog`）、个人主页（`Front-Home`）、在线简历（`Front-Cv`）。
>
> **线上部署状态**：Web 四端构建产物已同步更新至服务器 Docker Nginx 服务并通过 `nginx -t` 与平滑重载验收，全部容器保持 `healthy`。

---

## 一、全局统一性改造总览

| 维度 | 改造前（Before） | 改造后（After） |
| --- | --- | --- |
| **品牌徽标** | Android 与 Admin 登录页为 `D↗`，Admin 侧栏为 iconfont，Home/Blog/Cv 缺失品牌微标 | **五端统一使用官网 `favicon.svg` 落叶品牌徽标**（圆角墨黑底 + 白色线条落叶，深色模式自动反转） |
| **主操作与次按钮** | Web 为纯黑 `#000000`，Android 误用亮蓝 `#2455d6` 主按钮 + 淡蓝长条次按钮 | **五端主操作统一为墨黑 `#18181b`（深色反转 `#f4f4f5`）**，次按钮统一为中性灰描边，收敛唯一功能强调蓝 `#2563eb` / `#6ea3f8` |
| **深浅色主题与色板** | Admin 无暗色模式；Home/Android 仅跟系统无手动开关；Blog 靠 173 处 `!important` 暴力覆盖；五端灰阶各异 | **五端全面支持“跟随系统 + 手动切换”**；浅色统一 Zinc 灰阶 `#f5f7fa / #ffffff / #18181b`，深色统一冷炭黑 `#111318 / #191d24 / #e4e7ee`；Blog `!important` 已清零 |
| **间距与排版秩序** | Admin/Android 存在大量非 4px/4dp 魔法数字；Admin 表格全局居中难以扫读 | 统一 `4 / 8 / 12 / 16 / 24 / 32` 刻度；数字/日期全面启用 `tabular-nums`；后台表格按“文本左对齐、数值右对齐、状态居中”重构 |

---

## 二、安卓管理端（`App-Android` — MuMu `#14` 实机对比）

### 2.1 工作台（浅色对比 & 新增应用内暗色模式）

**核心改进**：
- 主按钮由亮蓝改为全宽墨黑，与 Web 端统一视觉基因；
- 补齐**今日访客（UV）**双卡与**近 7 日 PV/UV 双折线趋势图**，还原 `docs/Android-UI.md` 工作台高频看数定位；
- 下方“全部管理”去除四色高饱和图标与十几行超长列表，收敛为 **2 列中性灰阶快捷管理卡片 + 可展开「更多管理」**；
- 底部四页签新增**激活态圆角胶囊底托**，大幅提升 Android 端当前页签辨识度；
- 新增应用内持久化**外观主题（跟随系统 / 浅色 / 深色）**。

| 修改前（构建号 9 · 浅色） | 修改后（构建号 10 · 浅色） | 修改后（构建号 10 · 深色） |
| :---: | :---: | :---: |
| ![Android工作台-修改前](./assets/ui-ux-compare/before-android-dashboard.png) | ![Android工作台-修改后浅色](./assets/ui-ux-compare/after-android-dashboard.png) | ![Android工作台-修改后深色](./assets/ui-ux-compare/after-android-dashboard-dark.png) |

### 2.2 「我的」页与审核页

**核心改进**：
- 「我的」页将顶部个人卡片改为整卡可点击（右侧加 `>`）直达账号设置，移除下方孤立突兀的淡蓝长条“账号设置”按钮；
- 「应用与原生信息」组新增可交互的**外观主题**（弹出 100% 不透明苹果风底部抽屉切换跟随系统 / 浅色 / 深色，采用 `translateY` 纯合成层动画）；
- 审核页顶部/底部导航与高级筛选（折叠纯数字 ID 输入）同步收口，详情顶栏统一为不透明表面。

| 「我的」修改前 | 「我的」修改后 | 「审核」修改后 |
| :---: | :---: | :---: |
| ![Android我的-修改前](./assets/ui-ux-compare/before-android-me.png) | ![Android我的-修改后](./assets/ui-ux-compare/after-android-me.png) | ![Android审核-修改后](./assets/ui-ux-compare/after-android-review.png) |

---

## 三、网页管理端（`Front-Admin` — 线上实拍对比）

### 3.1 仪表盘（严格对齐 `Front/AGENTS.md` 第 14 条）

**核心改进**：
- 从“9 张等权指标卡 + 5 色图标 + 2×2 等宽图表 + 冗余‘站点数据概览’文案”重构为：**4 张核心指标卡（PV / UV 附新访客 / 待审事项直达入口 / 公开文章附汇总）+ 2/3 双系列主趋势图（浏览量蓝线 + 新访客灰线）+ 1/3 访问来源占比堆叠条卡片**；
- 日期筛选条新增**「近 7 天」「近 30 天」**快捷切换按钮；
- 侧边栏顶部统一使用**官方落叶品牌徽标**；顶栏右侧新增**跟随系统 / 浅色 / 深色三态主题切换**，全站及 ECharts 图表完整支持暗色模式。

| 修改前（仅浅色 · 9卡2×2） | 修改后（浅色 · 4卡 + 2/3趋势 + 1/3构成） |
| :---: | :---: |
| ![Admin仪表盘-修改前](./assets/ui-ux-compare/before-admin-dashboard.png) | ![Admin仪表盘-修改后浅色](./assets/ui-ux-compare/after-admin-dashboard.png) |

| 修改后（新增暗色模式 · 仪表盘） | 修改后（新增暗色模式 · 表格左对齐与语义状态标签） |
| :---: | :---: |
| ![Admin仪表盘-修改后深色](./assets/ui-ux-compare/after-admin-dashboard-dark.png) | ![Admin表格-修改后深色](./assets/ui-ux-compare/after-admin-table-dark.png) |

### 3.2 管理端登录页

**核心改进**：品牌徽标替换为官方落叶图标；邮箱登录模式下“发送邮箱验证码”降级为次级描边按钮，仅保留“登录”为唯一主操作。

| 登录页修改前 | 登录页修改后 |
| :---: | :---: |
| ![Admin登录-修改前](./assets/ui-ux-compare/before-admin-login.png) | ![Admin登录-修改后](./assets/ui-ux-compare/after-admin-login.png) |

---

## 四、博客前台（`Front-Blog` — 线上实拍对比）

**核心改进**：
- 顶栏站点名前加入**官方落叶品牌徽标**，迷你音乐播放器收敛为紧凑音符图标按钮（点击展开歌单与歌词），释放导航栏横向空间；
- Hero 横幅高度大幅瘦身，移除硬编码 slogan，仅展示后端配置的站点简介；
- 移除宽屏左侧 1090 行的时钟/农历/黄历挂件栏，回归 **1120px 居中二栏主次阅读布局**，首屏直接展示两篇以上完整文章卡片；
- 精简文章卡片元信息（置顶改为同行微标、日期简化为 `YYYY-MM-DD`、数字启用 `tabular-nums`）；清除 `main.scss` 全部 **173 处 `!important`** 并对齐全站深浅色 Token 与语义标签色；文章详情正文列宽控制在 `720px` 内并新增图片灯箱放大预览。

| 博客首页修改前（三栏挤压 + 40vh 大图 + Slogan） | 博客首页修改后（二栏宽幅阅读 + 落叶徽标 + 紧凑顶栏） |
| :---: | :---: |
| ![Blog首页-修改前](./assets/ui-ux-compare/before-blog.png) | ![Blog首页-修改后](./assets/ui-ux-compare/after-blog.png) |

---

## 五、个人主页（`Front-Home`）与在线简历（`Front-Cv`）线上实拍对比

### 5.1 个人主页（`Front-Home`）

**核心改进**：
- 单卡宽度由 `1200px` 收紧至 `760px`，消除宽屏空旷感；
- 右上角新增**手动深浅色主题切换按钮**（支持跟随系统与持久化）；
- 建立主次入口层级：将「博客」「简历」「个人网站」突出为墨黑主行动按钮（外链图标自动反白清晰可见），其余社交链接归入次级规整网格；
- 页脚融入**官方落叶品牌徽标**。

| 个人主页修改前 | 个人主页修改后 |
| :---: | :---: |
| ![Home-修改前](./assets/ui-ux-compare/before-home.png) | ![Home-修改后](./assets/ui-ux-compare/after-home.png) |

### 5.2 在线简历（`Front-Cv`）

**核心改进**：
- 移除装饰性 `CURRICULUM VITAE` eyebrow；
- 将原本分两排且存在 `GitHub` / `Github` 重复的联系与社交胶囊去重合并为紧凑信息条，桌面 `1440×900` 首屏更快露出完整教育经历与「实习 & 工作经历」标题；
- 对齐全站深浅色灰阶 Token，时间列启用 `tabular-nums`，加固打印样式（浅底深字、隐藏工具栏、条目防跨页拆断），页脚统一使用官方落叶品牌徽标。

| 在线简历修改前 | 在线简历修改后 |
| :---: | :---: |
| ![Cv-修改前](./assets/ui-ux-compare/before-cv.png) | ![Cv-修改后](./assets/ui-ux-compare/after-cv.png) |

---

## 六、构建、测试与部署验收记录

| 端 | 执行的校验 | 结果 |
| --- | --- | --- |
| `App-Android` | `npx tsc --noEmit`、`npm run lint`、`node --test preview/*.test.mjs`（21 项）、`Build-ReleaseApk.ps1` 正式签名 `x86_64` 包（vc10）并在 MuMu `#14` 实机覆盖安装与浅/深色交互验收 | **全部通过** |
| `Front-Admin` | `pnpm build`、`node --test tests/*.test.mjs`（5 项）、线上仪表盘浅/深色与表格实拍 | **全部通过** |
| `Front-Blog` | `pnpm build`、`main.scss` `!important` 清零核验、线上首页实拍 | **全部通过** |
| `Front-Home` | `pnpm build`、线上首页与主按钮图标反白实拍 | **全部通过** |
| `Front-Cv` | `pnpm build`、`pnpm test`（10 项全过）、线上实拍 | **全部通过** |
| 服务器 Docker | 上传四端 `dist/` 至 `/home/ubuntu/DockerForDriftingLeaves/html/{Home,Blog,Admin,CV}/dist`，执行 `nginx -t` + `nginx -s reload`，核对 `driftingleaves-nginx` 与 `driftingleaves-backend` 状态 | **全部 `healthy`** |


---

## 八、黑白单色化与体验回调优化（二期微调）

根据实机与线上走查反馈，对五端进一步完成以下收敛与回调，并已同步重新部署服务器 Docker Nginx 与 MuMu `#14`（VersionCode 11）：

1. **五端彻底去蓝、回归纯黑白灰主色体系**：
   - 将 Web 四端（`Front-Home`、`Front-Cv`、`Front-Blog`、`Front-Admin`）的强调色 `--*-accent` 与安卓端 `Colors.{light,dark}.info` 统一由蓝色调整为**墨黑 `#18181b`（浅色）/ 素白 `#f4f4f5`（深色）** 及中性浅灰底色；移除 `Front-Admin/src/views/Logs.vue` 中硬编码的 `#409eff`。
   - 趋势图主/次系列改用黑/白实线 + 中灰虚线（Web Admin）与纯黑/素白 + 半透灰线（Android），既保持清晰区分又不引入蓝色。
2. **后台表格低对比度优化（`Front-Admin`）**：
   - 在 `Front-Admin/src/style.css` 与 `element-ui.css` 新增 `--admin-table-stripe`（浅色 `#fafafa` / 深色 `rgba(255,255,255,0.02)`）与 `--admin-table-hover`，替代过深的 `--admin-hover` 作为 `--el-fill-color-lighter`，消除斑马纹每行反差过强的问题。
3. **博客前台恢复左侧时钟等小组件（`Front-Blog`）**：
   - 在 `Front-Blog/src/view/Home/index.vue` 恢复左侧 `HomeTimeWidgets`（实时时钟、时间进度、黄历、今日倒计时）与宽屏三栏布局，同时保持深浅色语义变量统一。
4. **个人主页恢复大气尺寸与统一卡片（`Front-Home`）**：
   - 主卡 `.card` 恢复 `max-width: 1200px` 与更舒展的内边距/圆角，移除对「博客 / 简历 / 个人网站」三项的黑底重点特化，全部入口回归统一黑白描边卡片风格。
5. **安卓端舒展留白（`App-Android`）**：
   - 放大工作台待办卡、今日 PV/UV 指标卡、近 7 日趋势折线区与快捷管理入口的内边距、高度和数字字号，保持大气舒展的黑白灰单色质感。
