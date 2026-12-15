# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目目标

Kotlin + Jetpack Compose + Material 3 Expressive 的 LocalSend 兼容 Android 客户端（UltraSend），实现 LocalSend 协议 v2.2。包名 `com.chikika.ultrasend`；minSdk 26，compileSdk 37.1（AGP `release(37){ minorApiLevel = 1 }`），targetSdk 37，buildTools 固定 36.0.0。

上游参考检出为同级的 `../localsend-1.19.0`（Flutter + Rust）；协议行为有疑问时以它为准，`AGENTS.md` 记录了 TLS、multicast、web-send 的语义。`STYLE.md` 是本项目的 UI 规范（MD3 Expressive、语义令牌、无渐变、仅中英双语、响应式窗口类），改界面前先读它。

Localsend 协议：https://github.com/localsend/protocol

## 构建

环境：JDK 21（`/usr/lib/jvm/java-21-openjdk`）、Android SDK（`local.properties` 中 `sdk.dir=/opt/android-sdk`）。统一用 `./gradlew`，wrapper 固定 Gradle 9.9.3（腾讯镜像）；AGP 9.5.3、Kotlin 2.5.0、Compose BOM 2026.12.00、KSP 2.3.15。Material3 由 BOM 管理，不再单独钉 alpha；Expressive API 仍在使用处保留 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`。Java 编译目标为 17（`compileOptions`）。

```bash
./gradlew :app:assembleDebug      # -> app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease    # 需要仓库根目录的 keystore.properties
./gradlew :app:lintDebug
./gradlew :app:testDebugUnitTest  # app/src/test 下的 JVM 单元测试
./gradlew :app:testDebugUnitTest --tests "com.chikika.ultrasend.util.FormatTest"
```

依赖下载优先走 `settings.gradle.kts` 里配置的阿里云/腾讯镜像；失败时改用代理：

```bash
export http_proxy=http://192.168.4.1:7890 https_proxy=http://192.168.4.1:7890
./gradlew :app:assembleDebug
```

签名：`keystore.properties`（已 gitignore）驱动 release 签名。存在该文件时 **debug 构建也复用 release 签名**，这是有意的——debug/release 可以互相覆盖安装。不要提交 keystore 或 `keystore.properties`；keystore 丢失后已安装的应用将永远无法升级。release 开启 R8 + 资源压缩，ProGuard 保留 kotlinx.serialization 与 BouncyCastle 相关类。

版本：`version.properties` 的 `VERSION_CODE` 被 git 跟踪，只在任务名包含 `assemble` / `install` 时 +1（`test`、`lint` 不会改文件）；`versionName` 是当前 git 短哈希。跑构建会弄脏 `version.properties`，属于预期行为。

lint 禁用了 `NullSafeMutableLiveData`、`FrequentlyChangingValue`、`RememberInComposition`、`AutoboxingStateCreation`：当前 Kotlin/AGP 组合下这些检测器会崩溃（原因写在 `app/build.gradle.kts`），不要当成待修告警。

## 测试与真机调试

目前只有 JVM 单元测试（`app/src/test`；没有 `androidTest`，也没有 CI）。跑单个类/方法用上面的 `--tests`，例如 `--tests "com.chikika.ultrasend.core.http.MiniHttpTest"`。

本机通常通过 adb 连接一台实体机（先 `adb devices` 确认）：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.chikika.ultrasend/.MainActivity
adb logcat -s LocalSendServer PeerClient Discovery TransferManager WebShareServer WebReceiveServer AppContainer IdentityStore
```

## 架构

### 进程与状态

`UltraSendApp`（Application）在 `onCreate` 中创建 `AppContainer`，并按持久化的 serviceEnabled 决定是否启动；Activity 与前台 Service 都通过 `UltraSendApp.container(context)` 拿到同一个实例。没有 ViewModel、没有导航库：Compose 直接 `collectAsStateWithLifecycle()` 收集 `AppContainer` / `TransferManager` 暴露的 StateFlow。

`AppContainer` 是手工依赖图，也是 UI 的唯一入口：持有懒加载的 identity、SettingsRepository、HistoryRepository、FavoritesRepository、PeerClient、TransferManager、LocalSendServer、DiscoveryService，以及 peers / serverState / pendingShare / webShare / webReceive 等状态流。`start()` / `stop()` 可重复调用；在 targetSdk 37 的 Android 17 上缺少 `ACCESS_LOCAL_NETWORK` 时，`start()` 只记录意图并推迟监听器启动，由 `MainActivity` 申请权限后回调 `onLocalNetworkPermissionResult` 完成。`UltraSendService` 只是 specialUse 前台保活服务，不承载业务逻辑；Activity 在 `onResume` 停掉它、在 `onStop` 且 serviceEnabled 时再启动，避免前台时出现多余通知。

### core/：协议与网络

- `Protocol.kt`：`PROTOCOL_VERSION = "2.2"`、默认端口 53317、组播地址、全部 DTO 与 `LsJson`（ignoreUnknownKeys、encodeDefaults、explicitNulls=false、isLenient=true）。改线上格式只改这里。
- `Identity.kt` / `Tls.kt`：持久化的 RSA-2048 自签名身份（`filesDir/identity/{cert.der,key.pk8}`），fingerprint 为证书 DER 的 SHA-256 大写十六进制。服务端强制客户端证书（mutual TLS）；客户端接受自签名证书，但按已发现的 fingerprint 固定（pin），并关闭 hostname 校验（对端是 IP）。register / prepare-upload 中声明的 fingerprint 必须与 TLS 客户端证书一致；判断“对方是谁”要用 TLS 证书（`senderFingerprint`），不要只看 `info.fingerprint`。
- `LocalSendServer.kt`：手写 HTTP/1.1 over TLS 服务器，只实现 `register`、`info`（含 v1 `info` 探测）、`prepare-upload`、`upload`、`cancel`；`show` 只是 200 占位。路径前缀 `/api/localsend/v2/`。同一时间只允许一个 pending/active 接收会话（忙时 409）；PIN 通过 `prepare-upload?pin=` 校验，按来源 IP 记录失败（20 次/10 分钟，超过返回 429）。上传按 Content-Length/chunked 流式写入，校验大小与可选 SHA-256，失败即丢弃并通知 Delegate；响应一律 `Connection: close`。HTTPS 端口从 53317 起尝试 20 个。`LocalSendServer.Delegate` 是网络层与应用逻辑的分界，由 `TransferManager` 实现。
- `PeerClient.kt`：OkHttp 客户端，按目标 fingerprint 缓存 OkHttpClient（LRU 16，另有一个明文 client）；`prepare-upload` 状态码映射为 `PrepareResult`（401=PIN、429/409=忙、403=拒绝）。上传直接从 ContentResolver 流式发送并回报进度；协程取消会 cancel 对应 HTTP call。手动添加设备先试 HTTPS 再回退 HTTP；`network_security_config.xml` 只放行 localhost 明文，LAN 上的 HTTP 回退受平台明文策略限制。
- `DiscoveryService.kt`：并行 UDP 组播 `224.0.0.167:53317` 与 LocalSend 的 IPv6 扩展 `ff12::fd3a:e420`，每 30 秒广播；听到他人广播后回调对方 `/register` 完成发现并取得证书 fingerprint；按来源 IP 去抖 2 秒（避免伪造 fingerprint 压制真实节点）；需要 WifiManager multicast lock。手动按 IP/IPv6 添加走同一 register 流程。AppContainer 在 peer 40 秒未再出现后清理，并按 global IPv6 > IPv4 > link-local IPv6 排序多地址 peer。
- `core/http/MiniHttp.kt` + `WebServerCommon.kt`：两个浏览器服务器的共用 HTTP 解析/响应、HTML 模板、MIME/文件名清理、按 IP 限流（60 请求/分钟）与连接并发控制。
- `WebShareServer.kt`：给浏览器下载文件的明文 HTTP 服务（53318 起尝试 30 个端口）。6 位配对码、应用内批准、QR 预授权链接、cookie 授权、10 分钟 TTL；每次分享新建实例，stop 后不可复用。它是自定义页面，不是 LocalSend 的 web-send 协议。
- `WebReceiveServer.kt`：浏览器向手机上传的明文 HTTP 服务（53360 起尝试 20 个端口）。PIN 或应用内批准、拖拽上传、按浏览器的已收文件列表、10 分钟 TTL（有活跃上传时延后）；上传走 `TransferManager` 的普通接收路径，落到同一 Downloads/UltraSend。每次接收会话新建实例。

### data/：传输状态机

- `TransferManager` 实现 `LocalSendServer.Delegate`，维护 `TransferSession` 列表（方向、状态、每文件进度、速度）。接收请求通过 `CompletableDeferred` 桥接 UI/通知；开启“快速保存”或（收藏设备 + 自动接受收藏）且未设 PIN 时直接接受。PIN 只在内存中、按接收会话轮换；发送侧遇 401 时弹窗重试（最多 3 次）。接收文件落到 `Download/UltraSend`：Android 10+ 用 MediaStore（完成前 `IS_PENDING=1`），更早版本写应用外部目录并经 FileProvider 分享；失败会删除半成品。浏览器上传也走这里的接收状态机。
- `SettingsRepository`：SharedPreferences + StateFlow（alias、quickSave、PIN、autoAcceptBrowser、autoAcceptFavorites、language、themeMode、oled、deviceType/deviceModel、serviceEnabled）。PIN 不落盘，`refreshPin()` 在接收会话结束时轮换。
- `FavoritesRepository`：按 fingerprint 收藏设备（SharedPreferences）。
- `HistoryRepository`：`filesDir/history.json`，最多 200 条；`ensureLoaded()` 懒加载（History 屏幕或 AppFunctions 调用时），写入原子替换。
- `IncomingNotifier` / `TransferNotifier` / `TransferLiveUpdate` / `TransferActionReceiver`：API 36+ 且系统支持 promoted ongoing 时，`TransferLiveUpdate` 用一条置顶通知串起“待机→传入请求→进度→完成”；否则使用分开的 IncomingNotifier / TransferNotifier。UI 在前台时普通通知保持静默。通知按钮通过 `TransferActionReceiver` 直接调用 `AppContainer`。

### AppFunctions

`appfunctions/UltraSendAppFunctionService.kt` 用 `@AppFunctionServiceEntryPoint` / `@AppFunctionDeclaration` + KSP 生成平台 AppFunctionService。manifest 里的 `.appfunctions.UltraSendAppFunctionService` 与 `app_functions_schema.xsd`、`ultrasend_app_function_service.xml` 都是生成物，改注解、类名或 `app_metadata.xml` 时要同步检查。它向端侧 AI 暴露 getDeviceInfo / listNearbyDevices / getRecentTransfers / sendFileToPeer / sendFilesToPeer / setDeviceName / openApp；要求 API 36+，发送时需要接收服务已启动且调用方已授予 content:// 读权限。

### ui/

`MainActivity` 处理 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`，把 URI 放入 `container.pendingShare`，UI 随即弹出目标设备选择面板；同时负责 Android 17 本地网络权限、通知权限、edge-to-edge、语言（`AppLocale.wrap`）与锁屏全屏传入通知标志。`ui/UltraSendRoot.kt` 是唯一根：收集全局状态、用私有 `Screen` 枚举 + 布尔状态在 Home/Settings/History 间切换（`AnimatedContent` 过渡，无导航库），并挂载各类 Dialog/BottomSheet。具体屏幕拆在 `HomeScreen.kt`、`SettingsScreen.kt`、`HistoryScreen.kt`、`PeerSheet.kt`、`TransferDialogs.kt`、`WebShareScreen.kt`、`WebReceive.kt`；`ui/theme/Theme.kt` 提供动态取色、OLED 与 expressive 形状/字体/动效。

## 修改时注意

- 每个组件各自持有 SupervisorJob + CoroutineScope。`AppContainer`、`LocalSendServer`、`DiscoveryService` 支持 stop 后再 start；`WebShareServer` / `WebReceiveServer` 在 stop 时取消整个 scope，是一次性实例——每次分享/接收新建。`TransferManager` 长期存活，没有 close。
- 接收端状态机假设“同时只有一个会话”；若要并发接收，需要重写 `LocalSendServer` 的 pending/active 逻辑与清理循环。
- 协议兼容以 `../localsend-1.19.0` 为准。v2.2 之外尚未实现：prepare-download/download（LocalSend 的 web-send）、文本消息、WebRTC、断点续传；`show` 仅是占位 200。收藏设备、传输历史、浏览器互传、IPv6 发现/连接、设备详情与指纹验证已经实现，不要按旧文档当成缺失功能。
- 所有用户可见文案必须同时加到 `res/values/strings.xml` 与 `res/values-zh-rCN/strings.xml`，且只维护这两种语言。UI 规范以 `STYLE.md` 为准：不要渐变、不要写死颜色/字号/圆角/时长、不要新增语言目录。
- 构建会改 `version.properties`；提交前确认是否要提交这次版本号变更。
