# 歌词播放与绘制

## 时间来源

- **音频探针**：`EllaRenderersFactory` 为每个播放器创建独立的 `AudioClockProbe`。`ClockAudioSink` 包装 AudioTrack 与 Oboe，记录有效音频位置读取的单调时刻、序号和刷新代数，不把音频输出位置当作歌曲位置。预播播放器的探针与主播放器相互隔离。
- **服务时钟发布**：`ServicePlaybackClock` 在播放器 application looper 上读取媒体位置，前后核对探针序号（最多重读两次）。位置或状态变化时更新锚点，并通过 `LyricClockBus` 将快照推送给同进程消费者（播放页、桌面歌词与服务内消费者）；状态变化主动发布，播放中按需采样，无消费者时不保留采样定时器。
- **客户端时钟外推**：`PlaybackClockSnapshot` 区分播放实例、连续播放段和跳转请求。`PlaybackClock` 按单调时间与倍速线性外推，连续播放时的追平速率上限为播放倍速的 10%，单次外推上限 350 ms；暂停、缓冲与过期采样停止外推，跳转与循环通过播放段切换定位。
- **跳转与起步门**：应用内跳转命令携带播放实例、请求序号与目标位置，服务校验调用方并去重。`ServicePlaybackClock.seek()` 记录发令前探针代数并屏蔽同步回调，返回后递增播放段、初始化起步门并发布带 `seekRequestId` 的新段快照；客户端收到同实例且 `seekRequestId >= waiting.requestId` 的快照即结束 `SeekPreview`，命令拒绝、发送失败或断连则通过 `cancelSeekPreview` 回退到实际位置。外部跳转共用 `resetSegment` 起步门。
  - 本地有探针路径以 `(gateGeneration, held)` 控制外推起步：音频输出刷新时以新一代首个可信位置更新参照（未推进前显示仍保持 `held`），播放中观测到同代可信位置严格前进后放开 `canExtrapolate`。本地持续播放且非缓冲超过 1000 ms 仍无有效探针采样时，直接发布 `player.currentPosition` 且 `canExtrapolate = false`，探针恢复后回到正常配对。
  - 远端无探针路径（如 Cast）标记 `directFollow = true` 与 `canExtrapolate = false`，`PlaybackClock` 直接跟随 Media3 公开位置，不叠加本地外推与同段单调下限。本地与远端切换时更换播放实例。
- **Oboe 倍速与位置检查点**：`OboeAudioSink` 在内部处理器流水线中集成 Media3 `SonicAudioProcessor`（由 `SonicStageAudioProcessor` 包装）：`speed == 1f && pitch == 1f` 时完全绕过 Sonic，保持零拷贝原速直通；非 `1.0x` 或变调时（含 USB 独占模式）启用 Sonic，`PCM_8BIT` 与 `PCM_24BIT` 通过 `PreSonicFloatAudioProcessor` 无损转为 `PCM_FLOAT`、`PCM_32BIT` 以 Float32（24 位有效精度）桥接送入 Sonic，再由 `PostSonicFormatAudioProcessor` 恢复目标输出编码（`1.0x` 原速仍完全绕过 Sonic 保持 32 位直通）。播放中修改倍速或音调时，通过 `inFlightInputBuffer` 等待当前在途输入缓冲区及待写输出排空，到下一新缓冲区边界才排空旧流水线、刷新 Sonic 参数并按新包 `presentationTimeUs` 与当前 `framesSubmitted` 记入 `MediaPositionCheckpoint` 队列，无需关闭重开 Oboe 硬件流（仅在输出编码改变时重开）；`getCurrentPositionUs` 根据 `output.framesRead()` 消费检查点并在当前段内统一按该段倍速换算真实媒体时间，`getPlaybackParameters()` 保持回报请求参数，同时 `ClockAudioSink` 通过 `AudioClockProbe` 将当前实际播音段的 `activePlayoutSpeed()` 透传给 `ServicePlaybackClock`，消除切速缓冲排空窗口内的外推漂移。

## 歌词版本与来源

- **源文档与边界校验**：源文档由读取、编辑和导出层维护。`TextUnit`、人声与副轨的词级计时同时识别起点和终点（`startMs != null || endMs != null`）；仅 TTML 根元素显式声明 `itunes:timing="Line"` 时强制逐行，单行内单个带时间 `<span>` 视为单定时词。`expandedTimingBounds` 只向外扩展已有父端点（Ruby 归正文词，定时副轨归所属人声，伴唱与主唱的来源关联不产生时间包含），全曲 TTML 容器单独遍历全部人声计算范围。
- **单通道人声投影**：`projectDocumentToVocals` 将 `LyricDocument` 直接投影为独立的单人声 `LyricLine` 列表与 `LyricGroup` 关系表，保留 `id`、`groupId`、`role`（`PRIMARY` / `BACKGROUND` / `OPENING_METADATA`）、歌手信息、`parts`（严格覆盖 `[0, text.length)` 的 `TimedTextPart` 切片）、`pronunciationTrack` / `translationTrack` 以及原始可空端点（`sourceStartMs` / `sourceEndMs` 不回填估算值）。`LyricLine` 的 `hasAuthoredBodyTiming`、`hasTimedBodyParts` 与 `hasExplicitRuby` 均由 `parts` 只读派生。
  - TTML 读取保留 `x-bg` 自身显式 `begin`/`end`：纯伴唱段缺失端点优先继承 `<p>` 起止再回退子词；含主唱段保持只用 `x-bg` 自身或子词时间。缺时过滤按单条人声执行，混合段中缺起点的主唱被跳过时，有时间的 `x-bg` 仍按自身时间播放；既无自身起点也无子项起点的混合段伴唱保持 `sourceStartMs = null`，播放估时回退段起点。
  - 行级有效结束时间由 `VocalLineProjection.withVocalPlaybackIntervals` 统一推导：优先使用覆盖已知真实端点的显式行尾；否则若末个可唱词有真实结束时间则取全部真实子端点最大值；否则主唱回退下一更晚主唱起点或歌曲时长（未知时长暂用 4000 ms），伴唱回退所属主唱有效结束时间、下一更晚人声起点或歌曲时长。
  - 确定行尾后，`InternalTimingAllocator` 在同一父级、同一轨道内为部分缺时（含单端缺失）单元分配显示时间：整组完全无时间时保持 `null`；连续缺时按可见字素数（正文/副轨）或音节数（Ruby）累计取整平分；纯空白和独立标点不独占时长；零时长（`startMs == endMs`）保持为固定边界；两侧重叠无合法空档时缺时部分保持静态。
  - 文件偏移在基础投影应用；手机用户偏移、黑名单、隐藏额外信息与片头卡片在 `preparePlaybackLyrics` 应用。
- **服务单源加载与外部适配**：`PlaybackLyricCoordinator` 管理歌词加载与 `PlaybackLyricStore` 发布（带播放实例、歌曲身份与版本号），通过 `LyricSelectionState` 原子提交格式覆盖与选源模式切换。`PlaybackService` 将准备拆分为两阶段：来源、模式、覆盖或显式重载变化时重新选源解析（候选过滤后为空时回退次优源）；仅偏移、黑名单、片头模板或曲长变化时在内存中重算投影。`PlayerViewModel` 与桌面歌词同进程订阅 `PlaybackLyricStore`。通知、小组件、厂商桥接与 Web v1 通过 `ExternalLyricProjection` 单向适配，并与海报词/字形共用 `extractCompleteTimedPartsOrEmpty` 完整性守门，遇到非空白静态夹缝统一退回整行输出。

## 人声和窗口

- `LyricTimeline` 将演唱、提前入场（默认 400 ms）与行尾保亮（由可插拔 `LineHoldPolicy` 控制）编成左闭右开事件表，同刻先结束再开始。默认实现 `DefaultCrossGroupHoldPolicy` 通过 `resolveLineHoldPolicy` 由用户偏好 `lyricLineEndHoldMs`（默认 `800 ms`，`0` 为关闭，支持 `100..3000 ms` 步进或 `-1` 表示直到下一行开始）与真实长间奏列表构造，保亮窗口在跨组下一行视觉起点或下一真实间奏起点处截断；`LyricTimelines` 缓存按行列表身份、提前量及策略值语义索引。所有原生与外部歌词出口（含主歌词页、封面迷你歌词、海报场景、`PlaybackLyricsDisplayPipeline`、`LyricIndexPolicy` 与 Web v2）共享同一保亮策略。绝对位置查询通过二分返回演唱集合、视觉集合、保亮集合、内容焦点和间奏状态；焦点优先级为主唱优先、同角色取最近起唱、同刻取稳定顺序靠后者，空档保持最后实际焦点。
- `LyricDisplayResolver` 复用按歌词版本预计算的 `LyricDisplayIndex`（片头索引、纯文本回退焦点、单伴唱配对与组展开区间、间奏二分表）以常数时间查表与二分解析每帧状态；行与行之间按实际起点排序，单伴唱早于主唱时紧贴置于主唱之前，同刻或晚于主唱时紧贴置于主唱之后。`AppleMusicLyricsView` 仅对 `EXPANDABLE_SINGLE` 伴唱行挂载展开动画，展开区间覆盖整组 `[最早入场, 最晚结束)` 避免组内空档闪折，并将行位移弹簧挂在折叠裁剪外层，避免滚动时被静止裁剪框水平截断。
- 滚动目标按行高与重叠分层处理：当较早组的后置伴唱仍在演唱且与下一主唱重叠时，保持滚动焦点在未唱完的伴唱行上，唱完后再滚向下一主唱；普通高度行始终按用户设定的焦点位置（`focusOffsetRatio`）与行内锚点（`blockAlign`）滚动对齐，仅单条焦点行高度严格超过视口时按包含上置独立音译的实际偏移跟踪当前视觉行。间奏按真实人声时间并集计算。底部迷你播放条的主行与副行独立建 key，主行未变而仅副行在翻译与伴唱间切换时主行保持静止、副行轻柔淡入淡出。

## 排版与扫光

- **样式收集**：各窗口顶层通过 `AppleMusicLyricsViewPreferences`、`rememberLyricVisualStylePreferences()` 与 `resolvePlayerLyricLayoutProfile` 统一收集样式偏好并构造不可变 `LyricRenderStyle` 向下透传，保留桌面显式 `unsungAlpha` 与海报 `LocalKaraokeRainbowOverride(false)`。语言覆盖上下文仅覆写 locale 字段，确保窗口尺寸、密度与字号倍率变更即时生效。
- **窗口渲染准备**：所有原生渲染入口（主歌词页、封面、迷你歌词、经典桌面、横屏时钟、流岚与状态栏精简单/双行）统一在组合缓存中调用 `prepareVocalForRender(line, VocalRenderConfig)` 生成只读 `PreparedVocalRenderModel`，保持原 `LyricLine` 与正文文字只读不变：
  - 正文含任意来源端点或已分配时间时，原样保留各 `Timed`（含零时长）与 `Static` 切片；整组无词时间且开启“逐行歌词逐字化”时，含显式 Ruby 的行保留原切片结构分配模拟时间，纯行时间歌词由 `splitFauxWordRanges` 切出严格覆盖 `[0, text.length)` 的连续区间。
  - 每词的 Ruby 组有任意端点时保留真实/已分配时间，整组无时间时跟随逐字化开关决定静态或均分；开启贴字音译时，仅在脚本需要注音（或音译为假名）且所有非空定时音译切片能按 25 ms 容差唯一落到定时正文切片（支持一词多音、词后留白及与显式 Ruby 双层共显）时挂入正文切片，否则退回 `SeparateRow`（无逐词时间且开启逐字化时通过 `bodySungFractionAt` 跟随正文进度）。
- **断行、双向排版与单次绘制**：`LyricLayoutEngine.layoutVocal` 与 `buildSweepPlan` 直接消费 `PreparedVocalRenderModel`：
  - 断行器 `balancedLyricRows`（静态多行与逐字路径共用）优先最小行数与防孤字，随后对标点（句读及括号边界）与空格给予明确权重；无标点/空格约束时对前行赋予略高于末行的紧凑权重，使前行视觉略长于后行而非机械等分。多行模式下的超宽单元按字素簇内部拆分（英文短语优先空格，并为紧邻末尾标点预留宽度），整体注音按累计比例分配并保留各音节真实时间与来源词点击。
  - 双向混排由 `LyricBidi` 按 Unicode UAX #9（`java.text.Bidi` P2/P3）确定段落方向与字符级层级，跨层级切片拆成单向子片并锁定单向 `TextDirection` 测量，逻辑断行后按排执行 L1/L2 视觉重排，同时统一静态/逐字物理对齐与单行 `LyricWordFocusScroll` 的 RTL 镜像滚动。
  - `VocalPlanCanvas` 在单次绘制中完成正文、显式 Ruby、贴字音译、逐字抬升、长音发光/波浪、羽化、描边与彩虹/HDR 高亮。彩虹高亮同步作用于正文、显式 Ruby、贴字音译及独立成行的 `TimedReadingText`；含定时 Ruby 的多音节词按单个音节时长判定长音，仅在唱到达标音节区间时同时点亮对应 Ruby 音节与所属正文词。整行点击、双击、长按和波纹由 `AppleMusicLyricLine` 统一处理，逐词点击将坐标换算到画布局部坐标查询 `wordTargets`，未命中或未开启时回退整行点击。
- **Canvas 海报主题、桌面海报浮层与流岚**：
  - **共享词块、轨道窗口与亮度解耦**：`PosterWordBlock`（`buildPosterWordLine`）直接消费 `prepareVocalForRender` 产出的完整 `PreparedVocalRenderModel`（保留 `[0, text.length)` 含静态夹缝），区分 `PosterWordGrouping.FLOW`（流式整句，保留自然字距与空格）与 `PosterWordGrouping.COLLAGE`（拼贴分镜词块）两种粒度，并预扁平化水平运镜定时词表 `timedFocusEntries`（遇连续同起点词段按整段宽度平滑推进镜头，不修改原始扫光时间）以及显式 Ruby / 贴字音译 `PosterAnnotationTrack`；未对齐或关闭逐词对齐时输出 `PosterSeparatePronunciation` 走独立音译行（支持音译词时间或跟随正文进度的模拟扫光）。五套 Canvas 主题（`Orbit`、`Clock`、`ColorField`、`Glow`、`Sonnet`）按歌词版本预计算 `PosterTrackQueue`，经 `resolvePosterQueueAndOverlap` 与 `buildPosterTrackWindow` 分离轨道槽位、焦点内容与行亮度（`isFocusIlluminated`）：前置或后置依附伴唱单独演唱时临时占用所属主唱槽位，行尾高亮过期或进入长间奏后保留舞台焦点并统一平滑调暗正文、描边、发光与注音而不重置扫光进度；主行叠唱时仍在 `frame.singing` 中的上一主行在邻槽（`Orbit`/`Clock`）或顶部（`ColorField`/`Glow`/`Sonnet`，仅叠唱期间浮现、唱完淡出）继续高亮扫光。
  - **展示排期、屏内视口与零帧内测字**：`PosterCinematicLayout` 将页面/分镜展示时间表（`displayStartMs`/`displayEndMs`）与词块扫光时间解耦：仅严格递增的词起点作为锚点，纯逐行、静态区间或连续同起点词段按可见字数权重分配展示时段，短行或零空档段自动合页，绝不回写伪词时间。`posterCollagePages`、`prepareColorFieldShots`、邻行/轮缘/翻译截断文本与商籁背景首字/编号（`SonnetBackdropCache`）均在 `remember` 中预计算，普通播放帧内静态文本测量与排版次数为零。`Orbit` 与 `Clock` 以连续弹簧动画驱动焦点槽位过渡；`Clock` 统一轮缘与焦点行左对齐锚点，长焦点行以 1:1 镜头平移带动齿轮表盘、指针与轮缘（星空配 0.25x 视差）并在切行时平滑拉回；`Orbit` 前景与两主题的叠唱长主行均先约束在屏内安全视口再计算运镜与左右羽化，保证唱到的词与末字不越界。`ColorField` 在暗底白字与浅色纸面深墨双通道同步绘制正文与贴字注音；`Glow` 与 `Sonnet` 仅对正文主字形施加背景残影与红青色散。
  - **桌面海报浮层与流岚**：桌面悬浮歌词海报样式（`PosterLyricOverlayLine`）透传 `showRuby`、`showPronunciation`、`pronunciationAligned`、`fauxWordTimingEnabled`、`pronunciationBelow`、`illuminated` 与 `nextLine`，复用 `PosterWordBlock`、预排期分镜、`SonnetBackdropCache` 与双通道反色绘制，凝彩浮层背景与反色裁剪共用当前分镜 `shot.seed` 并在关闭背景时停用深墨反色。流岚（`PosterFlowLyrics`）以 `key(index)` 固定行状态，采用统一稳定字号搭配平滑 `scale`/`alpha`/`blur` 过渡与无界高度测量，自上而下按真实高度排布并共享单一滚动偏移（单句高于视口时按演唱进度纵滚），统一透传 `lyricLineEndHoldMs` 与读音/逐字化偏好并经 `resolvePosterFlowTextSizes` 避免重复乘算 `fontScale`。
- **绘制期读时与指标**：播放进度在绘制阶段读取，仅字号或宽度变化时重新测量。Debug 构建的 `LyricClock` 日志对照服务与控制器时间，`LyricRenderMetrics` 记录测量、轨迹、重组、帧间隔与快照发布次数。

## Web

`/api/lyrics/{id}` 保留 v1（向后兼容单伴唱折叠与独立伴唱字段），`?v=2` 返回版本化独立人声（包含文件偏移，排除手机用户偏移与片头模板，并在行级与词级保留可空 `sourceStartMs` / `sourceEndMs`、`inferredEnd` 及可选 `holdMs` 字段）。浏览器直接读取 `audio.currentTime`，`lyric-timeline.mjs` 与 Kotlin 共享相同的 `holdPolicy` 接口（支持 `0`、定长、`< 0` 直到下一行开始及真实间奏起点截断），并通过 `ActiveVocalSweepScheduler` 仅驱动当前活动人声的扫光更新；本地 CSS 与 ES module 不依赖外部 CDN。
