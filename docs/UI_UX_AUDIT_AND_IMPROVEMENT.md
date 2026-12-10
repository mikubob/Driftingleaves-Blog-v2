# DriftingLeavesV2 全端 UI/UX 审查报告与改造方案

> **审查范围**：安卓管理端（`App-Android`）、网页管理端（`Front/Front-Admin`）、博客前台（`Front/Front-Blog`）、个人主页（`Front/Front-Home`）、在线简历（`Front/Front-Cv`）。
>
> **审查依据**：项目前端规范 [Front/AGENTS.md](../Front/AGENTS.md)、移动端视觉与交互规范 [docs/Android-UI.md](./Android-UI.md)，以及对业界成熟/优秀标杆项目（Linear、Vercel Geist、Ghost Admin/Source、Notion、Apple HIG/Notes、Material Design 3、WordPress Jetpack Mobile、shadcn/ui、Stripe Dashboard、Fuwari、AstroPaper、Shiro、Rauno Freiberg、Paco Coursey、Lee Robinson 等）的横向对标。
>
> **当前约束**：本文档仅输出问题诊断与可执行修改方案，**暂不直接修改业务源码**；后续实施时需遵守“Web 四端相互独立维护，不建立跨端共享源码目录”的架构约定。

---

## 一、总体诊断与核心结论

DriftingLeavesV2 目前在基础工程质量、无障碍语义（如 `skip-link`、`:focus-visible`、`aria-*`）、按压微动效、连续曲率圆角（`corner-shape: squircle`）渐进增强以及移动端并发冲突/权限收缩等细节上已有扎实基础。

但站在**真实用户体验（UX）**、**跨五端品牌统一性**以及**对标成熟产品质感**的角度审查，当前存在五个最突出的系统性问题：

1. **五端视觉系统各自为政，缺乏统一的家族基因**：主强调色（纯黑 `#000000` vs 亮蓝 `#2455d6`）、浅色灰阶（Element 灰 vs Zinc 灰 vs 纯灰）、暗色基底（冷蓝灰 `#111318` vs 炭黑 `#181818` vs `#1a1a1a`）以及暗色模式支持度（Admin 缺失、Home/Android 仅跟系统、Blog 靠 173 处 `!important` 暴力覆盖）均未对齐。
2. **后台与移动工作台的信息架构偏离既有规范，主次失焦**：Web Admin 仪表盘平铺 9 张同权指标卡 + 5 色图标 + 2×2 等宽图表，违背 `Front/AGENTS.md` 第 14 条的“4 指标卡 + 2/3 主趋势 + 1/3 构成”规范；Android 工作台缺失 `docs/Android-UI.md` 要求的今日 UV、7 日趋势图与热门排行，反而平铺十几行四色“全部管理”列表。
3. **博客前台视觉噪音偏重、首屏内容下沉**：`40vh` 固定大图 + 硬编码 slogan + 宽屏左侧 1090 行的时钟/农历/黄历挂件挤压文章阅读主列；文章卡片单卡塞入 11+ 个元信息元素，同时状态标签被过度抹灰失去语义。
4. **移动端导航辨识度与手势/顶栏交互细节不足**：Android 底部四页签激活态图标未区分填充/描边且无胶囊指示器；一级页滚动后的毛玻璃悬浮顶栏 `pointerEvents="none"` 且丢失右侧操作入口；`BottomSheet` 依赖 `height` 布局动画且仅顶部把手可拖。
5. **展示前台（Home / Cv）与全站衔接偏弱**：Home 大屏单卡过宽（`1200px`）且入口权重平均、无手动主题切换；Cv 整体质感最佳，但头部两排胶囊 + 装饰性 `eyebrow` 推低了首屏核心经历露出。

---

## 二、五端现状横向对比矩阵

| 维度 | App-Android | Front-Admin | Front-Blog | Front-Home | Front-Cv | 目标统一标准 |
| --- | --- | --- | --- | --- | --- | --- |
| **主操作色** | 亮蓝 `#2455d6` / `#3b6de0` | 纯黑 `#000000` | 纯黑 `#000000` | 无主按钮（描边灰） | 无主按钮（描边灰） | 墨黑 `#18181b`（深色反转 `#f4f4f5`）为主操作，单一功能蓝 `#2563eb` 用于选中/聚焦/趋势主线 |
| **浅色画布 / 卡片** | `#f5f7fa` / `#ffffff` | `#f5f7fa` / `#ffffff` | `#f5f7fa` / `#ffffff` | `#fafafa` / `#ffffff` | 未显式统一 / `#ffffff` | 画布 `#f5f7fa`，主卡 `#ffffff` |
| **浅色文字灰阶** | `#18181b` / `#52525b` / `#858892` | `#303133` / `#606266` / `#6b6e74` | `#303133` / `#606266` / `#6b6e74` | `#121212` / `#666666` | 默认黑 / `#666666` | 统一 Zinc 灰阶：`#18181b` / `#52525b` / `#71717a`（确保 WCAG AA ≥ 4.5:1） |
| **暗色模式能力** | 仅跟系统，无手动切换 | **缺失**（仅阅读 CSS 残留 1 处） | 手动切换（`html.dark`） | 仅跟系统，无手动切换 | 手动切换 + 跟系统（`data-theme`） | **五端全部支持**“跟随系统 + 手动切换” |
| **暗色基底 / 卡片** | `#111318` / `#191d24`（冷蓝灰） | 无 | `#181818` / `#232323`（中性灰，173 处 `!important`） | `#1a1a1a` / `#242424` | `#1a1a1a` / `#222222` | 统一冷炭黑：`#111318`（画布）/ `#191d24`（卡片）/ `#2b313e`（边框），零 `!important` |
| **品牌标志 `D↗`** | 登录页、小组件 | 仅登录页（侧栏换成了 iconfont） | 未统一体现 | 未体现 | 未体现 | 轻量统一作为家族品牌徽标 |
| **4px 间距刻度** | 部分偏离（10/14/18dp） | 多处偏离（7/15/17/22/25/33/37/45px） | 局部偏离（10/14px） | 基本对齐 | 基本对齐 | 严格使用 `4 / 8 / 12 / 16 / 24 / 32 / 48` |
| **Squircle 连续圆角** | 原生饱满圆角阶梯 | 已接入（10 处） | 已接入（22 处） | 已接入（3 处） | 已接入（4 处） | 保留并统一 4 档圆角阶梯 + 嵌套公式 |

---

## 三、跨端统一设计系统改造方案（P0 优先基座）

> 说明：遵循 `Front/AGENTS.md` 第 3 条，Home、Blog、Cv、Admin 与 Android 各自在本地样式/主题文件中声明 Token，**不建立跨端共享源码目录**，但五端数值严格按同一张设计规范表对齐。

### 3.1 统一色彩与对比度 Token（对标 Vercel Geist / Linear）

| 语义角色 | 浅色模式 | 深色模式 | 使用说明 |
| --- | --- | --- | --- |
| 页面画布 (`bg-canvas`) | `#f5f7fa` | `#111318` | 页面底色、分组列表底托 |
| 主表面 (`bg-surface`) | `#ffffff` | `#191d24` | 卡片、弹窗、表格容器、输入框 |
| 次级底托 (`bg-subtle`) | `#eff1f5` | `#222732` | 分段槽、标签浅底、悬停态、图标灰底 |
| 边框 (`border`) | `#e4e7ed` | `#2b313e` | 卡片/输入框边框、次按钮描边 |
| 细分割线 (`hairline`) | `rgba(24,24,27,0.08)` | `rgba(226,232,240,0.09)` | 列表行分割线、顶底栏边线 |
| 主文字 (`text-primary`) | `#18181b` | `#e4e7ee` | 标题、正文、核心数值、激活导航 |
| 次文字 (`text-secondary`) | `#52525b` | `#9aa2b1` | 摘要、次级标签、表头、筛选文案 |
| 弱文字 (`text-muted`) | `#71717a` | `#8b93a3` | 时间戳、slug、占位符（较原 `#858892`/`#6d7584` 提升对比度，满足 AA 标准） |
| **主操作 (`primary-action`)** | `#18181b`（字 `#ffffff`） | `#f4f4f5`（字 `#111318`） | 唯一主按钮（登录、发布、写文章、保存） |
| **唯一功能强调色 (`accent`)** | `#2563eb` / 浅底 `#edf3ff` | `#6ea3f8` / 浅底 `rgba(59,109,224,0.16)` | 焦点环、激活选中指示、链接、主趋势折线 |
| 成功 (`success`) | `#247e4e` / `#eaf7f0` | `#4cc38a` / `rgba(76,195,138,0.14)` | 已发布、已通过、正常同步点、开关开启态 |
| 提醒/待审 (`warning`) | `#b45309` / `#fff3e6` | `#e5ae4d` / `rgba(229,174,77,0.14)` | 待审计数、草稿、版本冲突提醒 |
| 危险/驳回 (`danger`) | `#c2413b` / `#fff0f0` | `#e87373` / `rgba(232,115,115,0.14)` | 删除、驳回、报错、退出登录 |
| 私密 (`private`) | `#7c3aed` / `#f3e8ff` | `#b794f4` / `rgba(183,148,244,0.14)` | 仅限私密文章与私密留言锁条 |

### 3.2 统一间距刻度、圆角阶梯与排版分工

- **间距刻度**：全端统一 `4 / 8 / 12 / 16 / 24 / 32 / 48`（Web 用 `px`，Android 用 `dp`），清理一切 `7 / 10 / 14 / 15 / 17 / 18 / 22 / 25 / 33 / 37 / 45` 等零散魔法数字（1px 边框与光学微调除外）。
- **圆角阶梯**：
  - 小标签 / 微徽标：`8px`（`8dp`）
  - 按钮 / 输入框 / 分段控件：`12px`（`12dp`）
  - 卡片 / 弹窗 / 容器：`16px`（Web）或 `18–20dp`（Android）
  - 底部抽屉 / 桌面小组件：`24–26dp`
  - 嵌套圆角严格套用 `内圆角 = max(0, 外圆角 - 内距)`。
- **字体与数字分工**：UI 文案统一无衬线；Blog 标题与阅读正文可保留衬线特色但需控制字重与行高；所有统计指标、待审数、表格数字、时间戳与简历日期统一启用 `font-variant-numeric: tabular-nums`（Android `fontVariant: ['tabular-nums']`），表格数值列右对齐。

---

## 四、安卓端（`App-Android`）详细问题与修改方案

### 1. [P0] 工作台偏离 `docs/Android-UI.md` 规范，沦为“全量菜单列表”
- **问题定位**：[dashboard-screen.tsx](../App-Android/src/features/dashboard/dashboard-screen.tsx#L71-L76)、[dashboard-screen.tsx](../App-Android/src/features/dashboard/dashboard-screen.tsx#L203-L306)
- **现状问题**：
  1. `docs/Android-UI.md` 第 5 节明确要求工作台展示“今日 PV/UV 双卡、七日双折线图、近七日热门文章横向进度条排行”，但实际仅展示一张孤立的“今日浏览”单卡，未承载高频看数需求。
  2. 下方平铺了包含十余个入口的“全部管理”分组列表，且 4 个分组图标芯片分别使用蓝/青/橙/紫 4 种高饱和底色，违反“灰阶为主，一色强调”的视觉纪律。
- **修改方案**：
  1. 顶部保留问候语、同步状态胶囊、2 列待审卡片（待审评论 / 待审留言）与全宽墨黑“写文章”按钮。
  2. “今日访问”区改为 **今日 PV / 今日 UV 并排双卡**，下方嵌入紧凑的 **7 日双折线趋势预览卡**（点击跳转 `/statistics` 查看完整报表与热门排行），把真正高频的数据概览还给工作台。
  3. “全部管理”降噪收敛：去除蓝/青/橙/紫四色图标底色，改为统一中性灰底（`backgroundElement`）+ 墨灰图标；仅在工作台展示 4～6 个高频管理快捷宫格（2 列紧凑卡片），并在底部提供“查看全部管理模块”入口跳转独立管理页，避免工作台过长失焦。

### 2. [P0] 主按钮/次按钮配色与规范冲突，蓝色泛滥
- **问题定位**：[theme.ts](../App-Android/src/constants/theme.ts#L10-L13)、[pressable-scale.tsx](../App-Android/src/components/pressable-scale.tsx#L109-L116)
- **现状问题**：`docs/Android-UI.md` 规定“墨黑主调、全宽墨黑主按钮”，但代码里 `ActionButton` 的 `primary` 用了 `#2455d6`（亮蓝），`secondary` 用了 `#edf3ff` 淡蓝底 + `#2563eb` 蓝字，导致“写文章”“登录”“账号设置”“取消/次操作”满屏都是高饱和蓝与淡蓝，且 `#2455d6` 与 `info` 的 `#2563eb` 两套蓝细微不一。
- **修改方案**：
  1. `ActionButton` 的 `primary` 改为墨黑底白字（浅色 `#18181b` / `#ffffff`，深色 `#f4f4f5` / `#111318`），与 Web Admin/Blog 保持绝对一致。
  2. `secondary` 改为中性浅灰表面 + 细边框 + 主文色（浅色 `#ffffff` 底 + `#e4e7ed` 边框 + `#18181b` 字；深色 `#222732` 底 + `#2b313e` 边框 + `#e4e7ee` 字），彻底告别淡蓝长条次按钮。
  3. 将 `colors.action` 与 `colors.info` 合并收敛为唯一功能强调色（浅色 `#2563eb`，深色 `#6ea3f8`），仅用于选中框、筛选激活、折线主线和链接。

### 3. [P0] 底部四页签栏在 Android 上激活态辨识度弱 + 红点角标易挤出
- **问题定位**：[_layout.tsx](../App-Android/src/app/(tabs)/_layout.tsx#L22-L51)、[_layout.tsx](../App-Android/src/app/(tabs)/_layout.tsx#L159-L228)
- **现状问题**：
  1. `android` 平台图标的 `icon` 与 `activeIcon` 全部完全相同（`home`/`check_circle`/`article`/`person`），仅靠文字颜色从 `#858892` 变为 `#18181b` 区分，选中感知偏弱。
  2. 待审红点角标写死 `right: -12`，遇到 `99+` 或 Android 14 系统 200% 大字体时容易贴边或压到相邻页签。
- **修改方案**：
  1. 为激活页签的图标外层增加 Material 3 / Apple 现代风格的**圆角胶囊激活指示底托**（宽 `52dp`、高 `30dp`、`borderRadius: 999`，背景 `primarySoft`），图标与文字切换为高对比主色（或统一使用实心/描边区分图标）。
  2. 角标改用相对于 `iconWrap` 右上角的弹性定位（`left: '58%'` + `maxWidth` 保护），并验证 360dp + 200% 字号下不裁切、不重叠。

### 4. [P1] 一级页悬浮毛玻璃顶栏丢失操作按钮，滚动后交互断层
- **问题定位**：[admin-screen.tsx](../App-Android/src/components/admin-screen.tsx#L104-L126)
- **现状问题**：`floatingBar` 设有 `pointerEvents="none"` 且仅渲染居中标题，滚动超过 `42dp` 后，顶部的 `accessory`（刷新、筛选、多选、写文章）完全消失，用户必须滚回顶部才能操作；且无法点击顶栏回顶。
- **修改方案**：
  1. 移除 `floatingBar` 的 `pointerEvents="none"`（在 `opacity === 0` 时通过 `pointerEvents` 状态动态禁用），并在右侧同步渲染 `accessory`（或精简版图标操作），保证长列表滚动中途随时可触发筛选/写文章/刷新。
  2. 支持点击悬浮顶栏标题区平滑滚动回顶部。

### 5. [P1] `BottomSheet` 动画性能、手势连续性与键盘避让风险
- **问题定位**：[bottom-sheet.tsx](../App-Android/src/components/bottom-sheet.tsx#L52-L87)、[bottom-sheet.tsx](../App-Android/src/components/bottom-sheet.tsx#L144-L163)
- **现状问题**：
  1. 半屏/全屏切换直接动画化 `height` 布局属性，Android 低中端机易触发布局抖动；
  2. `PanResponder` 仅绑定在顶部 `dragRegion`，内容区滚到顶部后无法继续顺滑下拉关闭；
  3. 内部间距用了 `paddingHorizontal: 18`、`gap: 14`、`paddingTop: 10`，偏离 4dp 刻度；
  4. `Modal statusBarTranslucent` 嵌套 `KeyboardAvoidingView behavior="padding"` 在部分 Android ROM 上易出现键盘收起后底部留白残留。
- **修改方案**：
  1. 改为固定最大高度容器 + 纯 `translateY` 位移驱动半屏/全屏停靠点，全部动画跑在 UI 线程合成层。
  2. 统一内部间距为 `paddingHorizontal: 16`、`gap: 12`、`paddingTop: 12`。
  3. 对带输入框的复杂长表单（如文章设置或筛选）评估改用独立二级页或使用 `react-native-keyboard-controller` 处理平滑键盘避让。

### 6. [P1] 缺少应用内手动深浅色切换；二级页顶栏与「我的」页局部割裂
- **问题定位**：[use-theme.ts](../App-Android/src/hooks/use-theme.ts#L1-L9)、[me-screen.tsx](../App-Android/src/features/account/me-screen.tsx#L152-L186)、[review-detail-screen.tsx](../App-Android/src/features/review/review-detail-screen.tsx#L240-L254)
- **现状问题**：
  1. `useTheme()` 硬绑定 `useColorScheme()`，无法像 Web Blog/Cv 一样手动切换浅色/深色。
  2. `me-screen.tsx` 在顶部个人卡片下方放了一个孤立的全宽淡蓝按钮“账号设置”，割裂了 Apple Inset Grouped 分组列表的秩序。
  3. `review-detail-screen.tsx` 顶栏背景用了半透明 `colors.glass` 却没有配合 `BlurView`，滚动时下方内容透色发灰。
- **修改方案**：
  1. 新增持久化外观设置（跟随系统 / 浅色 / 深色），在「我的」页分组列表中提供切换入口，并统一供 `useTheme()`、`BlurView` 与 `cardShadow()` 读取。
  2. 「我的」页将顶部账号卡片改为整卡可点击（右侧加 `chevron.right` 箭头）直达账号设置，移除下方孤立的“账号设置”大按钮。
  3. 抽离统一的二级页顶栏组件，使用不透明 `colors.surface` + `hairline` 底边（或完整接入 `BlurView`），避免裸半透明透底。

### 7. [P2] 移动端筛选抽屉暴露数据库 ID 输入
- **问题定位**：[review-screen.tsx](../App-Android/src/features/review/review-screen.tsx#L277-L287)
- **现状问题**：审核“全部列表”筛选抽屉要求手动输入纯数字“文章 ID / 用户 ID”，不符合移动端单手操作心智。
- **修改方案**：将 ID 精确查询收进可折叠的“高级筛选”，首层仅保留状态、私密/公开、仅看主贴、时间范围等移动端高频筛选项。

---

## 五、网页管理端（`Front-Admin`）详细问题与修改方案

### 1. [P0] 仪表盘严重违背 `Front/AGENTS.md` 第 14 条，信息过载且主次不分
- **问题定位**：[Dashboard.vue](../Front/Front-Admin/src/views/Dashboard.vue#L51-L61)、[Dashboard.vue](../Front/Front-Admin/src/views/Dashboard.vue#L140-L299)、[style.css](../Front/Front-Admin/src/style.css#L712-L718)
- **现状问题**：
  1. `Front/AGENTS.md` 第 14 条明确规定：桌面端仪表盘采用 **4 张核心指标卡（24px 间距）+ 下方 2/3 主趋势图 + 1/3 构成卡片**，且遵循“灰阶为主，一色强调”。
  2. 实际 `Dashboard.vue` 顶部一次平铺了 **9 张同权指标卡**，配了蓝/青/绿/紫/橙 5 种彩色图标底块，信息过载且视觉杂乱；下方 4 张图呈 2×2 等宽排列（`repeat(2, 1fr)`），未区分主次。
  3. 顶部放了冗余文案“站点数据概览”；日期筛选缺少“近 7 天 / 近 30 天”一键快捷按钮（不如 Android 统计页好用）。
- **修改方案**：
  1. **核心指标行（4 列等宽，24px 间距）**：精选 4 张核心卡——「区间浏览量（PV）」「区间访客数（UV，底部辅助信息展示新访客数）」「待审事项（高亮待审评论 + 待审留言总数，支持点击直达审核）」「公开文章（底部辅助信息展示文章总数）」。图标芯片采用克制中性灰阶底托，仅待审非零时用语义橙强调。
  2. **主分析行（2/3 + 1/3 栅格，窄屏自动堆叠）**：
     - 左侧 2/3：合并「浏览量（主强调蓝）」与「新访客（中性深灰）」为**双系列主趋势图**，浅色虚线网格，tooltip 同步展示双指标，图例与主数值中心线对齐，右上角保留“查看数据 / 返回图表”切换。
     - 右侧 1/3：**构成/占比卡片**（如站点流量分布或来源占比堆叠进度条 + 下方等宽右对齐明细列表 + 最多 1 条精炼摘要）。
  3. **次级排行区**：文章访问排行、地域分布放在第二屏按需浏览。
  4. 删除“站点数据概览”冗余说明；在日期筛选条增加「近 7 天 / 近 30 天」快捷切换按钮。

### 2. [P0] 缺少暗色模式，且三份全局 CSS 存在重复覆盖与非 4px 魔法数字
- **问题定位**：[element-ui.css](../Front/Front-Admin/src/assets/styles/element-ui.css#L1-L40)、[main.css](../Front/Front-Admin/src/assets/styles/main.css#L3-L60)、[style.css](../Front/Front-Admin/src/style.css#L60-L320)
- **现状问题**：
  1. `Front-Admin` 是五端中唯一完全不支持暗色模式的端（硬编码 `#f5f7fa`、`#ffffff`、`#303133`、`#fafbfc`、`#fafafa`）。
  2. `.el-card`、`.page-header`、`.muted-text` 在多个 CSS 文件中重复定义并互相覆盖（例如卡片圆角一会儿 `10px` 一会儿 `12px`）。
  3. 大量非 4px 基准刻度的魔法数字：`min-height: 33px`、`min-height: 37px`、`height: 45px`、`padding: 15px 0`、`margin-left: 17px`、`padding: 25px`、`padding: 18px 22px`、`gap: 10px`、`gap: 15px`、`margin: 22px 0`。
- **修改方案**：
  1. 梳理 CSS 分层：`element-ui.css` 仅负责 Element Plus 变量桥接，`style.css` 统一维护业务 Token 与组件样式，消除重复定义。
  2. 补齐 `html.dark` 暗色 Token（与全站冷炭黑 `#111318`/`#191d24` 对齐），并在 `AdminLayout.vue` 顶栏右侧增加主题切换按钮（支持跟随系统 / 手动切换），同步适配 ECharts 深浅色配置。
  3. 将全部控件高度、内边距与间距规整至 4px 刻度：顶栏控件统一 `40px` 高，普通按钮 `36px`/`40px`，表头 `44px`，单元格 `12px 16px`，弹窗内边距 `24px`。

### 3. [P1] 表格全部居中对齐影响扫读；登录页双主按钮争抢焦点
- **问题定位**：[style.css](../Front/Front-Admin/src/style.css#L106-L147)、[Login.vue](../Front/Front-Admin/src/views/Login.vue#L184-L202)、[AdminLayout.vue](../Front/Front-Admin/src/views/AdminLayout.vue#L108-L113)
- **现状问题**：
  1. `.el-table th, .el-table td { text-align: center; }` 把文章标题、评论正文、日志描述等变长文本全部强行居中，扫读视线呈锯齿状跳动；数字列也无法纵向对齐。
  2. `Login.vue` 邮箱模式下，“发送邮箱验证码”和“登录”都用了 `type="primary"`，违背“单操作区唯一主动作”原则。
  3. 侧边栏折叠时显示 `icon-guanliduan`，与登录页的 `D↗` 品牌标志不统一。
  4. 表格行内文字按钮高度仅 `24px`、字号 `12px`，点击热区偏小。
- **修改方案**：
  1. 表格遵循成熟 SaaS 对齐准则：**名称/标题/正文列左对齐，数值/日期列右对齐 + `tabular-nums`，状态标签列居中，操作列右对齐**。
  2. `Login.vue` 中“发送邮箱验证码”改为默认次级按钮（描边），仅“登录”保留 `type="primary"`。
  3. 侧边栏顶部引入 `D↗` 品牌徽标（展开时 `D↗` + “管理控制台”，收起时仅展示 `D↗`）。
  4. 表格行内操作按钮热区提升至 `28–32px`，超过 3 个操作时将低频/危险动作收进“更多”菜单。

---

## 六、博客前台（`Front-Blog`）详细问题与修改方案

### 1. [P0] 首页首屏内容下沉 + 过度装饰（40vh 大图、写死 Slogan、黄历三栏挤压）
- **问题定位**：[HeroBanner.vue](../Front/Front-Blog/src/components/HeroBanner.vue#L36-L43)、[HeroBanner.vue](../Front/Front-Blog/src/components/HeroBanner.vue#L58-L70)、[Home/index.vue](../Front/Front-Blog/src/view/Home/index.vue#L66-L70)、[Home/index.vue](../Front/Front-Blog/src/view/Home/index.vue#L127-L135)、[HomeTimeWidgets.vue](../Front/Front-Blog/src/components/HomeTimeWidgets.vue#L1-L120)
- **现状问题**：
  1. `HeroBanner` 桌面端占 `40vh`（至少 `280px`），且模板内硬编码 slogan（“随便坐坐，看看我写的字 —— 些许技术、心得、生活日常和胡思乱想。”），直接违背 `Front/AGENTS.md` 第 6 条“不添加 slogan 式文字”，同时把最新文章压到首屏下方。
  2. `>1220px` 宽屏采用三栏布局，左侧固定塞入高达 1090 行代码的 `HomeTimeWidgets`（实时电子时钟 + 农历 + 黄历宜忌/星宿/冲煞），不仅与黑白极简技术博客的现代审美（Linear / Vercel Blog / AstroPaper）格格不入，还与右侧 `SidebarCard` 夹击挤压了中间文章主列。
- **修改方案**：
  1. **瘦身 Hero 区域**：首页 Hero 高度降至 `220–260px`（或文章页采用更紧凑的无大图标题头，仅在文章配置封面时展示克制横幅）；删除硬编码 slogan，改为仅在后端配置了简短站点介绍时展示。
  2. **回归二栏主次布局**：移除首页左侧 `HomeTimeWidgets` 栏，改为 **左侧宽幅文章流（`minmax(0, 1fr)`）+ 右侧精简侧栏（`280–300px`）**，总宽 `1120px` 居中，让访问者在 `1440×900` 和 `390×844` 首屏都能第一时间看到文章标题与摘要。

### 2. [P0] 样式架构腐化（173 处 `!important`）与语义标签过度抹灰
- **问题定位**：[main.scss](../Front/Front-Blog/src/assets/styles/main.scss#L141-L168)、[main.scss](../Front/Front-Blog/src/assets/styles/main.scss#L225-L300)、[ArticleCard.vue](../Front/Front-Blog/src/components/ArticleCard.vue#L66-L206)、[Home/index.vue](../Front/Front-Blog/src/view/Home/index.vue#L215-L227)
- **现状问题**：
  1. `ArticleCard.vue`、`.search-result-tip` 等组件内大量硬编码亮色（`#fff`、`#ebeef5`、`#303133`、`#606266`、`#f5f7fa`），迫使 `main.scss` 在 `html.dark` 下编写了 **173 处 `!important`** 进行覆盖，极难维护且容易在新增组件时漏适配。
  2. `main.scss` 将 `el-tag--success / warning / danger / info` 全部强制抹为黑白灰，导致个人中心、订阅确认、评论审核状态等需要语义反馈的场景失去颜色区分。
- **修改方案**：
  1. 所有组件样式彻底替换为语义化 CSS 变量（`var(--blog-card)`、`var(--blog-text)`、`var(--blog-text2)`、`var(--blog-border)`、`var(--blog-hover)`），暗色模式只需在 `html.dark` 切换变量值，**将 `main.scss` 中的 173 处 `!important` 逐步清零**。
  2. 恢复 Element Plus 状态标签的克制语义色（对齐全站低饱和绿/橙/红），仅文章普通 `#标签` 维持黑白灰。

### 3. [P1] 文章卡片元信息过载，顶栏工具拥挤
- **问题定位**：[ArticleCard.vue](../Front/Front-Blog/src/components/ArticleCard.vue#L14-L61)、[ArticleCard.vue](../Front/Front-Blog/src/components/ArticleCard.vue#L148-L160)、[BlogHeader.vue](../Front/Front-Blog/src/components/BlogHeader.vue#L113-L134)
- **现状问题**：
  1. 单张文章卡片堆砌了封面、超大 `25px` 绝对定位的置顶图标（易与右上角内容冲突）、分类、精确到秒的日期时间、标题、摘要、标签、浏览量、评论数、点赞数、字数、阅读时长，视觉密度过高。
  2. `BlogHeader` 右侧同时放置迷你音乐播放器（含歌名/控制）、主题切换与账号入口，在 `1024–1280px` 笔记本屏幕下容易过早触发 `compactNav` 折叠桌面导航。
- **修改方案**：
  1. **精简 `ArticleCard`**：移除绝对定位的 `25px` 置顶大图标，改为与分类/日期同行的精致 `12px` “置顶”微标；列表日期格式化为 `YYYY-MM-DD`；底部 meta 精简为「阅读时长 · 浏览量 · 评论数 · 点赞数」（字数留到文章详情页），数字启用 `tabular-nums`。
  2. **收敛 `BlogHeader` 播放器**：默认收起为单图标微胶囊按钮（播放中带柔和脉冲点），点击后在下拉浮层中展示切歌与歌词，释放顶栏横向空间。
  3. **文章阅读体验增强**（[Article/index.vue](../Front/Front-Blog/src/view/Article/index.vue#L170-L186)、[reading-content.css](../Front/Front-Blog/src/shared/reading-content.css#L1-L50)）：确保桌面端正文主列宽控制在 `680–720px`（中文约 34–38 字/行），补充正文图片点击灯箱放大能力，并在窄屏提供正文顶部的可折叠目录。

---

## 七、个人主页（`Front-Home`）与在线简历（`Front-Cv`）详细问题与修改方案

### 1. [P1] `Front-Home`：大屏单卡过宽、无手动主题切换、入口主次不分
- **问题定位**：[Front-Home/src/style.css](../Front/Front-Home/src/style.css#L71-L81)、[Front-Home/src/style.css](../Front/Front-Home/src/style.css#L187-L217)、[Front-Home/src/style.css](../Front/Front-Home/src/style.css#L415-L425)、[Front-Home/src/App.vue](../Front/Front-Home/src/App.vue#L102-L177)
- **现状问题**：
  1. 主卡片 `max-width: 1200px` 配合全居中排版，在桌面宽屏下左右留白过大、社交按钮拉得过扁，视觉松散。
  2. 所有链接（博客、简历、GitHub、社交媒体）全部平铺在同一个 `.links` 网格里，权重完全相同，访客第一眼看不到“最应该先去哪里”（对比 Rauno / Paco / Lee Robinson 清晰的主次动线）。
  3. 仅支持 `@media (prefers-color-scheme: dark)` 跟随系统，**缺少手动切换深浅色按钮**，与 `Front-Blog` 和 `Front-Cv` 体验割裂。
- **修改方案**：
  1. 收紧单卡最大宽度至 `760–840px`（或在桌面端采用更紧凑的上下分区/轻量 Bento 卡片），在页面或主卡右上角增加与 `Front-Cv` 一致的极简主题切换按钮（持久化到 `localStorage` 并支持跟随系统）。
  2. 建立清晰入口层级：将核心目的地（如“阅读博客”“查看简历”）设为上方 1～2 个主行动入口（墨黑主按钮 / 高对比主卡），下方 `.links` 仅承载次级社交与外链，并适当限制每行网格列宽避免过扁。
  3. 同步色板至全站统一灰阶（画布 `#f5f7fa` / 深色 `#111318`，卡片 `#ffffff` / 深色 `#191d24`）。

### 2. [P1] `Front-Cv`：头部冗余元素压低首屏露出，灰阶与打印细节待统一
- **问题定位**：[Front-Cv/src/App.vue](../Front/Front-Cv/src/App.vue#L176-L236)、[Front-Cv/src/style.css](../Front/Front-Cv/src/style.css#L1-L23)、[Front-Cv/src/style.css](../Front/Front-Cv/src/style.css#L161-L240)
- **现状问题**：
  1. `Front-Cv` 整体布局克制、动效与工具栏质感在五端中表现最好，但页头仍保留装饰性全大写 `.eyebrow`（`CURRICULUM VITAE`），与 `Front/AGENTS.md` “去掉装饰标签”原则略有冲突。
  2. `contact-list` 与 `social-list` 分成两排胶囊堆在 hero 下方（且 GitHub、个人网站容易在两排中重复），拉高了头部，削弱了桌面 `1440×900` 首屏露出第一段经历的效率。
  3. 色板（`#1a1a1a` / `#303030` / `#e8e8e8`）独立于全站 Token。
- **修改方案**：
  1. 移除 `CURRICULUM VITAE` 装饰 eyebrow，将联系方式与社交链接去重合并为更紧凑的一组信息条，让首屏更快直达“教育/工作经历”。
  2. 经历时间列统一启用 `tabular-nums`（桌面端固定对齐列宽，窄屏自动贴近职位标题），并核对 `@media print` 下强切浅底深字、隐藏顶栏工具、对每条经历卡片加 `break-inside: avoid` 防止打印跨页腰斩。
  3. 同步浅深色 Token 至全站统一灰阶。

---

## 八、分阶段落地路线图与验收清单

建议按 **P0 → P1 → P2** 分三批独立提交，每批改造后均在桌面（`1440×900`、`1280×800`）、窄屏（`390×844`、`360dp`）及深浅色模式下截图对照验收：

### 第一阶段（P0：统一视觉基因与核心首页骨架）
- [ ] **五端 Token 对齐**：按第三章色板与 4px 刻度，分别更新 `App-Android`、`Front-Admin`、`Front-Blog`、`Front-Home`、`Front-Cv` 的本地主题变量；`Front-Admin` 补齐暗色模式；`Front-Blog` 清除组件硬编码色值与 173 处 `!important`。
- [ ] **主按钮回归统一**：`App-Android` 的 `ActionButton` `primary` 改为墨黑、`secondary` 改为中性灰描边，收敛单一功能强调蓝 `#2563eb` / `#6ea3f8`。
- [ ] **双后台首页重构**：`Front-Admin` `Dashboard.vue` 重构为“4 指标卡 + 2/3 双系列趋势图 + 1/3 构成卡”；`App-Android` `DashboardScreen` 补齐今日 PV/UV 双卡与 7 日趋势预览、收敛“全部管理”入口与四色底块。
- [ ] **博客首屏瘦身**：`Front-Blog` 去掉硬编码 slogan、收紧 Hero 高度、移除首页左侧 `HomeTimeWidgets` 回归二栏主次阅读布局，并恢复状态标签语义色。
- [ ] **Android 底部导航升级**：为 `TabLayout` 激活态增加胶囊指示底托并修正 `99+` 红点定位。

### 第二阶段（P1：高频交互与跨端体验打磨）
- [ ] **补齐手动主题切换**：为 `App-Android`（「我的」页）与 `Front-Home`（右上角）补齐“跟随系统 / 浅色 / 深色”手动切换。
- [ ] **Web Admin 表格与表单细节**：文本左对齐、数字右对齐 + `tabular-nums`；登录页去双主按钮；侧栏接入 `D↗` 品牌微标；清理非 4px 魔法数字。
- [ ] **Android 顶栏与抽屉升级**：`AdminScreen` 悬浮顶栏保留右侧核心操作并支持点按回顶；`BottomSheet` 改用 `translateY` 合成层动画；「我的」页合并头像卡直达账号设置；二级页顶栏统一不透明或标准毛玻璃。
- [ ] **Blog / Home / Cv 细节收敛**：精简 `ArticleCard` 元信息与 `BlogHeader` 音乐播放器；`Front-Home` 收紧主卡宽度并建立主次入口层级；`Front-Cv` 去装饰 eyebrow、合并联系/社交胶囊并加固打印分页。

### 第三阶段（P2：长尾体验与极限场景验收）
- [ ] **移动端筛选减负**：将 `App-Android` 审核筛选中的纯数字 ID 查询折叠至“高级筛选”。
- [ ] **四条核心路径真机/浏览器端到端验收**：
  1. Android `360dp` + 200% 大字号下完整走通“待审队列 → 父子对话审核 → 返回原位置”及“编辑 → 预览 → 保存”；
  2. Web Admin 深浅色双模式下走通“仪表盘筛选切换 → 文章列表批量操作 → 弹窗焦点恢复”；
  3. Blog 桌面端与 `390×844` 手机端走通“首屏扫读 → 长文阅读与目录跳转 → 评论提交与点赞”；
  4. Home 与 Cv 走通“手动切深浅色 → 入口跳转 → Cv A4 PDF 打印预览无拆页、链接可点”。
