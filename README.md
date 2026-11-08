<!--suppress ALL -->

<h1 align="center">Halcyon</h1>

<p align="center">
  <b>一款贴近 MIUI / HyperOS 体验的 Android 音乐播放器</b>
</p>

<p align="center">
  <a href="https://github.com/Kifranei/Halcyon/releases"><img src="https://img.shields.io/github/v/release/Kifranei/Halcyon?style=flat&color=6750A4" alt="Version"></a>
  <a href="https://github.com/Kifranei/Halcyon/releases"><img src="https://img.shields.io/github/downloads/Kifranei/Halcyon/total?style=flat&color=orange" alt="Downloads"></a>
  <a href="https://github.com/Kifranei/Halcyon/commits"><img src="https://img.shields.io/github/last-commit/Kifranei/Halcyon?style=flat" alt="Last Commit"></a>
  <a href="README_en.md"><img src="https://img.shields.io/badge/Document-English-blue.svg" alt="EN"></a>
</p>

<p align="center">
  <a href="https://qm.qq.com/q/6MHSXRrjTq"><img src="https://img.shields.io/badge/QQ交流群-0084FF?style=flat&logo=qq&logoColor=white" alt="QQ Group"></a>
  <a href="https://t.me/HalcyonPlayer"><img src="https://img.shields.io/badge/Telegram-0084FF?style=flat&logo=telegram&logoColor=white" alt="Telegram"></a>
</p>

<p align="center">
  <b>本地音乐 · 在线曲库 · 动态播放页 · 逐字歌词 · 桌面歌词 · 状态栏歌词 · 多语言界面</b>
</p>

---

## ✨ 项目简介

**Halcyon** 是一款基于 **Jetpack Compose、Miuix 和 AndroidX Media3** 构建的 Android 本地音乐播放器。

核心是本地音乐和歌词：MIUI / HyperOS 风格界面、逐字歌词、桌面歌词、状态栏歌词、动态封面、应用内均衡器、Monet 取色、在线歌词匹配、WebDAV / Navidrome / Emby 远程曲库、在线音乐账号和音源插件、Last.fm 听歌历史、曲库统计、完整备份，以及可深度定制的播放页。

---

## 🚀 功能特性

### ☁️ 在线音乐账号

- 设置里可登录在线音乐账号：收藏歌曲作为音乐库，账号歌单进歌单页，听歌记录并入最近播放。
- 播放音质、下载音质可选；已播歌曲走缓存不再重复下载（可在维护中清）；下载到本地会自动写入标签、歌词、封面、翻译 / 音译。
- 在线 MV 播放与画质切换、评论区浏览 / 点赞 / 回复；艺术家图片、简介、专辑介绍在线获取。
- 账号凭据用 Android Keystore 加密，不进备份；能播什么取决于账号权限和地区。

### 🎵 音乐库与歌单

- 本地媒体库和自定义文件夹扫描，按专辑、艺术家、文件夹、流派、年份、作曲家、作词家浏览；两阶段扫描：Stage 1 浅扫几秒内出歌曲和封面，Stage 2 后台并发补深度标签，支持下拉刷新和文件夹联动重扫。
- 首次扫描可选全标签搜索：开了能搜作曲、作词、注释、别名、自定义标签；关掉则走更快的基础媒体库扫描。
- 曲库来源可在本地、在线账号、Navidrome、OpenSubsonic、Emby、WebDAV 间切换，切换即刷新，不残留上一来源。
- 独立音乐库搜索页：歌曲、专辑、歌手、歌词、重复歌曲、全标签搜索，带搜索历史、批量和范围选择。
- 本地歌单、收藏、五星歌曲、导入 / 导出、桌面快捷方式、拖拽排序。
- 歌单和文件夹歌单可分别按星级 / 红心筛选；音乐库有列表、双列/多列、封面网格布局，双指切换且尽量保持位置，侧边定位条可拖。
- 专辑识别同时看专辑名和专辑艺术家，不同艺术家的同名专辑不会合并。
- 艺术家匹配：自定义本地艺术家文件夹并自动关联图片、视频背景；艺术家分割符号可自定义（`/`、`;`、`&`、`、` 等），合作曲目精确拆分聚合；简介可从 Wikipedia、Last.fm 等多源拉取，图片来源和优先级可选，Cloudflare 验证有交互 Sheet。
- 艺术家封面按自定义资源、独占/合作专辑艺术家、独占/合作歌曲艺术家的优先级匹配；多封面轮播，MP4/MKV/WebM/MOV 视频背景，图片视频都有时优先播视频。
- 专辑详情页有独立介绍页和手动编辑，介绍可在线多源获取；本地专辑优先写同目录 `album.nfo` 的 `<review>`，目录不可写就存应用内。
- 音乐库统计：听歌日历、播放次数/时长排行、格式分布、音质分布。
- 计次所需的播放比例和时长可自定义；统计图表长按条目看对应歌曲。
- Last.fm 授权、完整历史同步、自动 Scrobble，本地 / Last.fm / 合并三种历史视图；记录可逐项删除，Last.fm 缓存可仅本地隐藏；凭据用 Android Keystore 加密、不写进备份。
- 音乐库分析有缓存和扫后预热，大曲库开统计页也快。

### 🖼 播放页与动态封面

- 横屏播放样式可指定，状态栏、导航栏可分别显隐并保留占位，兼顾手机、平板、车机、超宽屏；ColorOS 手势栏下底栏也会抬高。
- 新装默认非沉浸圆角封面播放页；非 1:1 封面按图片实际边界做圆角。
- 动态视频封面按歌曲、专辑或全局 fallback 匹配。
- 自定义艺术家封面文件夹、多封面轮播；长按封面进画廊式全屏预览，左右翻页、底部保存/分享药丸栏、3 列缩略图抽屉。
- 艺术家封面支持本地视频（MP4/MKV/WebM/MOV）做动态背景，图片视频都有时先播视频；预览页视频排首项，可点播/暂停。
- Apple Music 沉浸播放页可切「1:1 沉浸」正方形封面；MV 沉浸歌词模式进入时默认隐藏系统栏。
- 全局自定义壁纸、开屏海报、自定义 Hi-Res 标识、播放页按钮轮廓。
- Beautiful Lyrics 风格动态背景，可用于歌词页、平板横屏播放页、横屏封面页，速度/模糊/亮度可调。
- Compose 歌词页有 Apple Music 风格动态背景、逐词羽化上浮、弹簧换行平滑重排，沉浸歌词与非沉浸播放页之间过渡一致。
- Apple Music 流光速度可调；当前歌曲流光可延伸到首页、音乐库和列表页，与播放页/歌词页共用同一坐标和动画。
- Monet 动态取色，从系统壁纸或歌曲封面生成全局强调色。
- 非沉浸播放页给 Hi-Res / MQ 歌曲显示封面角标。
- 播放页跟手下拉关闭、动态/模糊背景、封面左右滑切歌、横屏队列封面切换；平板横屏在底部播放条和紧凑导航条显示当前歌词；底栏有普通、悬浮、液态玻璃三种样式，圆角和效果参数可改。
- 进度条有流光、波形、分段刻度三种；可视化有流光曲线 / RawS 镜像频谱；音质、音频信息、回放增益、输出设备胶囊分别可配。
- 本地 MV 与在线 MV 并存：本地视频支持 MP4/MKV/WebM/MOV，播放页静音同步、详情页有声播放；在线 MV 入口可选内置播放器或外部打开。
- 信息页打开本地 MV 直接进横屏，支持画中画、辉光进度条、截图分享、半透明可滚动字幕侧栏、可拖动/锁定字幕、KTV 歌词、伴奏测试和 LunaBeat `mv_offsets.json` 偏移。
- 新装默认开 Apple Music 背景流动、按钮轮廓、进度条总时长、同步播放无声 MV；升级用户已存的设置不覆盖。
- 长按播放页封面预览原图，双击缩放、拖动、分享、保存。
- 封面按歌曲解析而不只按专辑——同专辑多封面时，播放页、迷你播放条、更多菜单、媒体通知、锁屏都用当前歌曲的封面和取色。

### 🎤 歌词体验

- 支持 LRC、增强 LRC、ELRC、TTML、AMLL TTML 和 Lyricify 歌词解析。
- 支持逐字 / 逐词歌词、逐行 TTML、翻译、罗马音 / 注音、背景人声、TTML 对唱和 ELRC V1/V2 对唱。
- 歌词页更多菜单的字号、缩放和透视角度等滑动条收进二级「歌词样式」页。
- 支持外置歌词和内嵌歌词读取，可从同名 `.lrc`、`.ttml`、`.elrc` 文件自动匹配。
- 本地歌曲可在线匹配歌词：兼容 **Lyrico Plugin API 5** 插件，zip 合集批量导入 / 删除歌词源，多插件并发检索、匹配度打分、封面辨识预览、独立插件参数持久化；匹配结果可一键写回内嵌标签（`TTMLLYRIC`、`USLT` 等）或外部 `.lrc` / `.ttml`。
- 内置 LunaBeat TTML Hub 歌词源，可搜高精度逐拍 TTML；Lyrico 匹配结果带封面方便辨认。
- 桌面歌词悬浮窗、状态栏歌词、媒体通知歌词、词幕、小米 HyperOS 超级小岛 / 焦点通知歌词、SuperLyricApi 和 Lyric Getter API 集成。
- 状态栏歌词长文本带间隔连续循环。
- 可隐藏歌词里的作词、作曲及简写“词 / 曲”等信息；MV 字幕可独立开关歌词翻译。
- 歌词分享卡片为 Apple Music 贴纸样式加流光磨砂下巴；支持字体导入、系统字体选择器、歌词偏移、点击跳转和副行内容配置。
- 播放页迷你歌词有独立缩放、字号、行距和对齐设置；歌词点击支持逐字定位、连续时间跳转和可关闭的扩散轮廓反馈，非沉浸模式也保留当前词羽化推进。
- 第一句歌词前可按模板显示歌曲名、艺术家、专辑；暂停时可只高亮当前歌词；沉浸模式歌词区可开横滑切歌。
- 内置全屏歌词打轴器：逐行 / 逐词打点、固定底部传输控制、撤销 / 重做、V1 / V2 / V1000 对唱角色、翻译、音译、`x-bg` 背景人声，可内嵌或导出 LRC、ELRC、TTML。

### 🌐 WebDAV、Navidrome、Emby 与在线音源

- WebDAV 远程曲库：连接测试、Digest 认证、远程目录浏览和远程音频播放。
- Navidrome / Subsonic 与 Emby 音乐库入口，和 WebDAV 一致的目录浏览式体验。
- Navidrome / Emby 远程曲库支持分页加载和整库缓存，Navidrome 超过 500 首会继续翻页。
- 可导入自备在线音源插件（应用不内置音源）：在线搜索、在线播放、封面 / 歌词获取、下载到本地。
- 搜索来源按插件声明的平台自动生成；插件管理支持本地文件、链接和插件仓库导入。
- 账号型音源插件（Source Plugin API v1）：JavaScript 脚本在 QuickJS 沙箱运行，支持 Cookie / 扫码 / 免登录三种登录方式。登录后作为完整音乐库来源：收藏与歌单同步、搜索、播放、歌词、最近播放、每日推荐、评论与 MV。模板与酷我、酷狗、QQ音乐、咪咕、汽水参考实现见 `plugins/` 目录（独立仓库 [halcyon-online-plugin](https://github.com/Kifranei/halcyon-online-plugin)）。
- 局域网 Web 音乐服务 Beta：浏览器可浏览、播放和上传音乐。当前版本没有访问密码，请勿在公共网络或端口映射环境开启。

### 🎚 音效、解码、标签与音质

- 内置 10 段参数均衡器，不依赖系统 Equalizer；按设备能力显示低音增强和虚拟化。
- 均衡器有独立总增益，在所有软件音效之后统一增减音量；正增益峰值会提示削波风险。
- 原生 Oboe 音频输出和 USB DAC 独占模式；交叉淡入淡出有恒定响度、线性、平滑和保持原音量曲线。
- 播放页可查看音源、实际播放链、重采样状态和输出设备等实时信息；交叉淡入淡出会提前交接下一首界面，保持暂停切歌语义。
- 本地标签读取走 lyrico-audiotag，支持封面、基础标签、内嵌歌词和多值标签。
- 内置分卡片标签编辑器：基础标签、音轨信息、创作信息、歌词、封面和星级评分。
- 系统解码、FFmpeg 解码和自动解码三种模式，提升 ALAC / AAC / M4A 等格式兼容性。
- ReplayGain、随机队列恢复、音质标签展示和 24-bit / 96 kHz 等规格识别。
- 可读取歌曲内嵌的来源信息标签，跳转对应歌曲、专辑、歌手与 MV 页面；跳转链接可用网页、应用或自定义模板。
- 本地音频工具：格式转换、多音频流导出、CUE 整轨分轨；内置频谱查看器，也可跳转 Aspect Pro、Kaspek 或 Salt Audio Analyzer 等外部频谱应用。
- 投放设备页统一提供系统音频输出、Chromecast 和 DLNA MediaRenderer；DLNA 走应用内局域网媒体服务投放当前歌曲。

### 🎨 界面与扩展

- 基于 Miuix 0.9.5-rc04 的 MIUI / HyperOS 风格界面，1.3.1 继续向 OS4 视觉迁移：悬浮底部导航、紧凑迷你播放条、模糊 / 液态玻璃组件、渐进模糊顶栏、悬浮玻璃圆形按钮、液态玻璃弹窗、中性白色玻璃筛选胶囊。底栏有普通、悬浮、iOS 液态玻璃三种样式；固定页面可左右滑动切换；搜索栏可合并为底栏自定义入口，收缩态迷你播放条可拉满显示歌词；深色系统下启动页保持深色。
- 10 种界面语言（含土耳其语、阿拉伯语和完整 RTL 镜像排版），应用内可切换。全局字体与歌词西文字体内置 Inter Bold，中日韩补缺内置 MiSans Bold。支持字体大小与整体界面缩放、GitHub 更新页、应用日志、完整数据备份 / 恢复和 Prism Music 听歌历史导出；日志导出附带设备属性、`getprop` 和可读的 `build.prop`。
- 备份可包含艺术家 / 专辑置顶等展示设置；WebDAV 会提示较新的云端自动备份，可预设手动与自动恢复时默认导入的分类。
- 可切换应用图标、配置长按桌面图标快捷方式、在首页分类卡片创建快捷方式；紧凑 / 扩展两种桌面播放小组件，显示持久化封面、封面取色模糊背景、实时播放时间和控制按钮，另有防止非 4×6 桌面网格裁切的兼容布局开关。
- 歌曲信息查看、标签编辑、歌词打轴软件跳转、外部标签编辑器适配和通用 AI 歌曲解读。
- 播放页与列表的「更多操作」可分别排序或隐藏；点击媒体通知进播放页、搜索结果入队方式等行为可单独设置。
- MediaSession 自定义命令：通知 / 控制中心可显示收藏和播放模式按钮；蓝牙断开可按设置暂停，连接后可自动播放。

### 🤖 AI 与 MCP

- AI 歌曲解读为通用供应商配置，默认支持 DeepSeek 与 Anthropic 协议，可自定义 Base URL、模型并一键拉取模型列表；曲库听歌助手可按本地曲库、最近播放和听歌统计生成推荐歌单、回答音乐偏好，只读取曲库和播放本地歌曲，不删改文件。
- 首页 AI 播放助手入口默认开启，显示当前实际曲库歌曲数量；可在设置关闭。
- 内置 MCP 服务器（官方 Kotlin SDK + Ktor CIO + Streamable HTTP），Claude Desktop 等 MCP Host 可直接控制播放。
- 开启路径：设置 → MCP 服务器 → 开启；连接地址：`http://<设备IP>:8384/mcp`。
- 当前提供 10 个 tools：`play_song`、`search_music`、`get_now_playing`、`skip_next`、`skip_previous`、`toggle_play_pause`、`toggle_shuffle`、`seek_to`、`get_queue`、`get_library_stats`。
- 当前提供 2 个只读 resources：`halcyon://playback/current`、`halcyon://library/stats`。
- MCP 服务器以 Android Foreground Service 运行；关闭设置开关后会停止监听。

---

## 📱 运行要求

| 项目 | 要求                              |
|:--|:--------------------------------|
| Android 版本 | Android 11 / API 30 或更高版本       |
| Target SDK | Android 17 / API 37             |
| 支持架构 (ABI) | `arm64-v8a`、`armeabi-v7a`、`x86_64`、`x86`、`Universal` |
| 网络 | WebDAV、在线音源和在线歌词需要网络             |
| 视频权限 | Android 13+ 使用动态视频封面时可能需要视频媒体权限 |
| 悬浮窗权限 | 使用桌面歌词时需要                       |
| 通知权限 | Android 13 及以上需要                |

---

## 📦 下载

请从 [Releases](https://github.com/Kifranei/Halcyon/releases) 下载最新版本。

首次使用建议流程：

1. 安装 Halcyon。
2. 授予音乐文件访问权限，并选择扫描模式（媒体库扫描或自定义文件夹扫描）。
3. 扫描完成即可使用；桌面歌词、状态栏歌词等在设置中开启。
4. 远程曲库请自行配置 WebDAV / Navidrome / Emby。
---

## 🖼 动态视频封面

动态视频封面用于播放页封面区域。推荐使用专辑级配置：

```text
Music/
├── 专辑名.mp4
├── 歌曲A.flac
├── 歌曲B.flac
└── 歌曲C.flac
```

或
```text
Music/专辑名文件夹/
├── cover.mp4
├── 歌曲A.flac
├── 歌曲B.flac
└── 歌曲C.flac
```

同一专辑中的所有歌曲可以共用同一个视频，避免为每首歌曲重复存放视频文件。

支持集中管理：

```text
Movies/Halcyon/DynamicCovers/
├── Album/
│   └── Album Name.mp4
├── Song/
│   └── Artist - Title.mp4
└── cover.mp4
```

也支持单文件配置：
```text
Music/歌曲文件名.m4a
Music/歌曲文件名.mp4
```

匹配顺序：歌曲所在文件夹 → DynamicCovers 下的歌曲 / 专辑视频 → 全局 fallback。

---

## 🎬 本地 MV、在线 MV 与字幕偏移

### 推荐方式：独立 MV 文件夹

在「设置 → 外观 → MV 文件夹」选一个或多个只放 MV 的目录，支持：

- 容器格式：`.mp4`、`.mkv`、`.webm`、`.mov`。
- 文件名：`歌手 - 歌名`、`歌手-歌名`、`歌名 - 歌手` 或音频文件名。
- 多歌手歌曲会同时尝试完整艺术家字符串和拆分后的首位艺术家。
- 文件名可以直接使用，也可以追加 `_MV` 或 `-MV`。

示例：

```text
Movies/My Music Videos/
├── Charlie Puth - Attention.mkv
├── Charlie Puth-We Don't Talk Anymore.mp4
├── See You Again - Wiz Khalifa.webm
└── 01 One Call Away-MV.mov
```

### 与歌曲放在一起

为避免把普通动态封面误判成 MV，歌曲同目录和传统 `DynamicCovers` 目录下的 MV 必须带 `_MV` 或 `-MV` 后缀：

```text
Music/Nine Track Mind/
├── 01 One Call Away.flac
├── 01 One Call Away_MV.mkv
├── 02 Dangerously.flac
└── Charlie Puth - Dangerously-MV.mp4
```

匹配优先级：独立 MV 文件夹 → 歌曲同目录 → 传统动态封面目录。普通动态封面仍只用 MP4，MKV MV 不会被当作循环封面。

播放页左侧信息页分别显示：

- **MV 分类 → 本地 MV**：视频缩略图与时长，点击用内置播放器有声播放。
- **在线 MV**：歌曲带在线 MV 信息时显示，可内置播放（支持画质切换）或外部打开。

两者都存在时各自分类同时显示；在线 MV 不替代本地 MV，也不参与播放页静音同步。

### LunaBeat MV 偏移

支持 LunaBeat 的 `mv_offsets.json`，可放在本地 MV 同目录，或从「设置 → 音乐库 → 标签与刮削 → LunaBeat MV 偏移值」导入：

```json
{
  "offsets": {
    "Charlie Puth - Attention.mkv": 1.25,
    "01 One Call Away_MV.mp4": -0.4
  }
}
```

键名是 MV 完整文件名，单位秒；正数让字幕更晚出现，负数提前。导入后同时适用于详情页 MV 和播放页横屏 MV。

> MKV、WebM、MOV 是容器格式，能识别文件不代表设备能解码。常见 8-bit H.264、H.265、VP9 一般可播；H.264 High 10、部分 HEVC Main 10 和 TrueHD 需要硬件解码支持。目前没有 FFmpeg 视频软解回退，不兼容会播放失败。

---

## 🛠 构建

```bash
git clone https://github.com/Kifranei/Halcyon.git
cd Halcyon
./gradlew :app:assembleDebug -PellaAbi=arm64-v8a
```

Windows PowerShell：

```powershell
git clone https://github.com/Kifranei/Halcyon.git
cd Halcyon
.\gradlew.bat :app:assembleDebug -PellaAbi=arm64-v8a
```

Release 构建会优先读取以下环境变量：

```bash
RELEASE_STORE_FILE
RELEASE_STORE_PASSWORD
RELEASE_KEY_ALIAS
RELEASE_KEY_PASSWORD
```

未设置时读取项目根目录的 `release.jks`。没有可用 release keystore 时本地 release 构建会失败；在 CI 或设置 `ALLOW_DEBUG_SIGNED_RELEASE=true` 时改用 debug 签名，方便 Actions 产出可安装包。

日常开发用 `assembleDebug` 验证，`fastRelease` / release 只在发版时用。native 库默认走预编译 `.so`，需要更新 FFmpeg 或 lyrico-audiotag 时手动跑对应脚本。发版后记得同步推 GitHub 和 GitLab。

---

## 🎧 native 库

预编译的 FFmpeg 与 lyrico-audiotag native 库默认位于：

```text
ffmpeg-decoder/src/main/jniLibs/arm64-v8a/libffmpegJNI.so
lyrico-audiotag/src/main/jniLibs/arm64-v8a/liblyrico_taglib.so
```

fresh clone 后恢复 FFmpeg 预编译输入：

```powershell
.\scripts\download_ffmpeg_prebuilt.ps1
```

Windows 上手动更新 FFmpeg native：

```powershell
.\build_ffmpeg.ps1
```

更新 lyrico-audiotag / TagLib native：

```powershell
.\build_lyrico_taglib.ps1
```

`assembleDebug` 默认不重编 native；发版前确认 APK 里有 arm64-v8a `.so`，日常构建不需要拉完整 FFmpeg 源码。

`liblyrico_taglib.so` 是 lyrico-audiotag 的 native 产物，负责本地音频文件的元数据读写。

---

## 👥 致谢

- **BetterLyrics** — 为模糊封面背景和歌词展示提供视觉参考。
- **Beautiful Lyrics** — 为动态背景、全屏歌词与歌词视觉体验提供参考。
- **LySy** — 为内置原生 Kotlin / Compose 歌词打轴页提供交互与时间轴算法参考。
- **Lyrico** — 为外部标签编辑器适配、歌曲标签读取和日志页面交互提供参考。
- **RawS Music** — 为 10 段均衡器、BiQuad 参数均衡、360° 环绕 / 全景音、等响度、动态均衡/齿音抑制、Moog 梯形滤波器与峰值保护提供算法参考与 Kotlin 移植基础。
- **光锥音乐** — 界面设计与功能实现参考。
- 感谢 Halcyon 所使用的 Miuix、Media3、FFmpeg、Lyricon、SuperLyricApi、LyricGetter-API、lyrico-audiotag / Lyrico、TagLib、Coil、OkHttp、Reorderable、LySy、Beautiful Lyrics、RawS Music 以及其它开源项目。

* 以及感谢各位群友积极的测试反馈。Halcyon 的开发与测试过程，也离不开各位群友的支持与鼓励。

---

## 赞助

此项目确实让我感受到个人开发者的艰难。开发不易，且无偿开发4个月了。如果您觉得 Halcyon 对您有帮助，欢迎赞助支持，谢谢。

<img src="./fundingimg/alipay.jpg" alt="支付宝" width="200" />
<img src="./fundingimg/weixin.png" alt="微信赞赏码" width="200" />

---

## 👀 访问统计

<p align="center">
  <img src="https://count.getloli.com/get/@kifranei_halcyon?theme=capoo-2" alt="Visitor Count" />
</p>

---
## 友情推广链接

- [Lyrico](https://github.com/Replica0110/Lyrico)
 强大的歌曲标签编辑工具，同样使用 Miuix 构建，支持匹配歌词、封面、ReplayGain 等。

- [RawS Music](https://github.com/QFDY-GZC/RawS-Music)
  一个支持 USB DAC 独占，且支持EQ、环绕音效等的开源本地播放器，同样使用 Miuix 构建，推荐试试。

- [词幕](https://github.com/tomakino/Lyricon)
  为 Android 提供逐字和对唱显示的状态栏歌词插件。需要启用 Xposed 或 LSPosed 框架。

- [棱镜音乐](https://github.com/Ryderwe/PrismMusic-Release)
由 leguan 开发的本地播放器。播放页面等也非常美观，推荐一试。

- [LunaBeat](https://github.com/2755337087/LunaBeat)
可以在手机上实现歌词打轴，同时也是具有美观的播放和歌词页面的播放器。Halcyon 的歌词打轴界面参考了其设计。

软件更新页右上角可选稳定版或预发布渠道；预发布渠道同时接收后续正式版更新。

反馈问题前请确认是最新版本，并在清除应用数据的干净安装上复现；旧版本覆盖安装不清数据时，残留设置可能引发正常使用中不会出现的问题。
