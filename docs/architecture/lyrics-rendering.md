# 歌词播放与绘制

## 时间来源

`EllaRenderersFactory` 为每个播放器创建独立的 `AudioClockProbe`。`ClockAudioSink` 包装 AudioTrack 与 Oboe，记录有效音频位置读取的单调时刻、序号和刷新代数，不把音频输出位置当作歌曲位置。预播播放器的记录不会覆盖当前播放器。

`ServicePlaybackClock` 在播放器的 application looper 上读取媒体位置，前后检查探针序号，最多重读两次。位置或状态改变时更新锚点，并通过 `LyricClockBus` 将快照推送给同进程消费者（播放页、桌面歌词与服务内消费者）；播放器状态事件主动发布，播放期间按需驱动，没有歌词消费者时不保留采样定时器。

`PlaybackClockSnapshot` 区分播放实例、连续播放段和跳转请求。`PlaybackClock` 根据单调时间和倍速外推，连续播放的校正速率限制为播放速度的 10%，不会因为普通晚到采样而倒扫。外推上限为 350 ms；暂停、缓冲和过期采样停止外推。真实跳转与循环通过播放段变化定位。

应用内跳转命令携带实例、请求序号和目标，服务检查调用方并去重。画面在调用 `player.seekTo` 前先发布 `PENDING` 受理态且不把跳转前的旧位置喂入确认状态，`PENDING` 内部按“等落位 → 等推进”两阶段推进：有探针路径（本地 ExoPlayer）依赖 `ClockAudioSink` flush/重建或目标窗口内的 `DISCONTINUITY_REASON_SEEK` 事件确认落位，再等位置递增且探针序号前进后结算；无探针路径（远端/异步播放器）按最新 `seekTarget` 的目标窗口白名单判定落位，未落入最新目标窗口前的旧位置与先前请求的迟到读数一律忽略，落位后再看到目标窗口内的推进即进入 `SETTLED`。暂停态落位、重复目标（`allowStationary`）、曲尾/`STATE_ENDED` 和 600 ms 超时兜底保持可用。发送队列和画面等待分别管理；600 ms 后读取实际状态，缓冲时继续等待。远端投屏使用远端播放器位置。

## 歌词版本与来源

源文档由读取、编辑和导出层维护。`expandedTimingBounds` 只向外扩展已有父端点，不补缺失端点。Ruby 归正文词；定时副轨归所属人声。背景与主唱的来源关联不产生时间包含。全曲 TTML 容器单独遍历所有人声计算范围。

`projectDocumentToVocals` 以单通道直接把 `LyricDocument` 投影为独立的单人声 `LyricLine` 列表和 `LyricGroup` 关系表，保留 `id`、`groupId`、`role`（`PRIMARY` / `BACKGROUND` / `OPENING_METADATA`）、歌手信息、`parts`（`TimedTextPart`）、`pronunciationTrack` / `translationTrack`（`SelectedCompanionTrack`）以及原始可空端点（行级与词级 `sourceStartMs` / `sourceEndMs` 均保持原始可空，不把估算值写回来源字段）。TTML 读取时先保留 `x-bg` 自身显式 `begin`/`end`，待确定段落是否纯伴唱（`primary == null`）后再逐端补齐：纯伴唱段缺失的起点/终点优先继承 `<p>` 的 `begin`/`end`，仍缺失时再回退子词起止；含主唱段保持只用 `x-bg` 自身或子词时间，不继承 `<p>`。投影阶段将来源起点（`sourceStartMs`）与播放起点分开计算，混合段里既无自身起点也无子项起点的伴唱保持 `sourceStartMs = null`，播放估时仍回退段起点。行级播放结束时间由 `VocalLineProjection.withVocalPlaybackIntervals` 统一按四步推导：优先采用覆盖已知真实端点的显式行尾；否则若末词有真实结束时间则取全部真实子端点的最大值；否则主唱回退到下一条更晚主唱起点或歌曲时长（未知时长暂用 4000 ms），伴唱回退到所属主唱有效结束时间、下一条更晚人声起点或歌曲时长。行尾确定后再为缺尾词段补齐播放结束时间，下游时间线、间奏、交叉淡入淡出和外部桥接直接消费该结束时间，不再各自二次猜测。文件偏移在基础投影应用；手机用户偏移、黑名单与片头信息在 `preparePlaybackLyrics` 播放准备层应用。

`PlaybackLyricCoordinator` 统一管理歌词加载、设置变更重算与 `PlaybackLyricStore` 发布，发布结果带有播放实例、歌曲身份和版本号。`PlaybackService` 通过 `collectServicePlaybackLyrics` 将歌词准备拆分为两阶段：阶段 1 在播放实例、歌曲身份、歌词源模式、来源优先级、`ignoreLyricHeaderTags`、当前曲目的格式覆盖或显式重载变化时重新选源并解析（过滤后当前候选为空时可自动回退到次优可用源）；阶段 2 仅响应偏移、黑名单、隐藏额外信息、片头模板与播放器实际时长变化，在内存中重算投影而不重复读盘。服务在线时，`PlayerViewModel` 通过 `combine(currentSong, PlaybackLyricStore.state)` 按歌名身份键消费单一真相，来源模式切换仅在存在覆盖时清除覆盖并由服务响应设置变化单次加载；离线回退、显式刷新和外部编辑后刷新保留 `ForceReload`。桌面歌词直接订阅同一份准备结果，不通过 Intent 序列化音节。

## 人声和窗口

`LyricTimeline` 把演唱、提前入场和保亮的起止编成事件表，并通过可插拔的 `LineHoldPolicy`（默认 `DefaultCrossGroupHoldPolicy(800ms)`）控制唱完后的保亮时长，`LyricTimelines` 缓存键包含策略与提前量。区间左闭右开，同刻先结束再开始。绝对位置查询只做二分，返回演唱集合、视觉集合、保亮集合、内容焦点和间奏状态。主唱优先，同角色取最近起唱者，同刻取稳定顺序靠后的行。空档保持最后的实际焦点。

`LyricDisplayResolver` 基于按歌词版本预计算的 `LyricDisplayIndex`（片头索引、纯文本回退焦点、单伴唱配对表、间奏二分表）以常数时间查表与二分解析每帧窗口显示状态，稳态播放不做全曲扫描；`AppleMusicLyricsView` 仅对 `EXPANDABLE_SINGLE` 伴唱行挂载展开动画。窗口单独选择滚动目标：各活动行已经同屏时保留位置，否则求可见滚动范围的交集；单行超高时按包含上置独立音译高度的实际行偏移跟踪当前视觉行。间奏按实际时间区间的并集计算，与显示顺序分开。

## 排版与扫光

各窗口顶层通过 `AppleMusicLyricsViewPreferences`、`rememberLyricVisualStylePreferences()` 与 `resolvePlayerLyricLayoutProfile` 统一收集样式偏好（含彩虹、HDR 高亮、共享未唱透明度及紧凑/宽屏伴唱字号）并构造不可变的 `LyricRenderStyle` 向下透传，主页面、经典桌面/横屏时钟共用的 `AppleMusicSingleLyricLine` 以及单行回退路径共享同一收集逻辑，同时保留桌面显式 `unsungAlpha` 与海报 `LocalKaraokeRainbowOverride(false)`。语言覆盖上下文仅覆写 locale 字段，保证运行时窗口尺寸、密度与字号倍率变更即时生效。`LyricLayoutEngine` 为主唱与伴唱生成统一的 `VocalLayoutPlan` 与 `VocalSweepPlan`，`TimedLyricText` / `VocalPlanCanvas` 直接消费布局与扫光计划在零子节点单次绘制中完成正文、显式 Ruby、行内对齐音译、逐字抬升、长音发光/波浪、羽化、描边与彩虹/HDR 高亮。整行点击、双击、长按和波纹统一由 `AppleMusicLyricLine` 处理，开启逐词跳转时将行内坐标换算至画布局部坐标系查询 `wordTargets`，未命中或未开启时回退原有点行回调。独立伴唱行与其上下独立音译、Ruby 共享伴唱激活态与伴唱透明度比例，退场或无时钟时保持暗态不闪亮。

`SweepTrack` 根据字素范围、字形宽度和方向生成片段。正文、Ruby、音译分别使用自己的真实时间；跨行按阅读距离分配时间。缺时片段保持静态，可靠的同轨片段仍可扫光。开启行内音译时，显式 Ruby 与可可靠绑定的音译支持双层显示，绑定不可靠时仅该行退回独立行。

播放进度在绘制阶段读取，字号和宽度变化才重新测量。Debug 构建的 `LyricClock` 日志对照服务与控制器时间；`LyricRenderMetrics` 记录测量、轨迹、重组、帧间隔和快照发布次数。

## Web

`/api/lyrics/{id}` 保留 v1（向后兼容单伴唱折叠与独立伴唱字段）。`?v=2` 返回版本化独立人声，包含文件偏移，排除手机用户偏移和片头模板，并在行级与词级同时保留可空 `sourceStartMs` / `sourceEndMs` 与 `inferredEnd` 估算标记。浏览器读取自己的 `audio.currentTime`，`lyric-timeline.mjs` 与 Kotlin 共享相同的可插拔 `holdPolicy` 接口，并通过 `ActiveVocalSweepScheduler` 只对当前活动人声调度扫光更新，独立测量和查询事件表；本地 CSS 与 ES module 不依赖外部 CDN。
