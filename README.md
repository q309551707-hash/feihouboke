# 三角铁 · SimplePodcast

一个只收听「三角铁」（主播：春典）的极简 Android 播客 App。参考 AntennaPod 的核心链路从零实现，**不 fork、不背 GPL-3.0 义务**，无广告、无账号、无推荐流。

当前版本：**v1.3（versionCode 4）**。APK 属于构建产物，**不提交到仓库**（避免占用仓库空间、污染提交历史），请通过 `build-local.ps1` 本机构建，或从 GitHub Actions 的构建产物 / Releases 获取。

---

## 1. 背景与合规路径

- 「公开能听」≠「版权公开」。喜马拉雅节目音频著作权归主播/版权方，自有 App 抓取、二次分发或提供收听服务存在侵害信息网络传播权与不正当竞争风险（如喜马拉雅诉深圳易听教育案）。
- 本 App 走的是**公开 RSS 订阅源**路径：`https://www.ximalaya.com/album/23548094.xml`，即 AntennaPod 等通用播客客户端搜到的同一条开放分发源，**不解析喜马拉雅私有接口、不缓存音频文件**。
- 内容为第三方所有，本项目仅供个人学习与自用，请勿二次分发节目内容或用于商业用途。

## 2. 技术栈与结构

| 项 | 选型 |
|---|---|
| 语言 / UI | Kotlin + Jetpack Compose (Material3) |
| 播放 | Media3 ExoPlayer + `MediaSessionService`（后台播放、锁屏/通知栏控制、Range 断点续播） |
| 网络 / 解析 | OkHttp + 原生 `XmlPullParser`（RSS 2.0 / Atom） |
| 图片 | Coil（网络封面）、本地 `res/raw/cover.jpeg` |
| 最低版本 | minSdk 26 / targetSdk 35 / compileSdk 35 / JDK 17 |

```
app/src/main/java/com/example/simplepodcast/
├── Model.kt            # PodcastFeed / Episode 数据模型
├── RssParser.kt        # RSS/Atom 解析：CDATA、HTML 简介转纯文本、itunes:* 字段、时长
├── FeedRepository.kt   # 拉取 RSS + 本地缓存 + res/raw/feed_cache.xml 离线兜底
├── PlaybackService.kt  # MediaSessionService 后台播放与通知栏
├── PodcastViewModel.kt # 播放控制、排序、倍速、进度持久化、切集、队列
└── MainActivity.kt     # 节目列表、排序切换、迷你播放器、全屏播放页、右侧队列抽屉
```

## 3. 真实 RSS 校验结论

- 共 **270 期**，每期均带 `audio/x-m4a` enclosure。
- 音频链接支持 **HTTP Range**（实测返回 206），进度拖动与断点续播可用。
- 专辑封面 `itunes:image` 返回 200；已下载并生成 5 档密度桌面图标 + 800×800 内置封面。
- 该 feed 的标题/简介大量使用 **CDATA**，解析器需累积 TEXT 事件并跳过嵌套标签（已在 `RssParser.kt` 处理）。

## 4. 功能演进

| 版本 | 内容 |
|---|---|
| v1.0 | 预置 RSS、打开即听、列表、后台播放、断点续播、倍速、睡眠定时、离线 RSS 快照 |
| v1.1 | 对齐 `music.poche.pink` 纯黑配色（`#070709` / `#0B0B0F` / `#F4F4F6` / `#DA5597`）；按日期正序/倒序切换并持久化 |
| v1.2 | 专辑图生成 App 图标；点单集进入全屏播放页（模糊封面铺底、细进度条、倍速 / 上一集 / 播放暂停 / 下一集 四键） |
| v1.3 | 修复进度条拖动被刷新覆盖的问题（拖动锁 + RSS 时长兜底）；播放页五键对齐，新增右侧队列抽屉，列全部 270 期、显示上次听到位置、点选从该位置续播 |

## 5. 本机纯命令行出包（不装 Android Studio）

工具链统一放在 `D:\AndroidDev\`（可改，脚本支持 `ANDROID_DEV_ROOT`）：

1. **JDK 17**：Temurin 17，`api.adoptium.net/.../17/ga/windows/x64/jdk/hotspot/normal/eclipse`，解压为 `%DEV%\jdk-17`
2. **Android 命令行工具（经典版）**：`commandlinetools-win-13114758_latest.zip`（新版 `17093898` 改用 `android.exe sdk install` 语法，与 `sdkmanager` 不兼容），解压为 `%DEV%\cmdline-classic\cmdline-tools`
3. **SDK 组件**：
   ```powershell
   "y" * 30 | & "$DEV\cmdline-classic\cmdline-tools\bin\sdkmanager.bat" `
     --sdk_root="$DEV\sdk" "platforms;android-35" "build-tools;35.0.0"
   ```
4. **Gradle 8.9**：`services.gradle.org/distributions/gradle-8.9-bin.zip`，解压为 `%DEV%\gradle-x\gradle-8.9`
5. **构建**：`.\build-local.ps1`（自动清代理变量、同步到纯英文目录、执行 `assembleDebug`、把 APK 复制到仓库根目录）

> **中文路径坑**：即使设置了 `android.overridePathCheck=true`，Kotlin 编译器仍会把含中文的项目路径转成 Unicode 转义导致找不到源文件。因此脚本会先把源码同步到纯英文路径 `%DEV%\SimplePodcast` 再编译，仓库里的源码保持不变。

下载时建议清空 `HTTP_PROXY/HTTPS_PROXY`（系统走 TUN 全局网卡时尤其明显），脚本已内置该处理。

## 6. GitHub Actions 云端出包

`.github/workflows/build-apk.yml`：push 到 `main` 或手动触发 `workflow_dispatch`，使用 JDK 17 + Gradle 8.9 + Android SDK 35 编译并上传 `SimplePodcast-debug-apk` artifact。

## 7. 安装到手机

先通过以下任一方式获取 `app-debug.apk`（仓库已用 `.gitignore` 忽略 `*.apk`，不再跟踪）：

- 本机执行 `.\build-local.ps1`，产物生成在项目根目录；
- 打开仓库 **Actions → Build APK**，下载 `SimplePodcast-debug-apk` artifact；
- 或从 **Releases** 页面下载。

安装方式：

- 直接把 `app-debug.apk` 传到手机点开安装（需允许「安装未知应用」）；
- 或开启 USB 调试后执行：
  ```powershell
  D:\AndroidDev\sdk\platform-tools\adb.exe install app-debug.apk
  ```
- debug 签名固定，可直接覆盖升级，播放进度与排序偏好保存在 SharedPreferences 中不会丢失（卸载会清除）。
