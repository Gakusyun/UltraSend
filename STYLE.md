# UltraSend 界面样式规范（Material 3 Expressive）

本文件是 UltraSend 的 UI 实现规范，基于 **Material Design 3（MD3）Expressive** 与 Google 的 **Compose-first** 路线。目标是让所有界面共用同一套令牌、组件和交互语言：换主题（浅色/深色/动态取色/OLED）时无需逐屏改代码。

规则优先级：`CODEBUDDY.md` 的硬性约束 > 本文件 > 通用 MD3 文档。冲突时以项目约束为准（例如“禁止渐变”“只保留中英双语”）。

---

## 0. 技术基线（以实际代码为准）

| 项 | 当前值 | 位置 |
|----|--------|------|
| 语言 / UI 框架 | Kotlin + Jetpack Compose | 全模块 |
| AGP / Kotlin | 9.5.1 / 2.4.21 | `gradle/libs.versions.toml` |
| Compose BOM | 2026.11.01 | `gradle/libs.versions.toml` |
| Material3 | 由 BOM 提供（已稳定，Expressive API 无需 alpha 标记即可使用） | `app/build.gradle.kts` |
| compileSdk / minSdk / targetSdk | 37 / 26 / 37 | `app/build.gradle.kts:48-63` |
| 主题入口 | `UltraSendTheme` | `ui/theme/Theme.kt:79-113` |

> 注：`CODEBUDDY.md` 中记录的 AGP 8.7.3 / Kotlin 2.0.21 / alpha10 是旧快照。升级已完成，Expressive API（`MaterialExpressiveTheme`、`MotionScheme.expressive()`、`Shapes` 的 expressive 档次、`LinearWavyProgressIndicator` 等）现在已是稳定基线，按稳定版用法编写。

---

## 1. 核心原则

1. **只用 MD3 组件**：`androidx.compose.material3.*`，不混用 MD2 / Views 风格组件。
2. **只用语义令牌**：颜色、字体、形状、动效一律通过 `MaterialTheme` 获取，不写死色值、字号或圆角数字（少数明确例外见下文）。
3. **Compose-first**：新界面用 Compose；颜色/形状/动效随主题自动适配。
4. **无渐变**：`CODEBUDDY.md` 明确禁止渐变。用纯色大色块、层次化 surface 和大字号表达层级。
5. **响应式**：从窗口尺寸类出发，不假设固定手机宽度。
6. **所有用户可见文案进 `strings.xml`**，中英双份同步（见第 11 节）。

---

## 2. 主题入口

所有屏幕必须包在 `UltraSendTheme` 内。当前实现（`ui/theme/Theme.kt`）：

- 动态取色优先：Android 12+（API 31+）且 `dynamicColor = true` 时用 `dynamicLightColorScheme` / `dynamicDarkColorScheme`（`Theme.kt:87-94`）。
- 静态回退：`LightColors` / `DarkColors` 是手工调校的品牌色方案（`Theme.kt:20-50`）。
- OLED 模式：深色下把背景与各级 surface 压到纯黑/近黑（`Theme.kt:95-105`）。
- 统一使用 `MaterialExpressiveTheme`，并注入 expressive 的 shapes / typography / motionScheme（`Theme.kt:106-112`）。

新增令牌只在 `Theme.kt` 一处定义，禁止在单个 Composable 里另建一套调色板。

---

## 3. 颜色

### 3.1 用令牌，不用字面色值

```kotlin
// 正确
Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
Surface(color = MaterialTheme.colorScheme.surfaceContainerLow)

// 错误：写死颜色会破坏深色 / 动态取色 / 对比度
Text(text, color = Color(0xFF666666))
Surface(color = Color(0xFFF5F5F5))
```

唯一允许的字面色值：主题方案本身（`Theme.kt`）、二维码黑白点位（`UltraSendRoot.kt:1506-1507`）、以及要求纯白的二维码底板（`UltraSendRoot.kt:1424`）。

### 3.2 成对使用（tonal pairing）

前景永远是对应 `onX` 角色，禁止任意搭配：

| 容器色 | 前景色 |
|--------|--------|
| `primary` | `onPrimary` |
| `primaryContainer` | `onPrimaryContainer` |
| `secondaryContainer` | `onSecondaryContainer` |
| `tertiaryContainer` | `onTertiaryContainer` |
| `errorContainer` | `onErrorContainer` |
| `surface*` | `onSurface` / `onSurfaceVariant` |

层级通过 **surface 色调** 表达，而不是阴影：页面底色 `surface` → 卡片 `surfaceContainerLow` → 强调卡片 `surfaceContainer` / `surfaceContainerHigh` → app bar / nav 区 `surfaceContainerLow`。

### 3.3 项目中已有的语义分工

遵循这些既定用法，保持全 App 一致：

- **主状态卡 / 身份卡**：`primaryContainer` + `onPrimaryContainer`（`UltraSendRoot.kt:796-829`，`HistoryScreen.kt:189-205`）。
- **次要入口 / 设备行 / 设置卡片**：`surfaceContainerLow`（`UltraSendRoot.kt:962-966, 1766`）。
- **浏览器分享 / 网页接收入口**：`tertiaryContainer` + `onTertiaryContainer`（`UltraSendRoot.kt:678-679, 835-864`）。
- **次级说明文字**：`onSurfaceVariant`（`UltraSendRoot.kt:431-432, 986-989`）。
- **错误 / 失败状态**：`error`（`UltraSendRoot.kt:1054, 1265, 1469`）。
- **成功 / 收藏 / 主操作图标**：`primary`（`UltraSendRoot.kt:999-1006, 1053`）。
- **导航栏 / 顶栏容器**：`surfaceContainerLow` / `surfaceContainer`（`UltraSendRoot.kt:389, 1562`，`HistoryScreen.kt:92`）。

状态色动画用 `MaterialTheme.motionScheme.defaultEffectsSpec<Color>()` 过渡，例如网页接收卡的激活色（`WebReceive.kt:62`）。

---

## 4. 字体

统一使用 `MaterialTheme.typography` 的语义角色，不手写 `fontSize` / `fontWeight` / `letterSpacing`。`Theme.kt:65-77` 已把以下角色映射到 **Emphasized** 变体（display / headline / titleLarge / labelLarge），用于形成 expressive 的强弱对比：

| 场景 | 角色 |
|------|------|
| 页面主标题 / 品牌名 | `displaySmall`（`UltraSendRoot.kt:777`） |
| 身份卡片主文本 | `headlineLarge`（`UltraSendRoot.kt:807`） |
| 分区标题、强调入口标题 | `titleMediumEmphasized` / `titleSmallEmphasized`（`UltraSendRoot.kt:874, 849, 1770`） |
| 列表项标题 / 按钮 | `titleMedium` / `labelLarge` |
| 正文说明 | `bodyMedium` / `bodyLarge` |
| 次级说明、脚注 | `bodySmall` + `onSurfaceVariant`（`UltraSendRoot.kt:431-432`） |
| 数据标签、PIN、文件大小 | `labelMedium` / `labelSmall` |

**例外（明确允许）**：

- PIN 码、配对码、URL、指纹等机器文本使用 `FontFamily.Monospace` + `letterSpacing` 手动设置（`UltraSendRoot.kt:1458-1460, 1636-1638`）。
- 图标徽标尺寸等非文本 spacing 仍用 `dp`。

不要在普通文案上手调字重或字距；需要强调时改用对应的 `*Emphasized` 角色。

---

## 5. 形状

`ExpressiveShapes`（`Theme.kt:52-63`）提供完整的 MD3 圆角档次，**只用 `MaterialTheme.shapes.*`**，不写 `RoundedCornerShape(n.dp)` 魔法数字：

| 令牌 | 值 | 本项目的用途 |
|------|----|--------------|
| `extraSmall` | 4dp | 极小元素 |
| `small` | 8dp | 文本框、菜单、语言选择项 |
| `medium` | 12dp | 卡片内芯片、对话框行 |
| `large` | 16dp | 设备行、传输行、banner、按钮底板（`UltraSendRoot.kt:963, 963, 835`） |
| `largeIncreased` | 20dp | 二维码底板、状态卡（`UltraSendRoot.kt:801, 1425`） |
| `extraLarge` | 28dp | 大面板、对话框 |
| `extraLargeIncreased` | 32dp | 主状态卡（`UltraSendRoot.kt:801`） |
| `extraExtraLarge` | 48dp | 最大容器 |
| `full` | — | 按钮、芯片、FAB、圆形头像 |

圆形元素用 `CircleShape`（`UltraSendRoot.kt:1367`）。按钮、FAB、芯片默认全圆角，不要单独改小。

---

## 6. 动效

基线由 `MotionScheme.expressive()` 提供（`Theme.kt:108`）。所有动画通过 `MaterialTheme.motionScheme` 取 `defaultEffectsSpec<T>()` / `fastEffectsSpec<T>()` / `defaultSpatialSpec<T>()` / `fastSpatialSpec<T>()`：

- **屏幕切换**：`AnimatedContent` + 水平滑入淡入、shared-axis 风格，新画面从第一帧即在屏上（`UltraSendRoot.kt:269-289`）。入场用 `default*Spec`，出场用 `fast*Spec`。
- **数值动画**：进度条 `animateFloatAsState(animationSpec = motionScheme.defaultEffectsSpec<Float>())`（`UltraSendRoot.kt:1039-1043`）。
- **颜色状态**：`animateColorAsState` 用 `defaultEffectsSpec<Color>()`（`WebReceive.kt:62`）。
- **动态组件优先**：进行中用 `LinearWavyProgressIndicator`（`UltraSendRoot.kt:1091, 1272`），完成/失败用普通 `LinearProgressIndicator`，空态用 `LoadingIndicator`（`UltraSendRoot.kt:897`）。

不要自造 `tween()` / `spring()` 时长数字；需要弹簧感时用 expressive 组件自带的运动。

---

## 7. 组件规范

### 7.1 常用组件选择

| 需求 | 用 | 参考 |
|------|----|------|
| 页面骨架 | `Scaffold` + `SnackbarHost` | `UltraSendRoot.kt:649-651` |
| 顶栏 | `TopAppBar`，`containerColor = surfaceContainer` | `UltraSendRoot.kt:1555-1563` |
| 主操作区 | `FloatingActionButtonMenu` + `ToggleFloatingActionButton` | `UltraSendRoot.kt:653-689` |
| 长列表 | `LazyColumn` + `items(key = ...)` | `UltraSendRoot.kt:692-748` |
| 行 / 卡片 | `Surface(onClick, shape, color)` | `UltraSendRoot.kt:962-966` |
| 设置分组 | `Card` + `surfaceContainerLow` | `UltraSendRoot.kt:1766` |
| 单项选择 | `SingleChoiceSegmentedButtonRow` / `SegmentedButton` | `UltraSendRoot.kt:1806-1816` |
| 开关 | `Switch` | `UltraSendRoot.kt:1793` |
| 输入 | `OutlinedTextField` | `UltraSendRoot.kt:434-445, 1575-1588` |
| 确认/审批 | `AlertDialog`（按钮：主操作 `Button`，次操作 `TextButton`） | `UltraSendRoot.kt:424-471, 1107-1164` |
| 底部面板 | `ModalBottomSheet`（`rememberBottomSheetState`） | `UltraSendRoot.kt:474-504` |
| 宽屏导航 | `NavigationRail` | `UltraSendRoot.kt:388-409` |
| 反馈 | `Snackbar` + `SnackbarHostState` | `UltraSendRoot.kt:205, 221` |

### 7.2 按钮层级

每个对话框只保留一个强调操作：

- 主操作（接受 / 保存 / 添加 / 复制）：`Button`（filled）。
- 次操作（取消 / 关闭 / 拒绝）：`TextButton`。
- 低强调但需轮廓时：`OutlinedButton`（`UltraSendRoot.kt:1491, 1589`）。
- 纯图标操作：`IconButton`（`UltraSendRoot.kt:780-791`）。

### 7.3 图标

统一用 rounded 图标族：`Icons.Rounded.*`；有方向含义的用 `Icons.AutoMirrored.Rounded.*`（返回、发送、打开）（`UltraSendRoot.kt:51, 63, 67, 1559`）。装饰性图标 `contentDescription = null`；可点击图标必须有文案描述（`UltraSendRoot.kt:781, 1084`）。

### 7.4 自包含状态

会把 StateFlow 收集下沉到最小子组件，避免整屏重组：例如 `TransferSection` 自己 `collectAsStateWithLifecycle`（`UltraSendRoot.kt:913-936`）。新组件沿用此模式，不要把高频 progress 状态提到根 Composable。

---

## 8. 布局与响应式

- 用 `calculateWindowSizeClass(...).widthSizeClass` 分流（`UltraSendRoot.kt:265, 385-421`）：
  - **Compact**：全宽单栏。
  - **Medium**：居中，`widthIn(max = 1040.dp)`。
  - **Expanded**：左侧 `NavigationRail` + 右侧内容，内容同样限制最大 1040dp。
- 大屏必须限制内容最大宽度（本项目为 1040dp），避免超宽文字行。
- **8dp 间距体系**：以 8dp 为基数——列表项间距 `8.dp`（`UltraSendRoot.kt:697`），行内 `14.dp`，卡片内 `16.dp`，页面左右 `16.dp`，状态卡 `24.dp`。保持margin/padding/gap 成倍数，方便跨尺寸适配。
- 内容底部预留 FAB 空间：`contentPadding = PaddingValues(bottom = 104.dp)`（`UltraSendRoot.kt:696`）。
- 处理 insets：用 `Scaffold` 的 `padding` 和 `WindowInsets`，不要硬编码状态栏高度。主题 XML 已用透明系统栏（`res/values/themes.xml`），由 Compose 侧接管边到边。
- 折叠屏：不把交互元素跨铰链摆放。

---

## 9. 导航与交互

- 项目采用**单根 + 屏幕状态**（`Screen.Home / Settings / History`，`UltraSendRoot.kt:158`）加对话框 / 底部面板承载临时流程，而非多目的地 NavHost。新功能优先复用这一结构。
- `BackHandler` 处理各子屏幕返回（`UltraSendRoot.kt:292, 337`）。
- 审批类对话框设置 `DialogProperties(dismissOnClickOutside = false)` 防误触（`UltraSendRoot.kt:1111`）。
- 危险操作（清空历史、取消传输）必须二次确认（`HistoryScreen.kt:157-170`）。

---

## 10. 无障碍

- 可点击元素必须有 `contentDescription`，文案走 `stringResource`（`UltraSendRoot.kt:781, 1084, 1559`）。
- 触摸目标至少 48dp（`IconButton` 默认满足）。
- 状态不能只靠颜色表达：配合图标 / 文案（传输状态同时用图标 + 颜色，`UltraSendRoot.kt:1046-1056`）。
- 正文对比度：普通文字 ≥ 4.5:1，大文字/图标 ≥ 3:1；成对使用 `onX` 令牌即默认满足，新增自定义色必须校验。

---

## 11. 文案与国际化

- **所有用户可见文案**定义在 `res/values/strings.xml`；代码里用 `stringResource(R.string.xxx)` / `pluralStringResource(...)`，禁止硬编码字符串。
- **只维护两套语言**：`values/`（英文，默认）与 `values-zh-rCN/`（简体中文）。**不要**新增或恢复 ja、zh-TW、de、es、fr 等其他目录。
- 新增文案时两个文件**同步添加**，保持占位符（如 `%1$s`、`%1$d`）和 plurals 一致。
- 设置里的语言选项硬编码为“系统 / English / 简体中文”（`UltraSendRoot.kt:1720-1724`），不要加入其他语言选项。
- 产品名、机器文本（URL、指纹、PIN）可直接使用原文。

---

## 12. 反面模式（禁止）

- 渐变背景（`CODEBUDDY.md` 硬性禁止）。
- 混用 MD2（`@material/mdc-*` 风格）或 Android Views 组件。
- 写死颜色 / 字号 / 圆角 / 动画时长，绕过 `MaterialTheme` 令牌。
- 任意颜色搭配（如 `primary` 上放 `onSurface`），破坏动态取色与对比度。
- 用阴影当默认层级手段——层级用 surface 色调表达。
- 用手调 `tween/spring` 替代 `motionScheme`。
- 手机宽度的硬编码布局分支，忽略 Medium/Expanded 窗口类。
- 在 Compose 组件内自建调色板 / 重复定义主题令牌。
- 新增语言目录或漏掉中文翻译。
- 把用户可见文案写在 `.kt` 里。

---

## 13. 提交前检查清单

- [ ] 只用了 `androidx.compose.material3` 组件与 `MaterialTheme` 令牌。
- [ ] 新增颜色成对使用 `X` / `onX`，深色 + 动态取色下对比度正常。
- [ ] 圆角走 `MaterialTheme.shapes.*`，动画走 `motionScheme`。
- [ ] 无渐变、无写死的色值/字号/圆角/时长。
- [ ] 以窗口尺寸类验证了 Compact / Medium / Expanded 布局，大屏限制最大宽度。
- [ ] 所有可点击元素有 `contentDescription`，触摸目标 ≥ 48dp。
- [ ] 新增文案已同步 `values/` 与 `values-zh-rCN/`，占位符一致；未引入其他语言。
- [ ] 真机浅色/深色（及 OLED）下肉眼检查通过。
