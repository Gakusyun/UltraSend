# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目目标

用 Kotlin + Jetpack Compose + Material 3 Expressive 实现的 LocalSend 兼容 Android 客户端（UltraSend），实现协议 v2.2。`../localsend` 是 LocalSend 官方仓库（Flutter + Rust），协议行为有疑问时以它为准；其 `AGENTS.md` 记录了 TLS、multicast、web-send 的语义。

包名 `com.chikika.ultrasend`；minSdk 26，compile/targetSdk 35，buildTools 固定 35.0.0。

## 构建

环境：JDK 21（`/usr/lib/jvm/java-21-openjdk`）、Android SDK（`local.properties` 中 `sdk.dir=/opt/android-sdk`）。wrapper 固定 Gradle 8.9 + AGP 8.7.3，统一用 `./gradlew`，不要依赖系统 Gradle 版本。

```bash
./gradlew :app:assembleDebug      # -> app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease    # 需要仓库根目录的 keystore.properties
./gradlew :app:lintDebug
```

依赖下载优先走 `settings.gradle.kts` 里配置的阿里云/腾讯镜像；失败时改用代理：

```bash
export http_proxy=http://192.168.4.1:7890 https_proxy=http://192.168.4.1:7890
./gradlew :app:assembleDebug
```

签名：`keystore.properties`（已 gitignore）驱动 release 签名。存在该文件时 **debug 构建也复用 release 签名**，这是有意的——debug/release 可以互相覆盖安装。不要提交 keystore 或 `keystore.properties`；keystore 丢失后已安装的应用将永远无法升级。

版本注意：Compose 由 BOM 管理，但 `androidx.compose.material3` 被单独钉在 `material3Expressive = 1.5.0-alpha10`，UI 使用了 Material 3 Expressive 实验 API（`MaterialExpressiveTheme`、`FloatingActionButtonMenu`、`LoadingIndicator` 等），改动时保留相应 `@OptIn`。release 开启 R8 + 资源压缩，ProGuard 保留 kotlinx.serialization 与 BouncyCastle 相关类。

## 测试与真机调试

目前没有测试源码（`app/src/test`、`app/src/androidTest` 均不存在）。添加后使用：

```bash
./gradlew :app:testDebugUnitTest --tests "<完全限定类名>"
./gradlew :app:connectedDebugAndroidTest
```

本机 adb 连接了一台实体机，可直接调试：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.chikika.ultrasend/.MainActivity
adb logcat -s LocalSendServer PeerClient Discovery TransferManager WebShareServer IdentityStore
```

## 架构

### 进程与状态

`UltraSendApp`（Application）在 `onCreate` 中创建并启动 `AppContainer`；Activity 与前台 Service 都通过 `UltraSendApp.container(context)` 拿到同一个实例。没有 ViewModel、没有导航库：Compose 直接 `collectAsStateWithLifecycle()` 收集 `AppContainer` / `TransferManager` 暴露的 StateFlow。

`AppContainer` 是手工依赖图，也是 UI 的唯一入口：持有 identity、settings、PeerClient、TransferManager、LocalSendServer、DiscoveryService，以及 peers / serverState / pendingShare / webShare / webSharePending 等状态流。`UltraSendService` 只是保活前台服务，不承载业务逻辑。

### core/：协议与网络

- `Protocol.kt`：`PROTOCOL_VERSION = "2.2"`、默认端口 53317、组播地址、全部 DTO 与 `LsJson`（ignoreUnknownKeys、encodeDefaults、explicitNulls=false）。
- `Identity.kt` / `Tls.kt`：持久化的 RSA-2048 自签名身份（`filesDir/identity`），fingerprint 为证书 DER 的 SHA-256 大写十六进制。服务端强制客户端证书（mutual TLS）；客户端接受自签名证书，但按已发现的 fingerprint 固定（pin），并关闭 hostname 校验。register / prepare-upload 中声明的 fingerprint 必须与 TLS 客户端证书一致。
- `LocalSendServer.kt`：手写 HTTP/1.1 over TLS 服务器，仅实现 `register`、`info`（含 v1 `info` 探测）、`prepare-upload`、`upload`、`cancel`、`show`，路径前缀 `/api/localsend/v2/`。同一时间只允许一个 pending/active 接收会话（忙时返回 409）；PIN 通过 `prepare-upload?pin=` 校验；上传按 Content-Length/chunked 流式写入目标，校验大小与 SHA-256，失败即丢弃；响应一律 `Connection: close`。`LocalSendServer.Delegate` 是网络层与应用逻辑的分界。HTTPS 端口从 53317 起尝试 20 个。
- `DiscoveryService.kt`：UDP 组播 224.0.0.167:53317，每 30 秒广播；听到他人广播后回调对方 `/register` 完成发现并取得证书 fingerprint；按 fingerprint 去抖 2 秒；需要 WifiManager multicast lock。手动按 IP 添加走同一 register 流程。peer 在 5 分钟未出现后被清理。
- `PeerClient.kt`：OkHttp 客户端，按目标 fingerprint 缓存 OkHttpClient；`prepare-upload` 状态码映射为 `PrepareResult`（401/429=PIN、403=拒绝、409=忙）；上传直接从 ContentResolver 流式发送并回报进度；协程取消会 cancel 对应 HTTP call。HTTP 回退与 web share 依赖 manifest 的 `usesCleartextTraffic`。
- `WebShareServer.kt`：给浏览器的明文 HTTP 分享（53318 起），通过 6 位码或应用内批准换取 cookie 授权；QR 码由 UI 中的 ZXing 生成。它与 LocalSend 接收是两条独立链路。

### data/：传输状态机

- `TransferManager` 实现 `LocalSendServer.Delegate`，维护 `TransferSession` 列表（方向、状态、每文件进度）。接收请求通过 `CompletableDeferred` 桥接 UI/通知；开启“自动保存”且未设 PIN 时直接接受。发送侧遇 PIN 时弹窗重试（最多 3 次）。接收文件落到 `Download/UltraSend`：Android 10+ 用 MediaStore（完成前 `IS_PENDING=1`），更早版本写应用外部目录并经 FileProvider 分享；失败会删除半成品。
- `SettingsRepository`：SharedPreferences + StateFlow（alias、quickSave、pin）。
- `IncomingNotifier` / `TransferActionReceiver`：传入请求通知上的接受/拒绝按钮直接调用 `AppContainer`。

### ui/

`MainActivity` 处理 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`，把 URI 放入 `container.pendingShare`，UI 随即弹出目标设备选择面板。`ui/UltraSendRoot.kt` 承载全部界面（Home、Settings、各类 Dialog/BottomSheet），用布尔状态切换而非导航库；`ui/theme/Theme.kt` 提供动态取色与 expressive 形状/字体。所有用户可见文案在 `res/values/strings.xml` 与 `res/values-zh-rCN/strings.xml` 各有一份，新增文案两处都要加。

## 修改时注意

- 每个组件（AppContainer、LocalSendServer、DiscoveryService、TransferManager、WebShareServer）各自持有 SupervisorJob + CoroutineScope；`stop()` / `close()` 会取消整个 scope，因此它们基本是一次性实例——不要 stop 后重启，需要时新建实例（WebShareServer 每次分享都新建）。
- 接收端状态机假设“同时只有一个会话”；若要并发接收，需要重写 `LocalSendServer` 的 pending/active 逻辑与清理循环。
- 协议兼容以 `../localsend` 为准；v2.2 之外的功能（如 prepare-download/web-send、收藏设备、IPv6 组播）尚未实现。
