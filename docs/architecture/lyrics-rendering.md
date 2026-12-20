# 歌词播放与绘制

## 时间来源

`EllaRenderersFactory` 为每个播放器创建独立的 `AudioClockProbe`。`ClockAudioSink` 包装 AudioTrack 与 Oboe，记录有效音频位置读取的单调时刻、序号和刷新代数，不把音频输出位置当作歌曲位置。预播播放器的记录不会覆盖当前播放器。

`ServicePlaybackClock` 在播放器的 application looper 上读取媒体位置，前后检查探针序号，最多重读两次。位置或状态改变时更新锚点，并通过 `LyricClockBus` 将快照推送给同进程消费者（播放页、桌面歌词与服务内消费者）；播放器状态事件主动发布，播放期间按需驱动，没有歌词消费者时不保留采样定时器。

`PlaybackClockSnapshot` 区分播放实例、连续播放段和跳转请求。`PlaybackClock` 根据单调时间和倍速外推，连续播放的校正速率限制为播放速度的 10%，不会因为普通晚到采样而倒扫。外推上限为 350 ms；暂停、缓冲和过期采样停止外推。真实跳转与循环通过播放段变化定位。

应用内跳转命令携带实例、请求序号和目标，服务检查调用方并去重。画面先定位到目标，再等待定位或推进确认。发送队列和画面等待分别管理；600 ms 后读取实际状态，缓冲时继续等待。音频 sink 刷新代数用于排除跳转前尚在返回的输出采样。远端投屏使用远端播放器位置。

## 歌词版本与来源

源文档由读取、编辑和导出层维护。`expandedTimingBounds` 只向外扩展已有父端点，不补缺失端点。Ruby 归正文词；定时副轨归所属人声。背景与主唱的来源关联不产生时间包含。全曲 TTML 容器单独遍历所有人声计算范围。

`projectDocumentToVocals` 以单通道直接把 `LyricDocument` 投影为独立的单人声 `LyricLine` 列表和 `LyricGroup` 关系表，保留 `id`、`groupId`、`role`（`PRIMARY` / `BACKGROUND` / `OPENING_METADATA`）、歌手信息、`parts`（`TimedTextPart`）、`pronunciationTrack` / `translationTrack`（`SelectedCompanionTrack`）以及原始可空端点。原 ID 重复时，坐标 ID 仍唯一。文件偏移在基础投影应用；手机用户偏移、黑名单与片头信息在 `preparePlaybackLyrics` 播放准备层应用。显示估算不回写源文档。

`PlaybackLyricCoordinator` 统一管理歌词加载、设置变更重算与 `PlaybackLyricStore` 发布，发布结果带有播放实例、歌曲身份和版本号。服务可在没有播放页时独立加载歌词；ViewModel 可发布编辑和设置后的版本。较早的异步结果不能覆盖换歌或更新后的内容。桌面歌词直接订阅同一份准备结果，不通过 Intent 序列化音节。

## 人声和窗口

`LyricTimeline` 把演唱、提前入场和保亮的起止编成事件表。区间左闭右开，同刻先结束再开始。绝对位置查询只做二分，返回演唱集合、视觉集合、保亮集合、内容焦点和间奏状态。主唱优先，同角色取最近起唱者，同刻取稳定顺序靠后的行。空档保持最后的实际焦点。

`LyricDisplayResolver` 统一解析每个分组的可见主唱、关联伴唱、翻译、音译与 Ruby 展示状态，按 `GroupBackgroundMode` 区分单个可展开伴唱、多伴唱独立行与独立伴唱行。窗口单独选择滚动目标：各活动行已经同屏时保留位置，否则求可见滚动范围的交集，放不下时优先当前主唱。间奏按实际时间区间的并集计算，与显示顺序分开。

## 排版与扫光

`LyricLayoutEngine` 为主唱与伴唱生成统一的 `VocalLayoutPlan` 与 `VocalSweepPlan`，供全屏播放页（`AppleMusicKaraokeText`）与桌面歌词（`DesktopLyricService`）复用；公共排版、字体与描边样式集中在 `LyricRenderStyle`。文字使用实际字体塑形结果测量。断行比较行数、末行孤字和宽度均衡，保留硬换行、英文词和标点约束；候选过多时使用贪心并平衡末两行。正文基线和字形位置由测量结果保留，点击跳转与绘制使用相同位置。

`SweepTrack` 根据字素范围、字形宽度和方向生成片段。正文、Ruby、音译分别使用自己的真实时间；跨行按阅读距离分配时间。缺时片段保持静态，可靠的同轨片段仍可扫光。音译默认独立成行，逐词对齐只在整个人声可可靠绑定时启用。

播放进度在绘制阶段读取，字号和宽度变化才重新测量。Debug 构建的 `LyricClock` 日志对照服务与控制器时间；`LyricRenderMetrics` 记录测量、轨迹、重组、帧间隔和快照发布次数。

## Web

`/api/lyrics/{id}` 保留 v1（向后兼容单伴唱折叠与独立伴唱字段）。`?v=2` 返回版本化独立人声，包含文件偏移，排除手机用户偏移和片头模板。来源端点可空，估算的播放结束有单独标记。浏览器读取自己的 `audio.currentTime`，通过 `ActiveVocalSweepScheduler` 只对当前活动人声调度扫光更新，独立测量和查询事件表；本地 CSS 与 ES module 不依赖外部 CDN。
