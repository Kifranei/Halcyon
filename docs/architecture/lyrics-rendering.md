# 歌词播放与绘制

## 时间来源

`EllaRenderersFactory` 为每个播放器创建独立的 `AudioClockProbe`。`ClockAudioSink` 包装 AudioTrack 与 Oboe，记录有效音频位置读取的单调时刻、序号和刷新代数，不把音频输出位置当作歌曲位置。预播播放器的记录不会覆盖当前播放器。

`ServicePlaybackClock` 在播放器的 application looper 上读取媒体位置，前后检查探针序号，最多重读两次。位置或状态改变时更新锚点，并通过 `LyricClockBus` 将快照推送给同进程消费者（播放页、桌面歌词与服务内消费者）；播放器状态事件主动发布，播放期间按需驱动，没有歌词消费者时不保留采样定时器。

`PlaybackClockSnapshot` 区分播放实例、连续播放段和跳转请求。`PlaybackClock` 根据单调时间和倍速外推，连续播放的校正速率限制为播放速度的 10%，不会因为普通晚到采样而倒扫。外推上限为 350 ms；暂停、缓冲和过期采样停止外推。真实跳转与循环通过播放段变化定位。

应用内跳转命令携带实例、请求序号和目标，服务检查调用方并去重。`ServicePlaybackClock.seek()` 记录发令前的 `probe.sample.generation`，并用 `inAppSeek` 屏蔽 `player.seekTo()` 期间同步触发的监听器回调；返回后只递增一次 `segment`、初始化起步门并发布一次带 `seekRequestId` 的新段快照。客户端的 `PlaybackClock` 收到同实例且 `seekRequestId >= waiting.requestId` 的快照即结束 `SeekPreview`（不设 600 ms 自动超时）；命令拒绝、发送失败和断连仍通过 `cancelSeekPreview(instance, requestId)` 回到实际位置。外部跳转（`onExternalSeek` 及非应用内 `DISCONTINUITY_REASON_SEEK`）共用同一套 `resetSegment` 起步门。

本地有探针路径不再维护落位猜测状态机或目标窗口，改按“同代播放器位置推进”控制外推起步：以发令前代次和 `seekTo` 返回落点（`held`）作为初始参照。若 `AudioSink` 发生刷新（`generation != gateGeneration`），改用新一代首个可信播放器位置更新参照（吸收解码首帧对齐偏移，未推进前显示仍保持 `held`）；未刷新时直接沿用返回落点。播放中看到同一代可信播放器位置严格大于参照点后才放开 `canExtrapolate`，并以本次配对采样时间戳作为锚点。顺播进入暂停或中途重缓冲时用当前 `(generation, position)` 重新设门；已在等待起步期间进入缓冲不覆盖初始 `gateGeneration`。若本地处于播放且非缓冲状态连续超过 1000 ms 仍无有效探针采样，降级为直接发布 `player.currentPosition` 且保持 `canExtrapolate = false`，探针恢复采样后回到正常配对。远端无探针路径（Cast）标记 `directFollow = true` 与 `canExtrapolate = false`，`PlaybackClock` 直接跟随 Media3 公开位置，不叠加本地线性外推，也不施加本地同段单调下限，避免投屏跳转失败回退到实际位置时被显示层挡住。本地与远端输出切换继续更换播放实例。

## 歌词版本与来源

源文档由读取、编辑和导出层维护。`TextUnit`、人声和副轨的词级计时判定均同时识别起点与终点（`startMs != null || endMs != null`）；只有 TTML 根元素显式声明 `itunes:timing="Line"` 时才视为强制逐行，整行只有一个带时间的 span 视为单定时词而非逐行。`expandedTimingBounds` 只向外扩展已有父端点，不补缺失端点。Ruby 归正文词；定时副轨归所属人声。背景与主唱的来源关联不产生时间包含。全曲 TTML 容器单独遍历所有人声计算范围。

`projectDocumentToVocals` 以单通道直接把 `LyricDocument` 投影为独立的单人声 `LyricLine` 列表和 `LyricGroup` 关系表，保留 `id`、`groupId`、`role`（`PRIMARY` / `BACKGROUND` / `OPENING_METADATA`）、歌手信息、`parts`（`TimedTextPart`）、`pronunciationTrack` / `translationTrack`（`SelectedCompanionTrack`）以及原始可空端点（行级与词级 `sourceStartMs` / `sourceEndMs` 均保持原始可空，不把估算值写回来源字段）。`LyricLine` 不再保存冗余的 `hasExplicitWordTiming` / `hasExplicitRuby` 布尔字段或 `LyricWord` 词表，统一从 `parts` 只读派生 `hasAuthoredBodyTiming`、`hasTimedBodyParts` 与 `hasExplicitRuby`；外围协议（通知、小组件、厂商桥接、Web v1）通过 `ExternalLyricProjection` 单向适配，不回流主渲染；外部协议与海报词/字形共用 `extractCompleteTimedPartsOrEmpty` 完整性守门，若切片存在无法由纯定时词表无损表达的非空白静态夹缝，则统一回退到完整整行输出。投影正文词、词内 Ruby 与音译词时保留全部原始顺序与文字（包括未定时前缀、纯空白与标点），直接从原文范围生成严格覆盖 `[0, text.length)` 的 `from..until` 切片。TTML 读取时先保留 `x-bg` 自身显式 `begin`/`end`，待确定段落是否纯伴唱（`primary == null`）后再逐端补齐：纯伴唱段缺失的起点/终点优先继承 `<p>` 的 `begin`/`end`，仍缺失时再回退子词起止；含主唱段保持只用 `x-bg` 自身或子词时间，不继承 `<p>`。缺时过滤在单条人声内执行（不因主唱缺起点跳过整段），因此混合段中无起点的主唱会被跳过，而自身或子词有明确时间的 `x-bg` 仍会保留并按自身时间播放，也不会把伴唱时间补给主唱。投影阶段将来源起点（`sourceStartMs`）与播放起点分开计算，混合段里既无自身起点也无子项起点的伴唱保持 `sourceStartMs = null`，播放估时仍回退段起点。行级播放结束时间由 `VocalLineProjection.withVocalPlaybackIntervals` 统一按四步推导：优先采用覆盖已知真实端点的显式行尾；否则若末个含可唱内容的词有真实结束时间则取全部真实子端点的最大值（句末未定时标点和空白不拖长行尾）；否则主唱回退到下一条更晚主唱起点或歌曲时长（未知时长暂用 4000 ms），伴唱回退到所属主唱有效结束时间、下一条更晚人声起点或歌曲时长。行尾确定后再由 `InternalTimingAllocator` 按“同一父级、同一轨道”为部分缺时（含单端缺失）的单元分配显示时间：整组完全无时间时保留 `null` 交给渲染准备层决定；连续缺时合为一段按可见字素数（正文/副轨）或音节数（Ruby）累计取整平分；纯空白和独立标点不独占时长；真实零时长（`startMs == endMs`）保持为固定边界；两侧重叠无合法空档时缺时部分保持静态，不挤动真实时间。文件偏移在基础投影应用；手机用户偏移、黑名单与片头信息在 `preparePlaybackLyrics` 播放准备层应用。

`PlaybackLyricCoordinator` 统一管理歌词加载、设置变更重算与 `PlaybackLyricStore` 发布，发布结果带有播放实例、歌曲身份和版本号。`PlaybackLyricStore` 通过单个 `LyricSelectionState`（含 `formatOverrides` 与 `pendingSourceMode`）原子提交选源变更。`PlaybackService` 通过 `collectServicePlaybackLyrics` 将歌词准备拆分为两阶段：阶段 1 在播放实例、歌曲身份、有效歌词源模式（`pendingSourceMode` 优先于底层持久化值，追平后自动清除）、来源优先级、`ignoreLyricHeaderTags`、当前曲目的格式覆盖或显式重载变化时重新选源并解析（过滤后当前候选为空时可自动回退到次优可用源）；阶段 2 仅响应偏移、黑名单、隐藏额外信息、片头模板与播放器实际时长变化，在内存中重算投影而不重复读盘。服务在线时，`PlayerViewModel` 通过 `combine(currentSong, PlaybackLyricStore.state)` 按歌名身份键消费单一真相，来源模式切换通过 `ApplySourceMode` 原子提交目标模式并清除当前曲目覆盖后再写入 DataStore（写入失败时回滚挂起模式），避免先清覆盖按旧模式加载再切新模式加载两次；离线回退、显式刷新和外部编辑后刷新保留 `ForceReload`。桌面歌词直接订阅同一份准备结果，不通过 Intent 序列化音节。

## 人声和窗口

`LyricTimeline` 把演唱、提前入场和保亮的起止编成事件表，并通过可插拔的 `LineHoldPolicy`（默认 `DefaultCrossGroupHoldPolicy(800ms)`）控制唱完后的保亮时长，`LyricTimelines` 缓存键包含策略与提前量。区间左闭右开，同刻先结束再开始。绝对位置查询只做二分，返回演唱集合、视觉集合、保亮集合、内容焦点和间奏状态。主唱优先，同角色取最近起唱者，同刻取稳定顺序靠后的行。空档保持最后的实际焦点。

`LyricDisplayResolver` 基于按歌词版本预计算的 `LyricDisplayIndex`（片头索引、纯文本回退焦点、单伴唱配对表、间奏二分表）以常数时间查表与二分解析每帧窗口显示状态，稳态播放不做全曲扫描；`AppleMusicLyricsView` 仅对 `EXPANDABLE_SINGLE` 伴唱行挂载展开动画。窗口单独选择滚动目标：普通高度行始终按用户设定的焦点位置（`focusOffsetRatio`）和行内锚点（`blockAlign`）滚动对齐；仅单条焦点行高度超过视口时，按包含上置独立音译高度的实际行偏移跟踪当前视觉行。间奏按实际时间区间的并集计算，与显示顺序分开。

## 排版与扫光

各窗口顶层通过 `AppleMusicLyricsViewPreferences`、`rememberLyricVisualStylePreferences()` 与 `resolvePlayerLyricLayoutProfile` 统一收集样式偏好（含彩虹、HDR 高亮、共享未唱透明度及紧凑/宽屏伴唱字号）并构造不可变的 `LyricRenderStyle` 向下透传，主页面、经典桌面/横屏时钟共用的 `AppleMusicSingleLyricLine`、状态栏精简单/双行以及单行回退路径共享同一收集逻辑，同时保留桌面显式 `unsungAlpha` 与海报 `LocalKaraokeRainbowOverride(false)`。语言覆盖上下文仅覆写 locale 字段，保证运行时窗口尺寸、密度与字号倍率变更即时生效。

进入排版前，所有原生歌词窗口（主歌词页、封面、迷你歌词、经典桌面、横屏时钟、流岚与状态栏精简单/双行）统一在组合缓存中调用 `prepareVocalForRender(line, VocalRenderConfig)` 生成只读的 `PreparedVocalRenderModel`，绝不改写原 `LyricLine` 或正文文字：
- **正文切片与模拟分词**：正文有任意来源端点或已有播放切片时直接保留各片 `Timed`（含零时长）与 `Static`（如重叠词夹缝中的未定时文字），不受逐字化开关覆盖；整组无词时间且开启“逐行歌词逐字化”时，含显式 Ruby 的行保留原切片结构分配模拟时间，纯行时间歌词由 `splitFauxWordRanges` 产出严格覆盖 `[0, text.length)` 的连续索引区间（前导标点并入首个可唱单元，中间/末尾标点与空白并入前一单元），模拟正文词保留点词跳转目标，静态夹缝词与片头卡片点击回退整行。
- **Ruby 与贴字音译独立决策**：每词的 Ruby 组有任意端点时保留真实/已分配时间，整组无时间时由窗口逐字化开关决定静态或均分；开启贴字音译时，仅在脚本需要注音（或音译为假名）且所有非空定时音译切片能按 25 ms 容差唯一落到定时正文切片（支持一词多音、词后留白及与显式 Ruby 双层共显）时挂入对应正文切片，静态夹缝正文原样保留且不参与认领，无法可靠绑定或无逐词时间时退回 `SeparateRow`（无逐词时间且开启逐字化时通过 `bodySungFractionAt` 实时跟随正文进度与停顿）。

`LyricLayoutEngine.layoutVocal` 与 `buildSweepPlan` 直接消费 `PreparedVocalRenderModel`，`TimedLyricText` / `VocalPlanCanvas`、`TimedReadingText`、`LyricWordFocusScroll` 及状态栏合并单行/分离双行均不再经过 `LyricWord` 往返转换。双向混排（如希伯来文/阿拉伯文夹英文或数字）统一由 `LyricBidi` 按 Unicode UAX #9（`java.text.Bidi` P2/P3）确定段落基础方向与字符级方向层级：逻辑切片跨层级时拆分为单向子片并锁定单向 `TextDirection` 测量（按词切片的阿拉伯文保持完整连写），逻辑断行后按排执行 UAX #9 L1/L2 视觉重排，同时按 `LayoutDirection` 统一静态多行与逐字排版的物理对齐及单行 `LyricWordFocusScroll` 的 RTL 镜像滚动。`VocalPlanCanvas` 在零子节点单次绘制中完成正文、显式 Ruby、行内对齐音译、逐字抬升、长音发光/波浪、羽化、描边与彩虹/HDR 高亮（彩虹高亮同步作用于正文、显式 Ruby、贴字音译及独立成行的 `TimedReadingText`，完成态与部分扫光均显式传 `alpha = 1f`；含定时 Ruby 的多音节词按单个音节时长判定长音，仅在唱到达标音节区间时同时点亮对应 Ruby 音节与所属正文词）。整行点击、双击、长按和波纹统一由 `AppleMusicLyricLine` 处理，开启逐词跳转时将行内坐标换算至画布局部坐标系查询整格 `wordTargets`，未命中或未开启时回退原有点行回调。独立伴唱行与其上下独立音译、Ruby 共享伴唱激活态与伴唱透明度比例，退场或无时钟时保持暗态不闪亮。多行窗口（`singleLine == false`）中，单个超宽单元按字素簇拆分（英文短语优先空格，并为紧邻末尾标点预留宽度），整体注音按累计比例 `round(k * M / N)` 分配并保留各音节真实时间，各子排点击仍返回来源词起点；分片长音不施加横向缩放以免遮挡紧邻标点。

播放进度在绘制阶段读取，字号和宽度变化才重新测量。Debug 构建的 `LyricClock` 日志对照服务与控制器时间；`LyricRenderMetrics` 记录测量、轨迹、重组、帧间隔和快照发布次数。

## Web

`/api/lyrics/{id}` 保留 v1（向后兼容单伴唱折叠与独立伴唱字段）。`?v=2` 返回版本化独立人声，包含文件偏移，排除手机用户偏移和片头模板，并在行级与词级同时保留可空 `sourceStartMs` / `sourceEndMs` 与 `inferredEnd` 估算标记。浏览器读取自己的 `audio.currentTime`，`lyric-timeline.mjs` 与 Kotlin 共享相同的可插拔 `holdPolicy` 接口，并通过 `ActiveVocalSweepScheduler` 只对当前活动人声调度扫光更新，独立测量和查询事件表；本地 CSS 与 ES module 不依赖外部 CDN。
