<p align="center">
  <img src="./assets/readme/hero.svg" width="100%" alt="三角铁 SimplePodcast — 专为「三角铁」打造的极简开源 Android 播客客户端，支持公开 RSS 订阅、270 期 M4A 播放与 HTTP 206 精确拖动">
</p>

一个只收听「三角铁」（主播：春典）的极简 Android 播客客户端。基于 Kotlin、Jetpack Compose 与 Media3 ExoPlayer 从零实现，无广告、无账号、无推荐流，打开即听。

---

## 实机界面

<p align="center">
  <img src="./assets/readme/screen-list.png" width="31%" alt="主节目列表与底部播放器：单集独立封面、上次听到断点与底栏顶缘可拖动进度条">&nbsp;&nbsp;
  <img src="./assets/readme/screen-player.png" width="31%" alt="全屏播放器竖屏：动态模糊单集背景、精密音频刻度条、-10s/+30s 快进退与倍速定时队列胶囊">&nbsp;&nbsp;
  <img src="./assets/readme/screen-queue.png" width="31%" alt="右侧播放队列抽屉：全部 270 期节目、单集封面与自动定位当前播放集">
</p>

<p align="center">
  <sub>主列表与底栏精密进度条 · 全屏播放器（竖屏） · 右侧 270 期队列抽屉</sub>
</p>

<p align="center">
  <img src="./assets/readme/screen-landscape.png" width="76%" alt="全屏播放器横屏双栏响应式排版：左图右控无需滚动直达全部播控按钮">
</p>

<p align="center">
  <sub>横屏双栏布局：封面与播控左右分栏，主动作无需滚动即可触达</sub>
</p>

---

## 安装与首次使用

APK 属于构建产物，不随仓库提交（`.gitignore` 已忽略 `*.apk`），请先通过以下任一方式获取 `app-debug.apk`（Android 8.0+ / API 26–35）：

- 本机执行 [`build-local.ps1`](./build-local.ps1)，产物生成在项目根目录；
- 打开仓库 **Actions → Build APK**，下载 `SimplePodcast-debug-apk` artifact；
- 或从 [Releases](https://github.com/q309551707-hash/feihouboke/releases/latest) 页面下载 `SimplePodcast-v1.4.apk`。

1. **直接安装**：将 `app-debug.apk` 发送到手机点开安装（需开启「允许安装未知应用」）。
2. **USB 命令行安装**：
   ```powershell
   adb install -r app-debug.apk
   ```
3. **打开即听**：首屏已内置 270 期节目目录，点击任意一期即可播放；debug 签名固定，后续覆盖安装会保留收听断点、倍速与排序偏好。

---

## 核心体验

- **精密进度与手势控制**：底部栏顶缘细线轨与全屏精密刻度条均支持点按与横向拖动，拖动时实时预览目标时间并触发轻触觉反馈；支持底栏上滑打开全屏、全屏跟手下拉收起、队列右滑关闭与系统返回键逐层退回。
- **长播客顺手播控**：提供 `-10s` / `+30s` 片段跳转、`1x / 1.25x / 1.5x / 2x` 倍速记忆、`15 / 30 / 60` 分钟精确睡眠定时，以及「最新在前 / 最早在前」时间排序切换。
- **后台播放与设备联动**：内置 Media3 `MediaSessionService`，支持音频焦点自动让位（来电或语音消息自动暂停）、拔耳机暂停、锁屏与通知栏上下集切换及单集封面展示。
- **单集独立封面与离线兜底**：通过 Coil 加载并缓存每期独立封面与同源动态模糊背景；离线或弱网时自动回退本地封面与内置 `feed_cache.xml` 快照，保证目录随时可读。

---

## 数据链路与播放架构

<p align="center">
  <img src="./assets/readme/architecture.svg" width="100%" alt="SimplePodcast 数据链路与后台播放架构：公开 RSS 与内置快照经 FeedRepository、PodcastViewModel、Media3 PlaybackService 到 Compose 界面与系统锁屏播控">
</p>

| 模块 | 职责说明 |
| --- | --- |
| `FeedRepository` & `RssParser` | 拉取并解析公开 RSS 2.0 / Atom 订阅源，保留毫秒级发布时间与单集封面，支持原子本地缓存与离线兜底 |
| `PodcastViewModel` & `PodcastPreferences` | 统一驱动列表排序、倍速、睡眠定时、1500ms 拖动防回弹保护与本地进度持久化 |
| `PlaybackService` | 托管 `ExoPlayer` 与 `MediaSession`，处理音频焦点、HTTP Range 206 拖动、后台自动存进度及跨界面切集同步 |
| `MainActivity` & `PlayerUi` | Jetpack Compose 暗夜界面实现，覆盖主列表、底栏、竖屏/横屏全屏播放器、队列抽屉及减弱动画适配 |

---

## 内容来源与合规说明

- 本应用仅接入主播公开分发的 RSS 订阅地址：`https://www.ximalaya.com/album/23548094.xml`（实测包含 270 期 `audio/x-m4a` 音频，支持 HTTP Range 206 拖动）。
- **不抓包、不解析平台私有接口、不二次缓存或分发音频文件**，项目仅供个人学习与自用，音频著作权归原主播与版权方所有。

---

<details>
<summary>本机纯命令行编译 APK（无需 Android Studio）</summary>

1. 准备 JDK 17、Android SDK 35（`platforms;android-35`、`build-tools;35.0.0`）与 Gradle 8.9+。
2. 如项目位于含中文字符的路径下，建议先同步到纯英文目录（或使用根目录 [`build-local.ps1`](./build-local.ps1) 脚本）再执行编译：
   ```powershell
   .\build-local.ps1
   ```
3. 手动编译：
   ```powershell
   gradle assembleDebug --no-daemon
   ```
   输出安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。

</details>
