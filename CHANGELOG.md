# 未发布 / Unreleased

- 安装包标识改为 `com.kifranei.halcyon.player`，与旧版并存时不会互相覆盖；桌面歌词、快捷方式与厂商接力同步指向新标识。
- Package identifier changed to `com.kifranei.halcyon.player`; it no longer conflicts with the previous build, and desktop lyrics, launcher shortcuts and OEM handoff point at the new ID.
- 输入与布局（#849、#851、#853）：从艺术家页面搜索图片时不再自动弹出键盘；修复修改时间输入框与操作按钮重叠，以及多选歌曲新建歌单时键盘不弹出。
- Input and layout (#849, #851, #853): Artist image searches with a prefilled name no longer open the keyboard. Fixed overlapping file date controls and missing keyboard focus when creating a playlist from selected songs.
- 桌面歌词（#852）：经典悬浮歌词、译文与注音支持自定义描边颜色，可实时预览或恢复黑白自动对比。实验室交叉淡入淡出新增「保留尾奏」（#861），可在最后一句人声结束后淡入下一首，当前歌曲保持原音量播放至结束。
- Desktop lyrics (#852): Choose and preview a custom outline color for classic floating lyrics, translations and readings, or restore automatic contrast. The experimental Keep the outro option (#861) fades in the next track after the last vocal and keeps the current track at its original volume until it ends.
- 歌词海报：时计和电影感主题在对应字词上方居中显示 Ruby 注音，长注音按字词宽度缩放。
- Lyric posters: Clock and cinematic themes center ruby above the corresponding word and scale long readings to fit.
- 歌词（#863 后续）：主歌词滚动和逐字扫光跟随同一播放时钟，修复快速点按回跳、迷你播放条滚动时渐变消失及重叠伴唱选错行。支持按时间高亮注音和音译。
- Lyrics (follow-up to #863): Scrolling and word highlighting now share the playback clock. Fixed jumps after rapid seeks, missing gradients in scrolling mini-player lyrics and incorrect selection of overlapping backing vocals. Timed ruby and transliterations now highlight during playback.
- 歌词加载（#866）：歌词页的整屏加载指示器延迟约 0.25 秒显示，缓存歌词直接呈现、不再闪现转圈；TTML/LRC 格式探测移到歌词上屏之后，不再挡在首次加载前面；切歌时重置上一首的 TTML/LRC 格式选择与格式可用性，并在提交歌词后按新歌重新探测本地歌曲，歌词菜单不再残留上一首的格式开关；首次加载超过 400 毫秒时会在应用日志中记录耗时与歌词来源模式，便于定位冷启动慢加载。
- Lyrics loading (#866): The lyric page's centered loading indicator now waits about 0.25 s before appearing, so cached lyrics render immediately without a spinner flash. TTML/LRC format availability is probed after the lyrics are on screen instead of in front of the first load, and is now refreshed for the new song after its lyrics commit, with the previous song's pinned format and availability reset on every song change so the lyric menu no longer keeps showing a stale format switch. Loads slower than 400 ms record their duration and source mode in the app log to trace cold-start latency.

# 1.3.2-beta1

- 媒体通知（#841）：可分别设置左右按钮，选择重复功能时自动交换。新增「关闭应用」，停止播放并退出界面。
- Media notifications (#841): Configure the left and right buttons independently. Selecting the other button's action swaps them. The new Close app action stops playback and dismisses the app.
- 性能：艺术家与专辑详情页共用后台曲库索引。打开群星专辑时先加载曲目，页尾进入加载范围后再统计参与人员、年份和流派，避免按每位参与者反复扫描整个曲库。
- Performance: Artist and album details share a background library index. Compilation albums load tracks first and defer credits, year and genre statistics until the footer is needed, avoiding repeated full-library scans per contributor.

# 1.3.1

From `1.3.0` to `1.3.1` — 列表、自定义分类与文件夹 / lists, custom categories, and folders.

中文更新日志

- Miuix 同步升级至 v0.9.5-rc04（Kotlin 2.5.0 / Compose Multiplatform 1.13.0），接入上游 backdrop blur 采样边界、玻璃 shader 对齐与明暗主题交互反馈修复；图标体系从上游移除的 `miuix-glass-icons` 迁移到内置可变 Symbol 图标，并通过统一缓存保持原有 ImageVector 调用方式与 28dp 玻璃图标尺寸。

- #785：修复自定义分类使用卡片样式时右侧封面紧贴卡片顶部边框的问题；封面现在仅保留顶部间隙，底部仍按原设计贴合卡片下缘，倾斜/位移效果不变。

- #787：统一详情页多选状态的标题与信息栏职责：艺术家及年份、流派、作词家、作曲家、编曲家、制作人、自定义分类等详情页进入多选后，顶栏标题改为左对齐的「已选数量 / 条目总数」；排序/统计信息栏不再被选择计数替换。文件夹与文件夹歌单详情页保持信息栏原有统计文案。

- #799：补回设置搜索中的「顶栏模糊效果」索引，搜索该设置可正确跳转到主题页并高亮目标项；设置搜索定位现在在首次滚动时临时计入迷你播放条/底栏高度，目标设置项不会停在屏幕底部被迷你播放条遮挡，定位完成后不保留额外占位。

- #800：修复音乐库下拉刷新提示被顶栏遮挡、松手刷新后看不到状态文案的问题；两处音乐库下拉刷新容器现在按真实顶栏高度偏移刷新指示区，「下拉刷新 / 松开刷新 / 正在刷新 / 刷新完成」会显示在顶栏下方。

- #802：新增「定时关闭显示当前播放列表」设置（设置 → 外观与主页 → 播放页），关闭后定时关闭弹窗不再显示可点选的当前播放列表卡片，只保留时长与播完当前歌曲选项；设置已加入搜索索引与备份恢复。

- #797：新增「自定义字段显示名」设置（设置 → 音乐库与扫描 → 音乐标签刮削），可按每行一条 `字段名=显示名` 配置歌曲信息中的自定义字段标签，例如 `ORGANIZATION=发行方` 或任意 UUID/私有字段；字段名匹配不区分大小写，并兼容去除非字母数字字符后的写法。

- 新增 Apple Music 艺术家艺术字自动缓存：设置 → 封面与影像 → 艺术家封面中新增独立三态「自动缓存艺术家艺术字」（始终 / 仅 Wi-Fi / 从不，默认仅 Wi-Fi）。启用后应用会在曲库加载后于后台按艺术家逐个匿名查询 Apple Music 编辑字标，应用私有缓存透明 PNG，并对无字标结果做负缓存避免反复请求；艺术家页显示优先级为自定义艺术字目录 → Apple Music 缓存 → 文字名称。艺术家目录同时兼容 AM++ 导出的 `艺术家-artist-wordmark-编号.png` 命名。

- #820：修复新版顶栏模糊改造后，音乐库、专辑、分类等列表进入多选时点击命中位置向下偏移一个顶栏高度的问题；多选/拖选命中现在会把 LazyList 顶部 contentPadding 计入条目坐标，点选位置与视觉位置恢复一致。

- #815（3/4/5）：修复「当前行未逐字歌词透明度」对逐字歌词当前行未唱到的文字不生效的问题——该设置现在同时作用于逐字歌词的未唱词与逐行歌词的整行透明度（未调整过滑块时逐字歌词仍沿用「未唱词透明度」，以免默认值遮住扫字动效）；桌面歌词新增「逐行歌词逐字化」开关，开启后仅有行时间轴的歌词在悬浮窗与状态栏中同样按字扫过；开头空白歌词行不再支持拖动调整进度，仅保留与逐字歌词一致的点击跳转。

- #815（1）：星级图标比喜欢图标略大一些，使两者看起来差不多大；歌曲列表、播放队列、歌单、各详情页以及菜单里的评分图标已统一调整。
- #815（2）：修复音乐库「随机」排序重进应用后仍保留上次顺序、以及点「全部随机播放」后列表会重新排序的问题；现在每次重新进入应用都会重新随机，随机播放不再改变列表的显示顺序。
- #815（6）：桌面歌词新增三种样式「凝彩」「绘光」「商籁」，与海报墙全屏歌词使用同一套文字效果；超出宽度的歌词改为跟随当前演唱的字滚动（唱到的字超过屏幕左侧约三分之一处才开始左移，歌词末尾进入屏幕后停止）；桌面歌词不再每 250 毫秒重建一次歌词行，逐字上浮更连贯。
- #830：修复「元数据编辑软件」「歌词打轴软件」「查看频谱软件」设置的问题：切换跳转模式现在一次即可生效；添加、编辑、删除自定义应用后立即反映到菜单；自定义应用改为在独立的「管理自定义应用」面板中管理，列表不再被遮挡；自定义应用跳转时会依次尝试多种打开方式（包括与系统分享相同的方式），解决部分自定义应用提示「无法打开」的问题。
- #831：修复播放页「波形进度条」「分段刻度进度条」经常无法加载波形的问题：不同歌曲的波形分析不再互相排队；分析失败的歌曲不会在短时间内被反复重新分析；平台解码器失败时改用全新的解码器重试；音频时长未知的歌曲现在也能生成波形。
- 均衡器：新增「我的预设」，可把当前均衡器曲线保存为自定义预设（同名保存会覆盖原预设），并支持应用、重命名、删除和用当前曲线覆盖；已保存的预设会随备份一起导出。
- 均衡器：新增「参量均衡器」，10 至 40 段，每段可单独设置滤波器类型（峰值、低/高架、低/高通、带通、陷波、模拟峰值）、频率、增益和 Q 值，并支持导入 RawS Music 导出的预设；启用后代替上方的 10 段均衡器。
- 均衡器：新增「均衡器作用范围」，可选择所有歌曲共用一套设置，或每首歌独立。选择「每首歌独立」后，可在歌曲菜单和播放页菜单的「本歌曲音效」中为单曲单独设置均衡器、总增益和音量（0%–150%）；未单独设置的歌曲沿用共用设置。
- 音效：移植了 RawS Music 的参量均衡器、低音增强、高音增强、FFT 卷积器、自动峰值限制器、单声道输出、实验性增益、动态音量控制和人声/伴奏强调等音效模块。其中参量均衡器已接入播放并在均衡器页提供设置；其余模块已包含在安装包中，但尚未接入播放链路，也暂无设置界面。
- 弹出菜单：设置项下拉菜单的弹出位置调整为与 Miuix Demo 一致——从右侧的当前值和箭头处展开，而不是从整行左端展开。
- 顶栏：与 Miuix Demo 对齐——页面停在顶部时顶栏为完全透明的裸图标与标题，没有模糊带和玻璃底座；内容上滑进入顶栏下方后，渐进模糊带与按钮玻璃圆形才随滚动进度淡入。
- 搜索页：宽屏侧栏模式下搜索栏整体下移，避开顶部的导航胶囊并占据胶囊下方的整行。
- 侧边导航：宽屏下的侧边导航改为 Miuix 悬浮玻璃侧栏（GlassNavigationRail），收起时吸附为顶栏中部的纯文字胶囊、展开为左侧图标加文字面板；搜索入口在收起时显示为胶囊右侧的独立玻璃圆按钮，展开时列为分割线下方条目，搜索页输入框自动避开胶囊范围。

- #788：歌曲信息中的 163key 解密 JSON 现在可直接编辑：点击「解密 JSON」打开编辑面板，可修改歌曲 ID、歌曲名、译名、别名、多位艺术家及艺术家 ID、专辑、专辑 ID 与 MV ID；保存时保留未知 JSON 字段和既有 ID 类型，按网易云格式重新加密生成 163key 并写入 COMMENT/163KEY 标签。编辑面板顶部新增记忆选择的「保持修改时间」开关，保存后可恢复文件与音乐库修改时间。

- #810：流派、年份分类页卡片改为与自定义分类「卡片样式」一致的比例、右下角倾斜封面、居中标题组与四行标题上限；按名称或歌曲数排序时副标题显示紧凑的「n 首」，按专辑数排序时显示「n 张」。

- #786：自定义分类「列表样式」开关升级为「分类样式」下拉菜单，可选择列表、宫格或卡片；宫格样式采用与专辑分类页一致的方形封面网格。标签键为 ALBUM 的自定义分类按合并策略启用专辑艺术家、艺术家、作曲家、发行时间排序，并在列表/宫格/卡片三种样式中分别显示完整或紧凑的歌曲数、专辑数、发行时间与人物字段；专辑数仅在不少于 2 张时并入列表/宫格摘要。专辑分类页按专辑名、艺术家名、歌曲数或发行时间排序时，歌曲数副标题改为紧凑的「n 首」。

- #811：修复音乐库下拉松开触发扫描后，顶部「正在扫描 x 首歌曲...」提示被顶栏覆盖的问题；扫描提示现在按实测顶栏高度下移，保持显示在顶栏下方。

- #812：修复「歌曲信息」底部面板内路径、目录、专辑、艺术家、流派、年份等条目点击后不跳转的问题；底部面板在根 Scaffold 浮层重组时现在会保留调用处的应用导航上下文。

- #813：顶栏模糊效果设为「关闭」时，各底部面板菜单标题栏不再使用滚动渐进模糊浮层，改为普通堆叠标题区；高斯/渐进模式保持原有玻璃头部效果与内容避让。

- #814：恢复并锁定以「- 」开头歌词行的罗马音排除规则，例如 `[00:00.00]- 仓木麻衣 (くらき まい)` 及 `- ka ze` 不会被推断为发音行；新增同时间戳合并场景的回归覆盖。

- #816：优化 163key 编辑面板输入交互：各输入框非空时右上角显示清除按钮；输入或清除后出现「撤销」，可恢复上一次编辑前的文本，撤销后出现「重做」，可恢复撤销前内容并自动隐藏。

- #819：标签键为 ALBUM 的自定义分类在列表、宫格、卡片与详情页标题中只显示专辑名；专辑艺术家、艺术家、作曲家、发行时间等合并字段仍参与分类身份、筛选与排序，但不再并入显示标题。专辑名本身包含分隔符时优先读取代表歌曲的真实专辑字段，避免截断。

- #817：修复自定义分类/流派/年份卡片标题最后一行宽度不足时置顶标记遮挡文字的问题；空间不足且标题行数受限时，置顶标记现在单独换到下一行，不再压盖标题末尾。

- #818：同时间轴歌词在整份歌词每个时间点最多两行时，直接按输入顺序判定第一行为原文、第二行为翻译；不再让假名/汉字启发式把第二行误判为原文，同时保留显式逐字计时与多歌手对唱的独立行规则。

- #821：修复取消首个置顶专辑、艺术家、文件夹或分类后列表异常定位到被移动条目的问题；取消置顶前冻结当前 lazy 列表/宫格视口，并在异步置顶重排真正写入后再次恢复原浏览位置，覆盖艺术家分类页的后台排序路径。

- #822：修复从播放页跳转来源并定位当前歌曲时，艺术家/专辑/歌单详情页未避让顶栏与吸附功能条、当前歌曲被压在顶栏下的问题；定位滚动现在计入列表顶部 contentPadding、实测小顶栏高度及已吸附的信息/播放控制条。扁平模式下控制条一旦吸附，顶栏背景立即完全不透明，快速上滑不会停在半透明状态。

- #823：标签键为 ALBUM 的自定义分类在按专辑艺术家、艺术家或作曲家排序时，右侧滚动条切换为对应字段的字母索引；这些人物字段为空的分类无论升序/降序都固定排在底部。

- #824：自定义分类卡片标题与置顶标记合计最多三行；标题未达三行上限且末行放不下标记时仍可换行，标题已达三行上限时标记不再额外换行挤出副标题，即使与标题末尾重叠。

- #825：修复文件夹歌单详情页多选时点选新歌会清掉已选歌曲的问题；切换选中现在直接读取点击时的最新选中集合，不再使用可能滞后一帧的组合快照。

- #826：同时间轴两行歌词的“首行原文、次行翻译”输入顺序规则只在不存在可识别发音/罗马音伴随行时启用；含假名、拼音或罗马音注音的两行歌词仍按发音行合并。

- #827：自定义分类严格按实际标签键分类；键为 DATE 时只读取 DATE，键为 YEAR 时只读取 YEAR，不再共用合并后的年份显示字段。内置「年份」分类行为不变。

- #828：修复顶栏模糊效果为「关闭」时，跳转播放来源定位当前歌曲会先定位、随后在吸附功能条高度测量完成后再次下移并表现为跳动的问题；自动定位现在等待信息栏/播放控制条高度就绪，并按统一目标顶部净空执行，来源跳转与右下角悬浮定位按钮的最终位置保持一致。

- #829：修复网易云链接跳转选择「网页」，或专辑评论/MV评论使用原生评论界面时被新版不透明应用根内容盖住、无法打开的问题；全局网易云网页与原生评论面板宿主现在移动到应用根内容之后组合，恢复显示在最上层。

- #796：「元数据编辑软件」「歌词打轴软件」「查看频谱软件」设置升级为可多选、可排序的底部面板，移除「每次选择」下拉项；旧版每次选择迁移为全部启用，旧版固定应用迁移为仅启用该应用。运行时仅启用一个应用会直接打开，启用多个应用则按用户排序弹出选择菜单。三类工具共用全局自定义应用列表，可填写显示名称、应用包名与类名，并按类别选择覆盖当前任务栈、新建独立任务栈或新建独立任务栈且退出不留最近任务卡片；非沉浸播放页长按对应快捷操作打开同一设置面板，配置纳入备份恢复。

- 修复设置、排序、来源、评分等 OS4 玻璃下拉弹层不在对应条目或按钮位置弹出的问题；弹层窗口现在固定在应用窗口原点，菜单面板可正确按锚点坐标落位。

- #809：修复艺术家/专辑详情页（歌单页同步）扁平模式下吸附的信息栏、继续播放条与顶栏之间存在缝隙并透出下方列表/模糊采样的问题；共享小顶栏高度改按 Miuix 实际 52dp 内容行计算，吸附层现在与顶栏底边精确对齐。

- #808：统一全应用侧边滚动条与字母索引的几何规则：两者使用一致的顶部/底部间距，底栏展开高度会在迷你播放条存在时记录为稳定避让值，底栏收起/展开过程中索引长度与位置不再变化；音乐库字母索引补齐真实顶栏（含信息条/搜索行）顶部避让，详情页附着在顶栏下方的信息栏、播放全部与继续播放条继续计入避让范围。

- #793：优化顶栏模糊为「关闭」时的艺术家详情页滚动联动（沉浸模式专辑页同步）：顶部初始透明，继续上滑后头图中的艺术家/专辑名先渐隐，随后名称在返回按钮右侧渐显；沉浸头图完全滚出顶栏区域后顶栏背景继续渐显。艺术家页歌曲信息栏与继续播放条在顶栏底部到达其顶部时吸附到顶栏下方，不再被顶栏覆盖；艺术家页第一排「作词家/作曲家/编曲家/制作人/网易云歌手页/艺人百科」跳转按钮恢复旧版主题色浅胶囊样式，与第二排内容标签按钮明确区分。

- #794/#795/#806/#807：优化顶栏模糊为「关闭」时非沉浸专辑页与歌单详情页的上滑顶栏表现。顶部初始保持透明，封面被顶栏覆盖过程中背景按比例渐显，封面完全覆盖后背景完全显示；专辑名/歌单名在标题文本本身被顶栏完全覆盖后立即显示到返回按钮右侧。专辑的排序信息栏与继续播放条、歌单的播放全部与继续播放条会在顶栏底部到达其顶部时开始吸附在顶栏下方，继续上滑不再钻入或被顶栏覆盖；吸附层高度同步参与侧边索引避让。高斯/渐进模糊模式恢复 1.3.1-r 旧版顶栏表现，不启用上述透明渐显与新标题时机。

- #789/#790：修复搜索结果跳转艺术家/专辑详情并返回后滚动位置被空结果列表钳位、以及关闭搜索后原列表位置丢失或固定到前排的问题。搜索前条目数现在可跨详情页导航恢复，搜索结果会等内容重新加载后重新应用返回前位置；音乐库、各分类页与详情页共用该修复。

- #791：音乐库双击回顶热区不再包含状态栏，仅从顶栏 56dp 内容行开始；首页顶栏标题与按钮间空白区域也支持双击回顶。

- #805：字母索引条顶部同步避开真实顶栏与扁平模式信息栏/搜索行：艺术家、专辑、元数据分类与歌单列表改用实际顶栏总高度，专辑/歌单详情页在功能条吸附后还会动态增加吸附层高度，首字母不再压到信息条下缘。

- #792：侧边滚动条顶部改用真实顶栏高度（含搜索栏、扁平模式信息栏等 bottomContent），专辑/艺术家/元数据分类页不再被顶栏遮挡；底部改为跟随实测迷你播放条/底栏总高度动态避让，详情页移除重复手写底部留白。滚动条可见时点击轨道可直接跳转到对应位置，按住滑块拖动仍从原位置相对移动；隐藏后屏幕边缘依旧不拦截触摸。字母索引条同步避开底部播放条/底栏。

- #798：修复顶栏模糊效果设为「关闭」时，音乐库、歌单/歌单详情与设置页搜索框旁的圆形「关闭搜索」按钮仍继续采样模糊的问题；关闭模式下改用无模糊的实体圆形回退样式，高斯/渐进模式保持原玻璃效果。

- #784：顶栏背景样式新增「无效果 / 高斯模糊 / 渐进模糊」三态设置（外观与主页 → 主题）。选择「无效果」时顶栏恢复 g654c242e 时代的平面显示，艺术家/专辑/元数据分类页重新显示「n 位艺术家 · 排序」固定信息栏（含随机播放按钮），标题不再内嵌数量；音乐库「随机播放 · 歌曲数 · 排序」摘要行在扁平模式下粘性固定在顶栏下缘不再随列表滚走，模糊模式下保持滚入采样区不变。修复 Miuix rc01 底部面板头部布局：标题栏改为悬浮覆盖后内容未应用头部高度 padding，导致音质筛选等面板标题/重置按钮与内容行重叠。各列表页侧边滚动指示条统一避开实测顶栏高度（修复硬编码 72/80/88dp 或完全未留白导致的被顶栏模糊折叠/遮挡问题），展开搜索或扁平模式信息栏增高时同步下移。

- #782 / #783：修复关闭搜索后原页面滚动位置丢失或回到顶部——关闭搜索会清空搜索词，但列表反过滤是异步重算的，页面滚动容器在内容恢复前的几帧内附着到只有几条结果的短列表上被钳位到顶部。现在搜索开启时快照条目数，内容恢复到该数量之前保持搜索容器附着，页面滚动位置不再被销毁；音乐库 pinch 双列表通道同步接入同一保护。覆盖音乐库、艺术家/专辑分类与详情、元数据分类与详情、歌单列表/详情、文件夹层级/详情/歌单、最近播放与库分析等全部搜索页。

- 音乐库列表页顶栏统一 OS4 渐进模糊与悬浮玻璃圆按钮：专辑、艺术家及年份/流派/作曲家/版权等元数据分类页标题显示数量，随机播放移入顶栏并移除原副标题统计行；页内搜索收纳进顶栏下缘。顶栏系统返回区/状态栏不再额外叠加一层页面 padding，文件夹详情页自制标题栏改用共享顶栏，艺术家详情页顶栏直接采样封面与列表内容；透明页面上的渐进模糊只保留轻量蒙层，列表页 Scaffold 也不再额外刷一层不透明 surface，避免把首页流光/壁纸盖成实心白/黑底；首页顶栏同步改为覆盖式采样结构，内容会像专辑等页面一样滚入顶栏模糊区。艺术家跳转胶囊、元数据详情「歌曲/专辑」胶囊与在线搜索加载更多按钮改为 OS4 中性色，LX/MusicFree 搜索框左侧来源按钮改为搜索页同款黑白小胶囊，随机播放图标改为首页同款 shuffle 图标；音乐库 pinch 缩放手势及过渡期间会临时屏蔽左右滑动切换标签页。修复「新增歌单」对话框底部多余空白，扫描设置页扫描按钮按压轮廓改为圆形。

- 顶栏渐进模糊与液态玻璃改为强制启用的 OS4 基础表现，移除两个外观开关；音乐库、文件夹层级、扫描/SMB/WebDAV、LX/MusicFree/网易云/音源插件搜索页，以及实验性、文件音源、歌词字体、性能诊断、音源插件、传输音源、远程服务器等设置二三级页统一接入页面内容采样与玻璃圆按钮。LX/MusicFree 与在线搜索输入框改用 OS4 玻璃搜索胶囊；横屏/平板上进入设置二级、三级页和关于页时保留侧边导航栏，并继续高亮设置入口。听歌热力图单元格改为正方形，音乐回忆年份选择由底部弹层改为 OS4 玻璃下拉列表。歌单列表/详情页移除外层重复状态栏 padding 并接入内容采样，修复状态栏与顶栏分裂；手机横屏封面布局的当前歌词焦点上移 24dp，不再贴近下半屏。

- 听歌热力图改为 GitHub 贡献墙式近 90 天小方块；音乐库「随机播放 · 歌曲数 · 排序」摘要行与歌单列表/详情内容改为随列表滚入顶栏采样区，顶栏渐进模糊不再被固定摘要行挡住。设置页与音乐库搜索固定在顶栏下缘悬浮显示，取消按钮改为 OS4 玻璃圆形 X 并同时关闭输入法；歌单页搜索沿用同一逻辑。「歌词样式」说明改为准确描述播放页/歌词页歌词显示；Spotify Canvas 现在读取真实视频宽高与旋转信息，只在竖向比例合适、长边不超过 2560px 且与屏幕比例接近时才铺满播放页，比例异常或过大的 Canvas 留在普通封面位，避免全屏视频遮挡歌词。

- 适配 Android 17（API 37）本地网络权限：首次启动在存储权限后链式请求「本地网络」访问权（ACCESS_LOCAL_NETWORK）,SMB/FTP 音源与 DLNA 投放不再因系统默认拒绝而连接失败；弹窗只出现一次，拒绝后不再反复打扰。

- 「查看频谱」外部频谱应用由 Hearusy Spectrum 更换为 Salt Audio Analyzer(v0.1.0,沿用音频文件直传打开方式)。

- #766：修复 12 声道等超过 8 声道的音频走 FFmpeg 解码时崩溃（`frame->data` 只容纳前 8 个声道平面，9 声道起的指针在 `extended_data` 中，`swr_convert` 读到无效地址）；同时输入布局改为逐帧 `frame->ch_layout` 并在声道参数变化时重建重采样器。
- #780：修复部分机型（如 vivo）MediaStore 不返回时长导致本地歌曲时长不显示：标签/流读取现在带回时长（含 WAV 格式推算），缓存中时长为 0 的歌曲会在深度扫描时重新补齐。
- #760：专辑合并策略全链路修正——缓存恢复前同步读取合并字段与大小写规则，避免冷启动先按默认字段分组而造成专辑张数异常、封面丢失或详情页为空；策略修改后即时生效（无需重启），内置「专辑」分类块跟随全局策略，自定义专辑分类始终使用自己保存的合并字段。
- #698：音乐回忆、备份与队列体验扩展——听歌时长/播放次数排行卡片新增箭头进入独立排行页（最近7天/1个月/3个月/半年/1年/全部时间可选，条目点击播放），排行页与听歌日历顶栏齿轮可配置记忆卡片范围与数量（3~30）；长期偏好展示前3名常听歌手/专辑/曲风并可跳转详情，听歌历史与排行榜条目可直接播放；修复日历第一行与第二行间距。海报墙「全屏歌词播放」剧场模式加入播放页操作菜单。WebDAV 备份设置重排并新增备份/恢复内容项选择，手动与自动备份均按所选内容打包，在线艺术家封面归入「壁纸与图片素材」；新增「记住播放列表滚动位置」；星级筛选「全部评分」更名「未评级」并在无未评级歌曲时隐藏；修复单曲循环被交叉淡出提前截尾以及淡出开关未接入服务的问题。
- #776：新建歌单（两处）、重命名、修改时间、关联文件夹歌单等弹出输入框延迟唤起输入法并全选已有文字，避免弹窗动画与键盘争抢焦点。
- #777：设置、音乐库、各分类页与详情页的页内搜索结果改用独立滚动容器——等价于打开新的搜索页面，滑动搜索结果不再污染原页面的浏览位置，从结果页返回时搜索词与结果位置一并恢复。
- #778：全局搜索页通过底栏滑动/点按切走再切回时记忆选中的标签与滚动位置；通过系统返回键离开（回到首页或其他底栏页）后再次进入则回到顶部与默认标签，遵循 #161 的返回语义。点选搜索历史不再强制切回「全部」标签，保留当前所选分类。
- #781：歌词显示、定时关闭与音乐回忆批次——播放页歌词新增「当前行歌词位置」「歌词行垂直位置」「当前行未逐字歌词透明度」「非当前行歌词透明度」（0.1% 步进）与「逐行歌词逐字化」；桌面悬浮歌词新增「主歌词对齐」，桌面/状态栏逐字抬升与播放页统一为约 2dp 弹簧微升，并修复开头空白歌词行首词不亮。定时关闭面板改为左右分栏，可直接选择播放队列歌曲作为停止点；音乐库大封面网格显示收藏/评分徽章，副标题改为「艺术家 · 专辑」，「列表评分显示为星星数」移至「外观与主页 → 列表与搜索」。音乐回忆排行新增最短播放时长筛选与每屏 50 条分页，听歌日历日详情与「听歌历史」卡片支持统一排序方向切换。
- OS4 / HyperOS 4 界面迁移批次：新增并默认启用「HyperOS 4 悬浮」胶囊底栏（Miuix Glass 导航胶囊、跟手玻璃指示器、独立搜索圆钮），底栏样式命名同步整理；收缩态迷你播放条、侧圆钮与搜索坞统一 54dp 高度和 16dp 水平边距并与胶囊对齐，选中气泡在左右滑动过半时跟随手势移动。顶栏强制使用液态玻璃效果（强渐进模糊带与独立玻璃圆按钮）；全局返回按钮换用 HyperOS 4 ChevronBackward 细箭头，嵌入式搜索栏改为玻璃胶囊；排序、来源、评分、库分析、批量编辑、在线源、设置下拉与更新渠道选择改用 OS4 玻璃弹层；对话框与底部面板换用 Miuix Glass / GlassBottomSheet；艺术家页、最近播放等分段标签换成中性白/玻璃胶囊。

- Miuix 与液态玻璃管线升级：组件连续同步至 ac0af467、main `9d4b9c85` 并升级到 0.9.5-beta04，新增 GlassNavigationRail/GlassNavigationIndicator/NavigationRailInteraction 等组件并将 blur 管线迁到 BackdropPipeline；顶栏液态玻璃按钮按 GlassTopAppBar 上下文协议重做（统一 44dp 圆、pured-thin 材质与 bloom 描边），OS4 悬浮底栏换上新的玻璃导航条，玻璃弹层按窗口坐标对齐；迷你播放条液态玻璃新增按压高光，上滑进入播放页保留约 24dp 展开死区，并修复非展开式小顶栏动作按钮不显示的问题。

- OS4 玻璃交互与渲染修复：玻璃下拉菜单恢复系统预测性返回；修复渐进模糊 + 液态玻璃圆按钮的背景采样错位、首页回滑重影和滚动残留帧；开启首页流光时先去除色相再供底部面板采样，封面颜色不再染到面板；液态玻璃底栏上滑形变、页面背景采样与播放页内容淡入过程按 OS4 参考效果对齐。
- 歌词一致性修复：远端（Subsonic/Navidrome/WebDAV）歌词遵守与本地一致的来源优先级，内嵌 TTML 与外置歌词文件先于服务器默认纯文本歌词返回；冷启动恢复播放时先等歌曲身份稳定再提交歌词与通知封面，不再短暂显示曲库第一首的歌词，并清理歌词页可能永久停在「正在加载」的边界路径；「末尾长音过渡动画」可选保持拉长或即停（播放页与桌面悬浮歌词同步）；带开始/结束时间的逐行歌词在「逐行歌词逐字化」关闭时保留逐行高亮，只有开启后才合成逐字扫字。
- 音源插件管理页调整：未声明登录方式的插件不再显示账号入口，账号与删除改为 Miuix 图标按钮，启用/停用改为卡片右侧开关。
- 音源插件支持导入 zip 压缩包：文件或 URL 导入时自动识别 PK 压缩格式，逐个校验并安装包内所有 .js 插件；官方插件仓库 Release 附带打包好的 zip。
- #727：逐字与桌面歌词批次——修复播放器位置抖动导致逐字渲染时钟回退/闪烁（小于真实 seek 阈值的抖动最多回退 600ms）；桌面歌词统一与播放页一致的 1.18× 行高，注音恒在原文上方、翻译恒在下方并保留缺行占位，超宽内容按行时长横向滚动且保留逐字卡拉OK动效；新增当前行垂直位置、桌面歌词未唱透明度、光晕强度、非当前行透明度与未唱词透明度设置。开头空白歌词行横向拖动改为在进度条上预览时间、松手一次跳转，同时拆成顺序定时的逐词/逐字块，播放页、桌面与状态栏歌词呈现一致。
- 新增账号型音源插件系统：用户自备 JavaScript 音源脚本（QuickJS 沙箱执行，与主程序完全分离），登录后可像网易云一样作为音乐库来源，支持 Cookie/扫码/免登录三种登录方式、收藏与歌单同步、搜索、延迟解析播放、歌词、最近播放、每日推荐、评论（浏览/楼层/点赞/回复）、MV 与音质信息。入口：设置 → 音乐库与扫描 → 音源插件管理。`plugins/` 目录附带契约模板与五个参考实现（含本地联调桩）：酷我、酷狗、QQ音乐、咪咕（免登录）与汽水音乐（扫码/Cookie/免登录）。沙箱 HTTP 新增 `followRedirects:false` 选项与多值 `Set-Cookie` 扁平化，供需要读取 302 跳转地址或扫码登录态的插件使用。
- #733：音乐库筛选面板可以筛出重复歌曲，并可一键去重删除多余条目。
- #735：切换随机/顺序播放改为一次性应用目标队列，千级歌曲列表下不再逐渐卡顿或卡死，当前歌曲与播放进度保持不变。
- #737：全局搜索底部的「已加载全部结果」改为所有结果源都加载完成后才显示。
- #738：各页面列表条目的置顶标记移到标题最后一行文字末尾。
- #739：自定义分类卡片高度比例恢复 x:257，右侧图片改为 183:232，按专辑数排序时副标题显示「n 张」，减小标题左边距。
- #740：自定义分类列表样式副标题由「n 张参与专辑」改为「n 张专辑」。
- #741：从分类页返回首页时可靠恢复此前滚动位置；即使首页包含大量功能块、内容仍在异步增长，也会持续重试到目标位置，不再因滚动值被中途钳制而停在半路。
- 新增 2 种播放页样式：黑胶唱机、卡片扇形（设置 → 外观与主页 → 播放页）。
- #722：专辑、艺术家、分类和文件夹的列表条目把置顶标记放到最后一行文字末尾。
- #723：自定义分类卡片标题最多四行，标题和歌曲数作为一组垂直居中，歌曲数显示为「n 首」。
- #724：每个自定义分类可以单独选择列表或卡片，并决定详情页是否显示专辑标签。列表封面为圆角方形。
- #726：自定义分类和艺术家传记匹配规则的添加按钮移到列表顶部，新增或编辑后的条目排在最前。
- #729：文件夹层次结构每一级右上角增加关闭，回到首页并清空该层导航；下次从首页进入时打开文件夹根目录。
- #730：全局搜索或筛选加载完成后，结果列表底部显示「已加载全部结果」。
- #721：Spotify Canvas 铺满整个播放页。Canvas 设置和播放页右上角可以在数秒后自动收起标题与控制，点按画面恢复。
- 检查更新在 64 位设备上优先下载 arm64 包。部分系统把 32 位 ABI 列在前面时，不再自动下载 armeabi-v7a。
- 歌曲信息增加制作人、版权、语言，以及文件里的其他标签。这些字段和原有字段都可以在「外观与主页 - 歌曲信息」里显示、隐藏和排序。空字段仍然不显示。
- 播放页进度条下方的音质标签默认去掉和播放按钮一样的半透明轮廓，只留文字。设置 → 外观与主页 → 播放页里可以重新打开「音质标签轮廓」。列表里的音质标记不变。
- 竖屏播放页的 MV 点全屏后继续显示视频。歌词改由麦克风按钮打开，不再盖住画面。
- 长按首页「听音乐」打开音乐来源菜单，选项与音乐库星级筛选同一类弹出列表。
- #229：当前播放列表的拖拽排序按钮改为长按后才可拖动，误触滑动不再误排序（其他列表不受影响）。
- #742：全局搜索结果滚动时持续收起键盘并清除残留焦点；输入框持有光标、焦点残留或弹层抢占时，输入法不再反复弹回。
- #743：各页面右上角搜索按钮唤起的输入框遵循「进入搜索页自动弹出输入法」开关。
- #720：底栏跨多页切换直接平滑过渡到目标页，不再依次闪现中间页面。
- #728：读取 PRODUCER 标签新增「制作人」分类，与作曲家全链路一致：首页磁贴、底栏、桌面快捷方式（新图标）、搜索与最近播放标签页、专辑/艺人/分类/歌曲信息跳转、详情页区块、内置元数据编辑器，以及艺术家分隔符与「不拆分」名单；制作人图片沿用艺人图优先、再按专辑封面回退的规则。
- 分类批量修改扩展：作曲家、编曲家、作词家、制作人分类也支持批量写入，并可附加作曲与歌词字段；输入框支持 <TAG> 占位符按歌曲替换，例如 <ARTIST> 写入每首歌的艺术家、[00:00.000]作曲：<COMPOSER> 写入歌词前缀加作曲家。
- 海报墙全屏歌词新增「流岚」样式：歌词纵向层叠，当前句居中逐字点亮，上下句随距离模糊、淡出、缩小，整列以弹性动画跟随播放进度（自研实现）。
- 新增 3 种播放页样式：胶卷（电影胶片队列 + 时间码 + 字幕式歌词）、电波（示波器网格 + 合成波形 + 进度环唱片盘）、杂志（浅色纸面排版 + 衬线标题 + 页码进度）（设置 → 外观与主页 → 播放页）。
- 桌面小部件的歌词/进度/封面更新改到后台串行线程执行，不再在主线程做 AppWidget binder 同步调用（此前实测单次阻塞可达数秒，极端情况超一分钟）。
- 文件夹歌单详情页的歌曲/文件夹聚合改到后台线程计算，不再在每一帧重组里做全库 × 文件夹的过滤，大曲库下进入与刷新页面不再卡帧。
- 黑胶唱机页唱片高光改为柔和扫掠渐变，盘面不再被亮块分成几节；标题行重复的播放/暂停键换成播放模式与队列图标，按钮大小统一。
- 黑胶唱机与卡片扇形页补上歌词区（当前句 + 下一句淡显），不再只有一句或空着。
- 主题播放页（黑胶/扇形/胶卷/电波/杂志）进度条填充色改用高对比前景色，封面取色与底色相近时不再看不到已播进度。
- 主题播放页补齐 MV 能力：主封面位可显示 MV 画面、MV 切换钮与全屏按钮，进入全屏 MV 与默认页一致。
- 「首页显示项目」改为真实三级导航页（复用已有的 `settings_home_display` 路由），进入/退出走系统标准页面转场，不再是原地无动画交换。
- 排序下拉框中点击已选中字段切换升/降序时弹框保持打开，方向切换原地可见；选择其他字段仍自动关闭。
- 底栏收缩态下左右滑动切换主页 tab 不再自动展开底栏（无纵向滚动介入时保持用户滚动留下的收缩状态）。
- 修复「音乐库与扫描 → 自动扫描本地歌单文件」等开关在进入三级页返回后从关闪到开的问题：设置页 200+ 处 DataStore 采集改为以最近一次真实值为种子，开关在页面重组时固定在真实状态不再闪动。
- 修复「首页显示项目」进入时没有任何过渡动画的问题（该页为原地交换而非导航）：现在进入时内容从右侧滑入、退出返回时从左侧滑回，并带轻微淡入。
- 音乐库「音质与格式筛选」面板去掉底部「重置/完成」两个大按钮，改为标题栏左上角重置（回退箭头）、右上角完成（√）。
- 屏蔽文件夹列表顶部新增「手动添加屏蔽文件夹」，点击弹出与设置一致的编辑面板（左上 × 右上 √），手动输入文件夹路径即可加入屏蔽。
- 默认应用图标换回蓝色渐变底的音符图标；二次元图标保留为可选样式（设置 → 外观与主页 → 应用图标）。「传统」选项与原版为同一音符资源，已并入原版，存量选择自动迁移。
- 主题播放页（黑胶/扇形/胶卷/电波/杂志）进度条加 24dp 横向边距，不再贴到屏幕两侧。
- 隐藏状态栏且保留占位时，沉浸封面向上覆盖状态栏区域、画面顶到屏幕边缘，下方控件仍保留内缩。
- #742 修复：搜索页的自动聚焦只在进入或显式恢复查询时触发一次；页内横向翻页手势令页面激活态短暂翻转时，输入法不再在滑动结束后弹回（上下左右滑动均不再弹出输入法）。
- 修复快速连续切歌或切回上一首时，播放页和进度条停在上一首的问题。
- #745：从 Deeplink、桌面快捷方式、ShortCut 跳转后按返回，回到跳转前所在的页面，不再回到底栏主页；从快捷方式打开搜索页时，悬浮底栏左侧的圆形按钮同样返回跳转前页面。
- #748：列表条目的置顶标识不再占用标题宽度，无论标题多长都不压缩；末行文字放不下时文字末尾淡出、标识停在行尾，不与文字重叠，仍在最后一行末尾。
- #750：从 Deeplink、桌面快捷方式、ShortCut 跳转后按返回，回到跳转前页面时记住之前的滚动位置，不再回到顶部。
- #751：自定义分类允许添加重复的标签键，同名同键的多个分类可以并存，各自独立设置列表样式、分类合集与专辑合并策略。
- #752：设置 → 音乐库新增「专辑合并策略」：专辑名必选，可再勾选专辑艺术家、艺术家、作曲家、发行时间，所选字段全部相同才算同一张专辑；默认专辑名加专辑艺术家，只影响默认「专辑」分类，改动即时生效、不重新扫描。
- #753：「自动下载艺术家图片」改为「自动缓存艺术家图片」，设置为「从不」时不再自动下载；搜索图片页点「保存图片」改为跟随「艺术家图片保存路径」，不再写入缓存路径；「艺术家图片缓存路径」默认改为应用内部存储（/storage/emulated/0/Android/data/com.ella.music/files/artist_images/）。
- #754：艺术家图片搜索结果显示图片分辨率；「所有」标签页按搜索词匹配程度加来源优先级综合排序；支持 deeplink：`halcyon://artist-image-search?source=%s&keyword=%s`，source 可取 qq、netease、kugou、kuwo、spotify、last.fm。
- #755：关闭「播放页显示收藏按钮」后歌词页收藏按钮同步隐藏，标题副标题右端补上空出的位置；新增「副标题滚动」开关，同时控制播放页与歌词页过长的歌手名；「标题滚动」开关同样作用于歌词页歌名。
- #756：音乐库页长按迷你播放条定位当前歌曲不再有明显延迟；进入全局搜索页自动弹出输入法不再有明显延迟。
- #744：自定义分类新增「分类合集」模式：填写「合并分类项名称」和「合并分类项」，两栏按行一一对应，成员之间用顿号或逗号分隔（如 `国语流行、华语流行、Pop`）。开启后分类页只显示合并项，点进去显示其中所有成员的歌曲。
- #749：标签为艺术家、专辑艺术家、作词、作曲、编曲、制作人、流派的自定义分类，可以关闭「应用自定义分隔符」，关闭后该分类不再使用「不拆分」名单和自定义分隔符。标签为 ALBUM 时可以选专辑合并策略：专辑名、专辑艺术家、艺术家、作曲家、发行时间，默认是专辑名加专辑艺术家，所选字段全部相同才算同一张专辑。以上都不影响默认分类。
- #746：新增「搜索图片」，入口在艺术家、作词家、作曲家、编曲家、制作人分类长按「更多操作」，以及艺术家详情页查看大图时「保存图片」左边的按钮。打开后是独立的艺术家图片搜索页，「所有」和各来源标签按「艺术家图片来源优先级」排序；点结果可以查看大图，保存路径跟随「艺术家图片保存路径」。
- #747：播放页快捷操作：长按「播放模式」选列表循环、单曲循环、随机或顺序（顺序是否出现跟随「取消顺序播放模式」开关）；长按「收藏」添加到歌单；长按「更多操作」打开播放页竖向操作菜单设置；长按「上一首」设置上一曲是切歌还是重放；长按「暂停」设置暂停时的切歌行为；非沉浸模式下长按进度条上方的「歌曲信息 / 查看频谱 / 编辑元数据 / 歌词打轴」打开对应设置。设置新增「播放页显示收藏按钮」「标题滚动」「点击歌曲名跳转专辑」三个开关。
- 新增「艺术家艺术字目录」（设置 → 封面媒体）：目录中若存在与艺术家同名的图片（如 `艺术家名.png`），艺术家页的名称文字会替换为该艺术字图片显示，效果类似 Apple Music 的艺术家艺术字，可配合 AM++ 下载的艺术字使用。
- 新增「专辑盒效果」开关（设置 → 封面媒体，默认开启）：专辑详情页的封面显示为立体的实体 CD 盒，带书脊、厚度与投影，点击翻开盒盖露出碟片，再次点击合上，长按仍可查看大图（自研实现，不含 Salt Player 代码）。
- #758：「自动缓存艺术家图片」设置为「从不」后，冷启动首帧仍可能触发一次自动缓存——收集设置的初始值被放宽为「仅 Wi-Fi」造成的竞态已修复，「从不」现在从第一帧就生效。
- #757：艺术家图片搜索的网易云源结果显示分辨率（URL 没有尺寸参数时自动升级为 1000y1000 大图）；配置 Last.fm API Key 后，Last.fm 标签返回多个尺寸的图片候选，不再只有最大一张，网页抓取仍是兜底。
- #759：播放页关闭「显示收藏按钮」后，标题与副标题右端与封面右端对齐——补齐非居中标题行遗留的 230dp 宽度上限。
- #544：歌单与文件夹歌单详情页顶栏，标题文字到右侧按钮的间距改为按实际按钮宽度预留，不再按写死值留出大块空白，间距与文件夹详情页一致。
- #750（重做）：分类详情页、文件夹详情页被 Deeplink/快捷方式打开的页面覆盖后返回，滚动位置经返回栈 savedStateHandle 兜底恢复；分类详情页列表状态同步改为可保存。
- 新增「在线歌曲下载路径」（设置 → 封面媒体）：默认各在线源写入各自内置目录（网易云 Music/Halcyon/NcmOfflineSongs、LX Music/Halcyon、MusicFree Music/MF）；选自定义存储目录（SAF 授权）后，网易云、MusicFree、LX 的歌曲下载统一写入所选文件夹，文件名冲突自动改名不覆盖。
- 修复顶栏按钮重叠：#544 的标题间距改动误把右上角操作按钮叠成一层，已还原为横向排布，同时保留按实际按钮宽度预留标题间距。
- 新增「播放模式加入播完停止」开关（设置 → 播放，默认关闭）：开启后播放模式选项里多出「播完停止」，选中后当前歌曲播完自动暂停（单次生效，单曲循环模式下也能在播完时停下，不再多放一遍）。
- 淡入淡出增加智能过渡：默认淡入点落在唱词中间时，自动顺延到该句结束边界再起淡；同专辑同碟的连续曲目（N → N+1）直接走无缝衔接不再交叉淡化；无歌词时仍由波形包络兜底快速交接。
- 水波纹播放页样式移除（竖屏页面与横屏流动效果一并下线，相关设置项同步删除）。
- 播放页歌词区改为多行居中：横屏封面流显示上/当前/下三行，黑胶唱机页歌词区在顶部留白带内垂直居中、最多显示上下共四句。
- 海报墙堆叠卡片修复：左右滑动换牌不再触发切歌，非正在播放的卡片不再闪出歌词与播放控制界面，只有真正在播的卡才进入播放态。
- 海报墙全屏歌词效果按公开参考整体重写（自研实现，未使用 Folia 代码）：「回环」改为整句沿倾斜椭圆轨道环绕推进、当前句居中放大；「时计」为齿轮钟盘 + 弧线排布歌词；「凝彩」把当前句切成 2~4 词分镜，逐镜切换双色/灰阶色块并带反色双通道；「商籁」为印刷版框 + 超大描边首字母 + 胶片颗粒/半调 + RGB 偏移；「绘光」保留光场词回声与逐字点亮。
- 专辑盒效果从专辑详情页移到「介绍」页：专辑页封面恢复普通圆角封面；介绍页封面在开关开启时显示为可开合的实体 CD 盒，点击翻开盒盖查看碟片，长按仍可查看大图。
- 修复关闭收藏按钮后播放页标题/副标题右端与封面右端差 18dp 不对齐的问题：无尾随操作按钮时不再预留按钮空隙（#759）。
- 修复从播放页跳转到当前路由同名的页面（如专辑→同路由专辑）时播放覆盖层不收起、看似无法跳转的问题：导航效果改按路由与返回栈条目双键触发（#761）。
- 迷你播放条左右滑切歌时，副标题预览目标歌曲名并以主题色高亮（#762）。
- 艺术家图片源不再人为压低分辨率：网易云图片去掉 param= 尺寸参数直取原图，Last.fm 各尺寸候选不再统一改写为 770x0 而互相去重；Last.fm 在 API 无图或未填 key 时回退抓取艺术家公开页的 og:image 与内联图片（#764）。
- 详情页返回恢复滚动位置扩大到专辑页、艺术家页、歌单页、文件夹歌单页（歌曲/文件夹两个列表分别记忆），不再只有元数据分类页生效（#750）。
- 专辑盒改为双轴全向 3D 倾斜跟手：手指任意方向拖动整盒实时旋转（过界橡皮筋），松手弹性回正；点按开合盒盖不变。
- 首页顶栏不再整体下沉到状态栏下方：模糊带直接延伸到屏幕顶端，消除与状态栏区域的割裂与采样错位重影。
- 切歌不再闪默认封面：封面模型解析期间继续沿用上一张已解析封面，新图解码期间保留上一张成功绘制的画面（播放页封面、黑胶碟心、封面大图等全部生效）。
- 应用图标恢复 1.3.0 样式；「传统样式」选项重新使用独立图标。
- #750 分类详情页滚动恢复补全：流派/年份/作词家/作曲家/编曲家/文件夹/自定义分类详情页与文件夹歌单页经 Deeplink/快捷方式跳转返回后回到原滚动位置（此前列表异步加载未就绪时恢复请求被钳到顶部）。
- 海报墙堆叠滑动换牌不再闪出旧卡：换牌后新卡在隐身状态下归位再淡入，替代原来的偏移量瞬移归零；播放页流光背景切歌不再闪——流动时钟改为真正进程级连续、容器底色 400ms 过渡、新旧渲染帧 220ms 交叉淡化。
- 专辑盒支持跟手拖动：介绍页的实体 CD 盒可横向拖动实时翻转盒盖，松手按开合角度弹簧吸附到开/关，点按开合与长按大图保持不变；「流光效果」选项 OS1 更名「禁用」（该项本就关闭流光动效）。
- 批量修改重做（#725）：新增「保持修改时间」（写回后恢复文件 lastModified，不打乱按修改时间排序）与「部分替换模式」（字段拆为「匹配/替换」双栏，只在命中片段内替换）；字段支持清空保存、混合值显示 <keep> 占位不动则不改、预填共同交集，并可从该分类歌曲的既有值中选择；专辑页与艺术家页长按菜单新增批量修改入口（专辑 11 项字段、艺术家 3 项），作曲家限改作曲/艺术家/专辑艺术家、编曲家/作词家/制作人限改自身字段，自定义标签追加标准字段集；「搜索图片」「批量修改」移至「永久删除」上方，并同步移植到全局搜索分类结果的长按菜单。
- 交叉淡入淡出（开关、时长、曲线）从「音频」移到新增的「设置 → 实验性功能」页，设置搜索索引同步指向新位置。
- #732：MusicFree JS 适配层整体重写——补齐 CryptoJS（AES/DES/3DES/RC4、HMAC、PBKDF2、EvpKDF、OpenSSL 格式）、fetch/XMLHttpRequest、Buffer/btoa/atob、URL/FormData、node crypto/path/util/events 等 shim；Promise.race+setTimeout 的插件写法可正常超时；AsyncStorage/localStorage 落到应用内持久化，插件 token 不再每次调用丢失。
- #765：播放页长按歌手名直接打开「自定义艺人及创作人员分隔符」设置面板；「点击歌曲名跳转专辑」开关同步作用于歌词页歌名。
- 修复专辑盒点按无法翻开：双轴倾斜改造后点按仍走「就近吸附」逻辑，盒盖永远停在原状——点按改为直接开合取反，碟片内页恢复点击翻开。
- 新建歌单改为对话框：全部六处「新建歌单」入口（艺术家页、分类详情、文件夹详情、歌曲更多菜单、首页选择面板、歌单页）由底部面板改为居中弹窗。
- #767：流派、年代、作词、作曲、编曲、文件夹、文件夹歌单和自定义分类详情页，从歌曲「更多操作」进入艺术家或专辑再返回后，恢复离开前的滚动位置。
- #768：设置里的专辑合并策略只影响内置专辑分类。自定义专辑分类始终使用自己保存的合并字段，包括默认的「专辑名 + 专辑艺术家」，不再继承全局策略。
- #769：自定义分类按名称排序时显示右侧 A–Z 索引（名称倒序时索引反向）；按歌曲数、专辑数或时长排序时仍用滚动条。
- #770：播放页长按歌手名打开的分隔符面板显示设置里已保存的值。
- #771：批量编辑的整段替换框，以及部分替换的匹配框和替换框，都可以一键清空。「选择已有值」紧挨该按钮，并按离屏幕上下边缘的距离在按钮上方或下方展开，不盖住按钮。部分替换时选中的值填入替换框。匹配为 `<keep>`、为空或在所选歌曲里找不到，且替换不是 `<keep>` 时，退出保持并在保存时把该值写到每一首。音乐库、分类、分类详情、专辑、艺术家、文件夹、歌单和搜索的多选栏在「下一首播放」前增加「批量编辑」，可改标题、艺术家、专辑、专辑艺术家、发行时间、流派、碟号、作曲家、编曲家、作词家、制作人、版权、发行方、歌词，并添加自定义标签。专辑批量编辑在歌词上方增加版权和发行方。
- 播放页切歌流光不再闪：切歌间隙封面短暂为空的空窗期继续沿用上一张封面，流光组件不再卸载重建（横屏布局同步修复）。
- SMB 播放在缓冲写满或暂停后不再假死：空闲读超时以前会拆掉收包线程，下一次读取一直等在死会话上。服务器要求加密时会加密。SMB 3.1.1 协商遇到不认识的上下文时改走 SMB 3.0。普通共享不再跟 DFS 转介，目录列举不再卡在 IPC$ 查询上。
- #772：设置、分类、音乐库和分类详情里的搜索，打开一条结果再返回后保留搜索词和滚动位置。还在搜索页时按返回，仍然收起搜索并清空输入框。
- #773：左右滑动或点底栏切换页面时保留各自的滚动位置。系统返回落到首页时，离开的那一页下次再进从顶部开始。
- #774：内置元数据编辑器顶部增加「保持修改时间」，默认关闭并记住上次选择。打开后，标签和封面都写完再把文件修改时间和资料库里的修改时间改回去。每个输入框的标签固定在框上方，框内可以一键清空；改过之后右上角显示「撤回」，撤回到原值后显示「反撤回」。
- #775：全局搜索里专辑、艺术家、歌单和分类结果的长按菜单，补上分享、添加到歌单、添加到队列、下一首播放、添加桌面快捷方式和永久删除的图标，并改成和其他页面一样的卡片菜单：浅色是灰底白卡片，深色是黑底灰卡片。
- #779：设置页内搜索进入一条结果后按返回，回到搜索结果时保留之前的滚动位置，不再回顶；退出搜索模式后重新搜索仍从顶部开始。
- Last.fm scrobble 被服务端忽略时，日志现在打出 ignoredMessage 的原因码与说明（如时间戳超前、达到当日上限）；时间戳超前（code 4）或当日限额（code 5）导致的忽略保留在待发队列稍后自动重试，不再直接丢弃。
- LX Music 与 MusicFree 搜索页源卡片隐藏 URL（只在源管理页显示）、收紧垂直间距；名称下方显示脚本声明的版本号与作者，源管理行同步显示「版本 · 作者 · URL」。LX 源卡片新增运行状态行（绿点运行中 / 灰点检测中 / 红点失败）附已接入平台数 n/m 与平台标签；MusicFree 同样接入运行时检测，按声明能力列出「搜索 · 播放 · 歌单导入 · 歌词」标签。
- Miuix 升级至 0.9.5-rc01 并新增 miuix-glass-icons：全应用 348 处图标迁移至 MiuixIcons.Glass 玻璃图标集——46 个同名图标直接替换，无同名版本按语义映射到 Glass 变体；音乐库底栏图标按 OS4 规范改用 Music1，流派等入口保留普通 Music 音符。
- 玻璃组件库从 vendored 源码切换为 miuix-glass 0.9.5-rc01 maven 构件，删除 31 个内嵌拷贝文件，导航条、底部面板、弹层同步获得上游修复；顶栏玻璃按钮改为 Ella 自有实现，EllaGlassListPopup 改基于公有 GlassPopup。

- 修复排序、来源、评分、设置等玻璃下拉弹层点击后没有展开动画直接闪现、收缩也不朝触发按钮收回的问题：弹层窗口首次打开后常驻组合，展开/收缩弹簧每次打开真实运行，面板从触发按钮位置展开并收回。

- 艺术家图片搜索页输入框改为统一的 OS4 玻璃搜索胶囊（内置搜索图标、清空按钮、输入法搜索键提交），替换原先裸 TextField 加独立搜索按钮的组合。

- 艺术家详情页顶栏改为 Apple Music 式滚动联动：未滑动时顶栏在艺人头图上完全透明，渐进模糊/染色带此前即使未滑动也常驻遮住头图；现在模糊带只在头图上滑到顶栏区域时按比例淡入，扁平模式下使用同一滚动曲线。

- 设置向导整页对齐 MIUI 首次开机向导：背景为系统 Provision 原样移植的「流光」极光（进入时自标题扩散一轮光环，随后持续流动），步骤切换为同款 875ms 弹簧左右滑动。流光只在欢迎页与完成页（对应原版 Startup/Congratulation），中间步骤为纯色内页扁平卡片；每页自带右上「跳过」与居中标题块；底部按钮栏为左下「上一步」、右下「下一步」玻璃圆钮，欢迎页按原版居中放「下一步」并延迟淡入。完成页：无顶栏、「欢迎使用」标题、偏上「Halcyon」品牌字、底部整宽「立即进入」玻璃按钮；内页锁定浅色，首尾流光页为深色场景配白字，配色用 OS4 Provision 调色板（#998FEF 紫 + #98AAFA 浅蓝）。

- 歌曲「更多」底部面板中的歌曲信息卡片改为玻璃卡片，与面板内其他卡片材质一致。

- 性能：页面内容玻璃录制层改为半分辨率录制，滚动时 RenderThread 录制开销从约 4ms/帧降至约 1ms/帧，玻璃模糊观感不变。

- 「流光效果」设置现在只控制「关于」页的流光，设置向导不再受该设置影响（向导始终按自身逻辑使用 OOBE 流光）。

- 播放与歌词页背景选项「Apple Music」更名为「封面叠加」（含全部 10 个语言）。

- 修复首页长按「听音乐」时来源菜单从顶栏右上角弹出的问题，现在从左上角标题文字位置展开。

- 修复播放队列里「随机排序」在虚拟队列播放时点击无效的问题：虚拟模式下只重排展示队列并把虚拟当前索引指向移动后的条目，正在播放的解析曲目不受影响。

- 修复顶栏渐进模糊下沿把顶栏撑高、内容整体下移的问题：模糊带改为按上游方案以 scaleY 延展绘制，不再计入布局高度。

- 设置类底部面板的顶部关闭/确认按钮接入 GlassBottomSheet 头部插槽：未滑动时按钮裸露，下滑后出现玻璃圆底并随渐进模糊淡入；拖动排序/勾选条目卡片与「恢复默认」按钮改为玻璃卡片。

- #832：修复「重进应用后重新随机排序」开关关闭时，冷启动仍会重新生成随机排序的问题：库预热不再无条件重洗随机种子，开关关闭时沿用持久化种子，各页面随机顺序与上次保持一致。

- #833：修复大歌单下打开「定时关闭」底部面板卡顿的问题：当前队列歌曲列表改为惰性渲染，队列状态改用缓存收集，打开面板不再全量构建列表项。

- #834：桌面歌词超出宽度的歌词行由跟随演唱字滚动改回整行换行显示；悬浮窗与状态栏歌词不受影响。

- #836：新增「随机排序跟随实际随机播放顺序」开关（设置 → 播放，默认关闭）。开启后排序菜单中「随机」与其他排序一致、带「升序/降序」按钮：「随机 · 升序」使页面歌曲顺序与「当前播放列表」队列一致，「随机 · 降序」为其逆序；点击左上角「随机播放」重新洗牌时页面列表同步跟随队列顺序；切出再切回随机沿用之前顺序；点击已选中的随机排序项仅关闭菜单。关闭开关时保持原有随机种子排序逻辑。

- 设置向导：修复亮色主题下点击「下一步 / 上一步」时底部两角闪黑边（扩张光环只在进入时播放一次）；「下一步」玻璃圆钮改采流光层的全分辨率录制，消除锯齿与模糊；进入向导时不再显示侧边导航胶囊。「USB DAC 独占模式」从「播放」页移至「实验性功能」页，搜索索引同步更新。

- #837：修复音乐库以网易云/音源插件为来源时长按多选无法批量下载的问题：多选下载此前只走远程流缓存，账号源歌曲被全部过滤；现在按单曲下载同一路径分发——HTTP/SMB/FTP 远程流进缓存、网易云走离线下载服务、音源插件走插件下载。修复底部面板/对话框内下拉列表（DropdownList）弹不出的问题：面板渲染在根 Scaffold 的悬浮层里拿不到应用根部的弹窗宿主，现在面板和对话框各自带一个弹窗宿主，玻璃下拉菜单在面板自身层内渲染、采样面板内容层并改用 puredThinGlass 磨砂材质；面板/对话框内的卡片统一换用 miuix GlassCard 半透明填充，替代原来的平色卡片。歌单与文件夹歌单详情页的多选栏加入下载按钮（同一路径分发）；日志/诊断页搜索框和「视频播放器」页顶栏与卡片改回不透明，不再透出壁纸。

- 内部清理：删除 40 余处零引用函数/类、约 350 个未使用字符串资源（10 个语言环境同步清理）和 33 个未引用的旧图标资源。多选工具栏的批量编辑/下一首/加入歌单/删除按钮抽取为共享组件，十多个页面接入同一实现；下载分发逻辑收敛为单一入口；约 370 处 Toast 样板代码改用统一扩展；补齐协程实验 API 的 OptIn 标注，并为播放器/设置等大文件添加区域标记便于导航。

- 修复设置页进入子页面再返回后顶栏渐进模糊消失的问题：顶栏此前只按滚动增量累计已滑距离，页面带着已保存滚动位置重建时不产生增量、被误认为在顶部；现在各设置页直接上报真实滚动偏移。

- 首次启动不再先弹权限申请框：向导未完成时不再自动请求存储、通知和本地网络权限；设置向导第 1/3 步新增「授权」卡片——「音乐和音频」「通知」两行各带右侧勾选框，点开对应系统授权弹窗，已授予时再点可跳到应用详情页管理。向导完成后相关权限请求恢复原有语义（存储权限每次缺失仍会请求，通知/本地网络各只提示一次）。

- 设置向导首页改为品牌页：流光极光底 + 居中白色应用名大字（无步数计数），后续三个设置页改计第 1/3、2/3、3/3 步，末页「欢迎使用 / 立即进入」不变。

English

- Miuix has been synchronized to v0.9.5-rc04 (Kotlin 2.5.0 / Compose Multiplatform 1.13.0), picking up upstream fixes for backdrop blur sampling boundaries, glass shader alignment, and separate light/dark interaction feedback. Icons were migrated from the removed `miuix-glass-icons` artifacts to the built-in variable Symbol set, with a shared cache preserving the existing ImageVector call sites and 28dp glass-icon sizing.

- #785: Fixed custom metadata category cards drawing their rotated cover flush against the card's top edge. The cover now keeps a small top gap while remaining flush with the bottom edge, preserving the existing rotation and offset treatment.

- #787: Unified selection-mode titles and summary rows across detail pages. Artist pages and year/genre/lyricist/composer/arranger/producer/custom-category detail pages now show a left-aligned "selected / total entries" fraction in the top bar, while the sort/statistics summary row keeps its original content instead of switching to the selection count. Folder and folder-playlist detail summaries also keep their original statistics.

- #799: Restored the missing "Top bar blur effect" Settings search entry, so it opens the correct Theme subpage and flashes the target preference. Settings search relocation now temporarily accounts for the mini player/bottom dock during the first scroll, preventing the target row from landing underneath the mini player; the extra clearance is removed after positioning.

- #800: Fixed library pull-to-refresh feedback being hidden beneath the top bar and the missing status text after release-to-refresh. Both library refresh containers now offset the indicator by the measured top-bar height, so pull/release/refreshing/complete messages appear below the bar.

- #802: Added a "Show current queue in sleep timer" preference (Settings -> Appearance & Home -> Player). Turning it off hides the tappable current-playlist card from the sleep timer sheet while keeping duration and stop-after-current-song controls. The preference is searchable and included in settings backup/restore.

- #797: Added "Custom field labels" (Settings -> Library & Scan -> tag section). Enter one `field=display name` pair per line — for example `ORGANIZATION=Publisher` or any UUID/vendor-private field — and song info uses that display label for custom metadata rows. Matching is case-insensitive and also accepts the alphanumeric-only form of the key.

- Added automatic Apple Music artist-wordmark caching. A new independent three-state "Automatically cache artist wordmarks" preference (Always / Wi-Fi only / Never, default Wi-Fi only) lives in Settings -> Cover & Media -> Artist covers. When allowed, the app anonymously queries Apple Music editorial wordmarks for library artists in a sequential background pass, stores transparent PNGs in app-private cache, and negative-cache misses so they are not repeatedly requested. Artist pages resolve in the order custom wordmark folder -> Apple Music cache -> plain artist text. Artist folders also recognize AM++-style `Artist-artist-wordmark-id.png` file names.

- #820: Fixed multi-select hit targets in the library, album, category, and similar lists being offset downward by one top-bar height after the new top-bar blur migration. Multi-select and drag-selection hit testing now includes the LazyList top content padding in item coordinates, so taps match the visible rows again.

- #815 (3/4/5): Fixed 「当前行未逐字歌词透明度」 having no effect on the not-yet-sung words of a word-timed current line — the setting now drives both the unsung words of karaoke lines and the whole-line alpha of line-timed rows (until the slider has been moved, karaoke lines keep the shared 「未唱词透明度」 so the default cannot hide the sweep). Desktop lyrics gain a 「逐行歌词逐字化」 switch so line-timed lyrics also sweep word by word in the floating and status-bar overlays. The opening blank lyric row can no longer be dragged to scrub; it keeps tap-to-seek only, like a word-timed line.

- #815 (1): Rating stars are now slightly larger than the favorite heart so the two read as the same size; every rating icon in song lists, the play queue, playlists, detail pages and menus has been updated to match.
- #815 (2): Fixed the library's Random sort order surviving an app restart and the list re-sorting itself after Shuffle all. Re-entering the app now gives a fresh random order, and shuffling playback no longer changes the order shown in the list.
- #815 (6): Desktop lyrics gain three new styles, 凝彩, 绘光 and 商籁, drawn with the same text effects as the poster wall's full-screen lyrics. A line wider than the window now scrolls with the word being sung (it starts moving left once the sung word passes roughly the left third of the window, and stops when the end of the line is on screen), and the lyric line is no longer rebuilt every 250 ms, so the word lift is smoother.
- #830: Fixed the Metadata editor, Lyric timing and Spectrum viewer settings: changing the launch mode now takes effect the first time; added, edited and deleted custom apps show up in the menus immediately; custom apps are managed in their own Manage custom apps sheet instead of a clipped list; and launching a custom app now tries several ways to open it, including the same request the system share sheet makes, which fixes "cannot open" errors for some apps.
- #831: Fixed the Waveform and Segmented timeline progress bars often failing to load a waveform. Waveform analysis for different songs no longer queues behind one another, a song whose analysis failed is not re-analysed again and again, a failed platform decode is retried with a fresh decoder, and songs whose duration is unknown can now produce a waveform too.
- Equalizer: Added My presets. Save the current curve as a custom preset (saving under an existing name replaces it), then apply, rename, delete or overwrite it with the current curve. Saved presets are included in backups.
- Equalizer: Added a parametric equalizer with 10 to 40 bands, each with its own filter type (peak, low/high shelf, low/high pass, band pass, notch, analog peak), frequency, gain and Q, with support for presets exported from RawS Music. While enabled it replaces the 10-band equalizer above it.
- Equalizer: Added an equalizer scope that is either shared by all songs or separate for each song. With Separate for each song selected, This song's audio in the song menu and the player menu sets the equalizer, master gain and volume (0%–150%) for one song; songs without their own settings keep the shared ones.
- Audio effects: Ported RawS Music's parametric equalizer, bass boost, treble boost, FFT convolver, auto peak limiter, mono output, experimental gain, dynamic volume control and vocal/accompaniment emphasis. The parametric equalizer is wired into playback and has settings on the equalizer page; the other modules ship in the package but are not connected to the playback chain yet and have no settings UI.
- Popups: Settings dropdowns now open from the value and arrow on the right of the row, as in the Miuix demo, instead of from the left edge of the whole row.
- Top bar: Aligned with the Miuix demo — with a page resting at the top, the bar is a fully transparent row of bare icons and title; the progressive blur band and the glass circles behind the buttons only fade in, following the scroll progress, once content slides underneath the bar.
- Search page: in wide-screen rail mode the search row drops below the top navigation capsule and takes the full width underneath it.
- Side navigation: The wide-screen side navigation is now the Miuix floating glass rail (GlassNavigationRail), collapsing to a labels-only capsule at the top bar's center and expanding to an icon-plus-label panel at the start edge. Collapsed, the search entry is a separate glass icon circle right of the capsule; expanded, it sits below the divider, and the search page's input field now yields to the capsule instead of sliding underneath it.

- #832: Fixed "Reshuffle after reopening the app" being ignored — the library warm-up pass no longer regenerates the random sort seed on every cold start, so with the switch off, pages keep the persisted random order.

- #833: Fixed the sleep timer sheet stalling on large playlists — the current-queue list now renders lazily and collects the cached queue state instead of building every row when the sheet opens.

- #834: Desktop lyric lines wider than the window wrap again instead of scrolling with the sung word; floating-window and status-bar lyrics keep their scrolling behavior.

- #836: New "Follow actual shuffle playback order" switch (Settings -> Playback, default off). When on, the sort menu's Random entry gets the same Ascending/Descending buttons as other fields: "Random · Ascending" orders the page to match the current playback queue and "Random · Descending" reverses it; tapping the top-left Shuffle button reshuffles the queue and the page follows it; leaving Random and coming back keeps the previous order; tapping the already-selected random item only closes the menu. With the switch off, the original random-seed behavior is unchanged.

- Setup wizard: fixed black flashes at the bottom corners in light theme when tapping Next/Back — the reveal ring now plays once on entry and latches off, matching the OOBE. The glass Next button samples a dedicated full-resolution recording of the glow layer, fixing the jaggies. The navigation capsule no longer overlays the wizard. "USB DAC exclusive mode" moved from Settings -> Playback to Experimental features, search index updated.

- #788: The decrypted 163key JSON in Song Info is now editable. Tapping "Decrypted JSON" opens an editor for the song ID/name, translated names, aliases, multiple artists and artist IDs, album, album ID, and MV ID. Saving preserves unknown JSON fields and existing ID value types, re-encrypts the payload in NetEase format, and writes the new key to the COMMENT/163KEY tags. A remembered "Keep modified time" switch at the top of the editor can restore the file and library modification time after saving.

- #810: Genre and year category cards now match the custom-category card style, including the width-derived aspect ratio, rotated bottom-right cover, centered title group, and four-line title cap. Name and song-count sorts use the compact "N songs" form, while album-count sorts use the compact album form.

- #786: The custom-category list-style switch is now a "Category style" dropdown with list, grid, and card presentations. Grid style follows the square-artwork album grid. Custom categories whose tag key is ALBUM gain album-artist, artist, composer, and release-date sorting when those fields are enabled in that category's merge policy. List, grid, and card styles show the corresponding full or compact song counts, album counts, release dates, and person fields; list/grid summaries only include the album count when it is at least two. On the album category page, name, artist, song-count, and release-date sorts now use the compact song-count subtitle.

- #811: Fixed the library scan message (for example "Scanning N songs...") being covered by the top bar after pull-to-refresh starts a scan. The message is now offset by the measured top-bar height and remains visible below it.

- #812: Fixed tappable Song Info sheet rows — path, directory, album, artist, genre, year, and related metadata — failing to navigate. Bottom sheets now preserve the caller's app-navigation context when their content is recomposed in the root Scaffold overlay.

- #813: When the top-bar blur effect is off, bottom-sheet menu headers no longer use the scrolling progressive-blur overlay and instead use the standard stacked header. Gaussian/progressive modes keep the original glass header behavior and content spacing.

- #814: Restored and locked the rule that lyric lines beginning with `"- "` are not inferred as pronunciation, covering examples such as `[00:00.00]- 仓木麻衣 (くらき まい)` and `- ka ze`; added regression coverage for same-timestamp line merging.

- #816: Improved 163key editor input interactions. Non-empty fields now show a clear button at the text field's upper end; typing or clearing reveals Undo, restoring the value from before that edit, and undoing reveals Redo, restoring the undone value before hiding again.

- #819: Custom categories whose tag key is ALBUM now show only the album title in list, grid, card, and detail-page titles. Album artist, artist, composer, and release-date merge fields still participate in grouping, filtering, and sorting, but no longer appear in the visible title. When the album title itself contains the separator, the real album field from a representative song is preferred instead of truncating the composite key.

- #817: Fixed pinned badges overlapping the final glyph on custom/genre/year category cards when the last title line has room for the text but not the badge. The badge now wraps onto its own line instead of covering the title.

- #818: When every timestamp in a lyric file has at most two rows, same-timestamp rows are interpreted strictly in input order: the first row is the original lyric and the second is its translation. Kana/CJK heuristics no longer promote the second row to primary in that mode, while explicit word-timed independent vocals and tagged duet lines remain separate.

- #821: Fixed lists jumping after unpinning the first pinned album, artist, folder, or category. The current lazy list/grid viewport is frozen before the pinned state changes and restored again after the asynchronous pin reorder is written, including the artist category page's background-sorting path.

- #822: Fixed playback-source relocation in artist, album, and playlist detail pages failing to clear the top bar and pinned control rows, leaving the current song underneath them. Locate scrolling now accounts for list top content padding, the measured small top bar, and any pinned information/play-control row. In flat mode the bar background becomes fully opaque as soon as those controls pin, even during fast scrolling.

- #823: Custom categories whose tag key is ALBUM now expose a letter index when sorted by album artist, artist, or composer, using the active person field. Entries with an empty value for that sort field stay at the bottom in both ascending and descending order.

- #824: Custom category card titles plus their pinned badge now occupy at most three lines. The badge may wrap only before the title reaches that three-line cap; once the cap is reached it no longer wraps and pushes the subtitle out, even if it overlaps the title end.

- #825: Fixed tapping songs in folder-playlist detail multi-select behaving like single-select. Selection toggles now read the latest backing selection set at click time instead of a composition snapshot that can lag one frame.

- #826: The input-order rule that treats the first of two same-timestamp rows as original and the second as translation now applies only when neither row is recognized as a pronunciation companion. Rows containing kana, pinyin, or romaji readings still merge as pronunciation.

- #827: Custom metadata categories now use their exact tag key: DATE reads only DATE and YEAR reads only YEAR, without sharing the merged year display field. The built-in Year category is unchanged.

- #828: Fixed playback-source relocation landing once and then moving downward again when top-bar blur is disabled, producing a visible jump after the pinned control row finished measuring. Automatic relocation now waits until the information/play-control row height is ready and uses one stable top-clearance target, so source navigation and the floating locate button finish at the same position.

- #829: Fixed NetEase links configured to open the web page, or album/MV comments configured to use the native comment UI, being hidden underneath the new opaque app root. The global NetEase web and native-comment sheet hosts now compose after the application root so they appear above it again.

- #796: Reworked the metadata editor, lyric-timing editor, and spectrum viewer settings into reorderable multi-select bottom sheets and removed the old "ask every time" dropdown entries. Legacy ask-each-time values migrate to all tools enabled, while a legacy fixed choice migrates to only that tool enabled. At runtime a single enabled tool opens directly; multiple enabled tools show the selection menu in the user's order. The three categories share a global custom-app list with manual display name, package name, and class name fields, and each category can choose whether launches overlay the current task, use a new independent task, or use a new independent task excluded from Recents. Long-pressing the corresponding quick action on the non-immersive player page opens the same settings sheet, and the configuration is included in backup/restore.

- Fixed OS4 glass dropdowns for settings, sorting, source and rating menus opening away from the tapped row or button. The popup window now stays at the application window origin so the menu panel can use the correct anchor coordinates.

- #809: Fixed the gap between the top bar and the pinned summary/continue-playback rows on artist and album detail pages (with playlist pages sharing the fix), which exposed scrolling list content or blur sampling underneath. The shared small-top-bar height now uses Miuix's real 52dp content row, so pinned rows align exactly with the bar's bottom edge.

- #808: Unified side scroll indicators and letter indexes across the app. Both now use the same vertical insets; while a mini player exists, the expanded bottom-dock height is remembered as a stable clearance so collapsing or expanding the dock no longer moves or resizes the index. The library letter index now clears the measured top bar including its info/search rows, and pinned summary/play-all/continue-playback rows on detail pages remain part of the top clearance.

- #793: Added flat-mode scrolling chrome to artist detail pages, with immersive album pages following the same behavior. The bar starts transparent; as the hero scrolls, the large artist/album name fades out before the compact name fades in beside the back button, and the bar background fades in after the immersive header leaves its area. On artist pages the song summary and continue-playback rows pin beneath the bar once its bottom reaches them instead of sliding underneath. The first-row artist jump actions (lyricist/composer/arranger/producer/NetEase/wiki) once again use the older primary-tinted pill style, clearly distinct from the second-row content tabs.

- #794/#795/#806/#807: Improved scrolling top-bar behavior on non-immersive album and playlist detail pages when top-bar blur is disabled. The bar starts transparent, its background fades in proportionally as the cover moves underneath, and it becomes fully visible once the cover is covered. The album/playlist name appears next to the back button as soon as the hero title itself is fully covered. The album sort summary and continue-playback rows, or the playlist play-all and continue-playback rows, begin pinning when the bottom of the top bar reaches their top and then remain below the bar instead of sliding underneath it. Their pinned height also participates in side-index avoidance. Gaussian/progressive blur modes restore the previous 1.3.1-r top-bar behavior without these transparency or title-timing changes.

- #789/#790: Fixed search-result scroll positions being clamped while results reload after returning from artist/album details, and fixed the pre-search list position being lost or pinned near the front after closing search. The pre-search item count now survives detail navigation, and search results reapply their returned position once content loads; library, category, and detail pages share the fix.

- #791: The library double-tap-to-top target no longer includes the status bar and now starts at the 56 dp top-bar row; the blank title area of the home top bar also supports double-tap-to-top.

- #805: Alphabet fast-index bars now clear the real top edge obstruction as well as the bottom dock. Artist, album, metadata-category and playlist list pages use the actual top-bar height including flat summary and search rows; album/playlist detail pages additionally account for the pinned control rows once they attach, so the first letters no longer overlap the information row.

- #792: Side scroll indicators now use the real top-bar height, including search rows and flat-mode summary rows, so album/artist/metadata category pages no longer draw the thumb beneath the header. Their bottom edge dynamically clears the measured mini-player/bottom-dock height instead of handwritten per-page constants. While visible, tapping the track jumps directly to the matching position, while grabbing the thumb still drags relative to its original position; once hidden the screen edge remains touch-transparent as before. Alphabet fast-index bars also clear the bottom player/dock.

- #798: Fixed the circular close-search button next to the library, playlist/playlist-detail and Settings search fields continuing to sample backdrop blur when the top-bar blur style is set to flat. Flat mode now uses the button's opaque non-blurred circular fallback, while Gaussian/progressive modes keep the original glass treatment.

- #784: New three-state top-bar background style preference (Appearance & Home -> Theme): flat, Gaussian blur, or progressive blur. The flat option restores the pre-OS4 g654c242e look — artist/album/metadata category pages bring back the fixed "N artists - sort order" summary row with its shuffle button and drop the count from the title, and the library shuffle/count/sort row pins sticky beneath the flat bar instead of scrolling away, while blur modes keep it scrolling into the sampling region. Fixed the Miuix rc01 bottom-sheet header: the overlaid floating header height padding was never applied to sheet content, so titles and reset buttons overlapped the first content row (e.g. the audio quality filter). Side scroll indicators on all list pages now clear the measured top-bar height instead of hardcoded 72/80/88 dp guesses or no inset at all, fixing indicators folding under the blur or drawing over it, and they shift down further when the search bar or flat-mode summary row extends the header.

- #782 / #783: Fixed the original page losing its scroll position (or jumping back to the top) after closing search. Closing search clears the query, but the unfiltered list is recomputed asynchronously — for a few frames the page scroll container attached to the handful of remaining results and was clamped to the top. The item count is now snapshotted when search opens and the detached search container stays attached until the content grows back, so the page position survives; the library pinch-zoom dual lanes share the same protection. Covers the library, artist/album category and detail pages, metadata category and detail pages, playlist list/detail, folder hierarchy/detail/playlists, recent playback and library analysis search pages.

- Library list top bars now use the OS4 progressive-blur style with floating glass buttons: album, artist, and metadata-category pages show counts in the title, shuffle moves into the top bar, the old summary row is removed, and in-page search tucks under the bar. The folder-detail header now uses the shared top bar, and the artist-detail bar samples the cover/list backdrop directly. On transparent pages the band keeps only a light scrim. The Home top bar uses the same overlaid sampling, so content scrolls into its blur region. Artist jump chips, metadata-detail pills, and online-search load-more buttons use OS4 neutral colors; shuffle uses the Home glyph. Tab swipes pause during library pinch-zoom; the create-playlist dialog no longer reserves extra bottom space.

- Progressive top-bar blur and liquid glass are now mandatory OS4 chrome: library, folder hierarchy, scan/SMB/WebDAV, the online search pages, and the settings subpages all share backdrop sampling and circular glass buttons. Online search fields use the OS4 glass search capsule. In landscape/tablet the navigation rail stays visible through deeper settings pages and About. Playlist pages no longer double-inset the status bar and now sample their content backdrop.

- The listening heatmap is now a GitHub-style wall of small square cells covering the last ~90 days. The library summary and playlist content scroll into the top-bar sampling region; search stays pinned under the bar with a glass X cancel button that also dismisses the IME. The lyric-style preference text now describes player/lyrics presentation correctly. Spotify Canvas only fills the player for vertical clips with a long edge of at most 2560 px and close screen-aspect; oversized canvases stay in the artwork slot.

- Android 17 (API 37) local-network permission: first launch now chains an ACCESS_LOCAL_NETWORK request after the storage prompt, so SMB/FTP library sources and DLNA casting no longer fail with the system default denial; the dialog appears once and is not repeated after dismissal.

- "View spectrum" external analyzer switched from Hearusy Spectrum to Salt Audio Analyzer (v0.1.0), keeping direct audio-file handoff.

- #766: Fixed a crash decoding audio with more than 8 channels (e.g. 12-channel Vorbis) — `frame->data` only holds the first 8 planes, the rest live in `extended_data` and `swr_convert` read invalid pointers; the input layout is now taken per-frame from `frame->ch_layout` and the resampler is rebuilt when channel parameters change.
- #780: Fixed missing durations for local songs on devices whose MediaStore reports none (seen on vivo): tag/stream reads now carry duration (including WAV-derived), and cached songs with a zero duration are re-enriched during deep scans.
- #760: Album-merge policy corrected end to end — merge fields and the case rule are loaded synchronously before cached-library aggregation, so cold starts no longer flash wrong album counts, covers, or detail pages; policy changes apply immediately without restarting, the built-in Album category follows the global policy, and custom album categories always use their own saved merge fields.
- #698: Music Memories, backup and queue improvements — the listen-time/play-count ranking cards open standalone ranking pages with time-range selection and tap-to-play rows; each memories card can configure its range and item count (3–30); long-term top artists/albums/genres link to detail pages; listening-history and ranking rows play directly; and the calendar row spacing is fixed. Poster-wall fullscreen lyric theater is now a player action. WebDAV backup settings are reorganized with backup/restore content selection for manual and automatic backups, downloaded artist artwork belongs to wallpapers/images, queue scroll position can be remembered, “All ratings” is now “Unrated” and hides when empty, and repeat-one tracks are no longer cut early by crossfade (the crossfade switch now reaches the engine).
- #776: New-playlist (both entries), rename, edit-time and link-folder-playlist dialogs now summon the keyboard after a delay and pre-select existing text, so the sheet animation no longer fights the IME for focus.
- #777: In-page search results on Settings, the library page, category pages and detail pages now scroll in their own container — effectively a separate search page. Scrolling results no longer bleeds into the page's saved position, and returning from a result restores the query and result scroll together.
- #778: The global search page now remembers the selected tab and scroll position when you leave via a dock swipe/tap and come back, but resets to the top and the default tab after leaving via system Back — per the #161 back semantics. Picking a search-history entry no longer forces the tab back to "All"; it keeps the selected category.
- #781: Lyric display, sleep timer and Music Memories batch — player lyrics gain current-line position, lyric-row vertical alignment, unworded current-line opacity, non-current-line opacity (0.1% steps) and karaoke-ized line-timed lyrics; floating desktop lyrics add a “Main lyric anchor” alignment, desktop/status-bar karaoke uses the player’s gentle ~2dp spring lift, and the opening blank row’s first word now lights correctly. The sleep-timer sheet becomes two columns and can stop after selected queue songs; large library covers show favorite/rating badges with an “artist · album” subtitle, and the rating-stars preference moves to Appearance → Lists & Search. Memories rankings gain a minimum-play-duration filter and 50-row paging, while calendar day details and the listening-history card share a sort-direction toggle.
- OS4 interface migration: the HyperOS 4 floating capsule bottom bar is added and made the default (Glass navigation capsule, finger-tracking indicator, separate circular search button); the collapsed mini player, side buttons, and search dock share its 54dp metrics and 16dp insets. Top bars combine a progressive blur band with circular glass buttons; back buttons use the OS4 ChevronBackward glyph; dropdowns and pickers move to OS4 glass popups; dialogs and bottom sheets move to Miuix Glass / GlassBottomSheet.

- Miuix upgraded to 0.9.5-beta04, adding GlassNavigationRail/GlassNavigationIndicator and moving blur onto BackdropPipeline; top-bar glass buttons follow the GlassTopAppBar protocol (44dp circles, pured-thin material, bloom stroke), and the mini player gains a finger-following press highlight.

- OS4 glass interaction fixes: dropdowns restore predictive back; displaced glass-button sampling and home blur ghosting are fixed; bottom sheets sample the hue-stripped home flow so cover colors no longer dye them.
- Lyric fixes: remote lyrics follow the same priority as local files, so embedded TTML and sidecars win over server plain text; cold-start playback waits for a stable song identity before submitting lyrics and artwork.
- Source plugin manager reworked: the account entry is hidden for plugins that declare no login methods, account/delete are Miuix icon buttons, and enable/disable is a switch on the card's trailing edge.
- Source plugins can now be imported as a zip package: file and URL imports detect the PK archive format and validate-install every .js plugin inside; the official plugin repo release ships a ready-made zip.
- #727: Word-by-word and desktop lyric batch — live player-position jitter can rewind the karaoke render clock by at most 600ms instead of causing large backwards flicker; desktop lyrics use the player’s font-independent 1.18× line height, keep pronunciation above and translation below with invisible placeholders when missing, and scroll oversized lines horizontally in sync with their duration while preserving karaoke. New settings cover current-line vertical position, desktop unsung-word opacity, glow intensity, inactive-line opacity and unsung-word opacity. Scrubbing the opening blank lyric row now previews time on the seek bar and commits once on release; the opening line is split into sequential word/character chunks consistently across player, desktop and status-bar lyrics.
- New account-source plugin system: user JavaScript source scripts run in a QuickJS sandbox; once signed in a plugin acts as a library source like NetEase Cloud — cookie/QR/anonymous login, favorites and playlist sync, search, playback, lyrics, recent plays, daily recommendations, comments, MVs, and quality info. Entry: Settings → Library & Scanning → Source plugins. `plugins/` ships a contract template plus Kuwo, Kugou, QQ Music, Migu, and Soda reference implementations.
- #733: The library filter panel can surface duplicate songs and remove the extras in one action.
- #735: Switching shuffle/sequential order now applies the target queue in one shot; thousand-track queues stay smooth and the current song and position are kept.
- #737: “All results loaded” in global search now appears only after every result source has finished loading.
- #738: Pin marks on list rows move to the end of the title’s last line.
- #739: Custom category cards restore the x:257 height ratio and 183:232 artwork, show “n” when sorted by album count, and use tighter title padding.
- #740: Custom category lists show “n albums” instead of “n participating albums”.
- #741: Returning home from a category reliably restores the previous scroll position, even with many feature blocks; restoration keeps retrying until it reaches the saved offset instead of stalling when still-growing content clamps the position part-way.
- Added two player page styles: vinyl turntable and fanned cards (Appearance → Player page).
- #722: Pin marks on album, artist, category, and folder list rows sit at the end of the last text line.
- #723: Custom category cards allow four title lines, keep the title and count centered together, and show the count as a short “n”.
- #724: Each custom category can use a list or a card, and can show an album tab on its detail page. List artwork is a rounded square.
- #726: Add buttons for custom categories and biography match rules move to the top. New and edited entries sort first.
- #729: Every folder-hierarchy page has a close button that returns home and clears that navigation. The next visit opens the folder root.
- #730: Global search shows “All results loaded” at the bottom after a search or filter finishes.
- #721: Spotify Canvas fills the player. Canvas settings and the player shortcut can hide the title and controls after a few seconds; tap the video to bring them back.
- Update checks on 64-bit devices download the arm64 package first. A ROM that lists the 32-bit ABI first no longer auto-downloads armeabi-v7a.
- Song info adds producer, copyright, language, and the file’s other tags. These fields, with the existing ones, can be shown, hidden, and reordered under Appearance → Song info. Empty fields stay hidden.
- The quality label under the player progress bar no longer uses the play button’s translucent outline. Turn it back on under Appearance → Player → Quality label outline. List quality marks are unchanged.
- Full screen from a portrait music video keeps the video. Lyrics open from the microphone button instead of covering the picture.
- Long-pressing the home title opens the library-source menu, using the same popup as the library rating filter.
- #229: The now-playing queue's drag handle now requires a long press; a stray swipe no longer reorders (other lists are unchanged).
- #742: Scrolling global-search results keeps the keyboard hidden and forcibly clears residual focus, so the IME no longer pops back from a stuck focus or a popup stealing it.
- #743: Search boxes opened from page-top search buttons honor the “auto show keyboard on search” setting.
- #720: Bottom-bar jumps across several tabs transition straight to the target page without flashing intermediate pages.
- #728: A Producer category reads the PRODUCER tag and mirrors the composer pipeline end to end: home tile, bottom dock, home-screen shortcut (new icon), search and recent-playback tabs, jumps from album/artist/category/song-info pages, detail sections, the built-in metadata editor, and the artist separators and no-split list. Producer artwork resolves artist images first, then falls back to album covers.
- Category batch edit extended: composer, arranger, lyricist, and producer categories support batch writing with optional composer and lyrics fields, and every input accepts <TAG> placeholders resolved per song — e.g. <ARTIST> writes each song's artist, and “[00:00.000]作曲：<COMPOSER>” writes a lyrics prefix plus the composer.
- Poster-wall fullscreen lyrics gain a “Flowing” style: lines stack vertically, the active line stays sharp and word-lit at center while neighbours blur, fade and shrink with distance, and the column springs along with playback (original implementation).
- Three new player page styles: Cinemascope (film-strip queue with sprocket holes, timecode, subtitle lyrics), Signal (oscilloscope grid, synthetic waveform, progress-ring disc), and Editorial (light paper layout, serif headline, page-number progress) — Settings → Appearance & Home → Player page.
- Widget lyric/progress/artwork updates now run on a serial background lane instead of issuing AppWidget binder calls on the main thread (measured stalls of several seconds, once over a minute).
- Folder-playlist detail aggregation now runs on a background thread instead of re-filtering the whole library per folder inside every recomposition, removing multi-second frame freezes on large libraries.
- Vinyl turntable: the record's highlight is now a soft sweep gradient so the disc no longer looks split into segments; the duplicate play/pause button in the meta row is replaced by playback-mode and queue icons with consistent sizing.
- Vinyl and fanned-cards pages gain a lyric area (active line plus a dimmed next line) instead of a single line or empty space.
- Themed player pages (vinyl/fan/cinemascope/signal/editorial) draw the progress fill in a high-contrast foreground color, so played progress stays visible when the cover-derived accent blends into the background.
- Themed player pages now support MV like the stock page: the main artwork slot can show the MV surface plus the MV toggle and fullscreen buttons.
- Blocked folders list gains a manual “Add blocked folder” entry that opens the settings-style edit sheet (× top-left, ✓ top-right) so a folder path can be typed and blocked directly.
- The default launcher icon is the note on a blue gradient again; the anime icon stays available as an option (Settings → Appearance → App icon). The “Traditional” entry rendered the same note, so it is folded into Default and existing selections migrate automatically.
- Themed player pages (vinyl/fan/cinemascope/signal/editorial) inset the progress bar by 24dp so it no longer touches the screen edges.
- With the status bar hidden but its space reserved, the immersive cover now lifts over the reserved band and reaches the window edge while controls below keep the inset.
- #742 follow-up: search autofocus now fires only once per entry or explicit query restore; the in-place page swipe briefly flips page-active state during any drag, and the IME no longer pops back when the gesture settles — swipes in every direction leave the keyboard down.
- Stuck-skip fix: a real track change during rapid skipping or skipping back is no longer discarded by the stale-transition guard, so the player page and progress bar no longer stay on the previous song.
- #745: Pages opened from deeplinks, launcher shortcuts, and app shortcuts stack on top of the current page, so Back returns to where you were. A search opened that way sends the floating dock's round button back to the same page (showing a back icon when the source is not a dock tab).
- #748: The pin mark no longer reserves any title width, so titles of any length keep their full layout; when the last line has no room, the text tail fades out and the icon still sits at the end of that line without overlapping glyphs.
- #750: Returning from a page opened by a deeplink, launcher shortcut, or app shortcut restores the previous scroll position instead of jumping to the top.
- #751: Custom categories now accept duplicate tag keys; same-key categories coexist with independent list styles, collections, and album merge rules.
- #752: New “Album merge rule” setting under Library: album name is mandatory and album artist, artist, composer, and release date can be added — songs count as one album only when every selected field matches. Defaults to name + album artist, affects only the built-in Album category, and applies instantly without a rescan.
- #753: “Auto download artist images” is renamed “Auto cache artist images” and the Never option now truly skips downloads; Save image on the search page follows the artist image save location instead of the cache path; the cache path defaults to app internal storage (/storage/emulated/0/Android/data/com.ella.music/files/artist_images/).
- #754: Artist image results show their resolution; the All tab sorts by keyword match quality then source priority; deeplinks `halcyon://artist-image-search?source=%s&keyword=%s` accept source values qq, netease, kugou, kuwo, spotify, and last.fm.
- #755: Turning off the player favorite button also hides it on the lyrics page and lets the title/subtitle fill the freed edge; a new “Subtitle scrolling” switch controls long artist names on both pages, and “Title scrolling” now applies to the lyrics page too.
- #756: Locating the current song after long-pressing the mini player on the library page is no longer visibly delayed, and the global search page's automatic keyboard pop-up is no longer delayed.
- #744: Custom categories gain a “Category collection” mode: list merged item names and their members line by line (members separated by 、 or commas). When on, the category lists only the merged items and each opens with all of its members’ songs.
- #749: Custom categories keyed on artist, album artist, lyricist, composer, arranger, producer, or genre can turn off “Apply custom separators”; ALBUM categories can choose the album merge rule (album name, album artist, artist, composer, release date; default name + album artist). Built-in categories are unaffected.
- #746: “Search images” is added to the long-press menu of artist, lyricist, composer, arranger, and producer categories and to the artist page image viewer. It opens a standalone artist image search page (also callable by other apps); the “All” tab and source tabs follow the artist image source priority, and results open full screen and save to the artist image folder.
- #747: Player shortcuts: long-press playback mode to pick repeat all / repeat one / shuffle / in order; favorite to add to a playlist; more for the vertical action menu; previous and pause for their behaviour settings; song info / spectrum / edit metadata / lyric timing for their app settings. New settings: show favorite button, scrolling title, and tap title to open album.
- Added an "Artist wordmark folder" setting (Settings → Cover & media): when the folder contains an image named like the artist (e.g. `Artist.png`), the artist name on the artist page is rendered as that wordmark image, similar to Apple Music artist wordmarks (works with wordmarks downloaded via AM++).
- Added an "Album case effect" switch (Settings → Cover & media, on by default): the album page cover is shown as a physical 3D CD jewel case with spine, thickness and drop shadow — tap to flip the lid open and reveal the disc, tap again to close, long-press still opens the large preview (original implementation, no Salt Player code).
- #758: With "Auto-cache artist images" set to "Never", a cold-start frame could still trigger one cache write — the collected setting's initial value was permissive. Fixed so "Never" applies from the first frame.
- #757: NetEase results in artist image search now show a resolution (URLs without a size parameter are upgraded to a 1000x1000 variant); with a Last.fm API key configured, the Last.fm tab returns multiple size candidates instead of only the largest image, with page scraping kept as fallback.
- #759: When the player favorite button is hidden, title and subtitle right edges now align with the cover's right edge — the leftover 230dp cap on the non-centered title row is removed.
- #544: Playlist and folder-playlist top bars reserve the title's trailing space by the measured width of the actual action buttons instead of a hardcoded estimate, removing the dead gap so spacing matches the folder detail page.
- #750 (redo): When a category or folder detail page is covered by a deeplink/shortcut destination, the scroll position is restored through the back-stack entry's savedStateHandle; the category detail list state is now saveable as well.
- Added "Online song download location" (Settings → Cover & media): online sources keep writing to their built-in folders by default (NetEase Music/Halcyon/NcmOfflineSongs, LX Music/Halcyon, MusicFree Music/MF); picking a custom storage folder (SAF) redirects NetEase, MusicFree and LX song downloads there, auto-renaming on filename conflicts.
- Fixed overlapping top-bar action buttons: the #544 title-spacing change stacked the action icons into one layer; they are laid out horizontally again while the title spacing still follows the measured button width.
- Added an "Add 'Stop after current' to playback modes" switch (Settings → Playback, off by default): the playback-mode options gain "Stop after current" — playback pauses when the current song finishes (one-shot, and repeat-one stops at the end of the current pass instead of playing once more).
- Smarter crossfade: when the fixed fade window would open mid-lyric, the start slides to the line boundary so the vocal finishes first; consecutive album sides (same disc, track N → N+1) stay gapless instead of crossfading; the waveform-envelope fast-commit remains the fallback when no lyrics exist.
- Removed the water-ripple player page style (portrait page and the landscape flow effect, along with their settings entries).
- Player lyric areas are now centered multi-line stacks: landscape cover-flow shows previous/current/next lines, and the vinyl page centers up to four neighbouring lines inside its leftover top band.
- Poster wall fix: swiping within a stacked card no longer triggers playback, and non-playing cards no longer flash the lyric/playback state — only the actually playing card enters that presentation.
- Poster-wall fullscreen lyric effects rewritten from scratch against public references (native implementations, no Folia code): Orbit now rides whole lines along a tilted elliptical track with the current line enlarged at the front; Clock is a geared dial with lyrics on arcs; ColorField cuts the active line into 2–4-word shots over two-tone/grayscale blocks with an inverted pass; Sonnet gains a print frame, oversized outlined initial, film grain/halftone and RGB split; Glow keeps the light-field word echoes.
- Album case effect moved from the album page to the "Introduction" page: the album header cover is a plain rounded cover again; the intro page cover renders the openable CD jewel case when the setting is on — tap to flip the lid, long-press still opens the large preview.
- Fixed the player title/subtitle sitting 18dp short of the cover's right edge when the favorite action is hidden: no trailing button space is reserved without a button (#759).
- Fixed the player overlay staying open when navigating to another entry of the same route (e.g. album → same-route album), which looked like the jump silently failed: the route effect now keys on both route and back-stack entry identity (#761).
- Mini-player swipe-to-skip now previews the target song title in the subtitle and highlights it with the theme accent (#762).
- Artist image sources no longer cap resolution: NetEase URLs drop the param= sizing parameter to fetch the original, and Last.fm size variants are no longer all rewritten to 770x0 (which deduplicated them into one); when the API returns no usable image or no key is configured, Last.fm falls back to scraping the public artist page's og:image and inline images (#764).
- Scroll-position restore on return now covers the album, artist, playlist and folder-playlist detail pages (songs/folders lists remembered separately), not just metadata category pages (#750).
- The album case now tilts in full 3D following the finger: drags in any direction rotate the whole case with rubber-band overflow, springing back on release; tap-to-open is unchanged.
- The home top bar no longer sits below the status bar: the blur band now extends to the top screen edge, removing the visible seam and the sampling-offset ghosting.
- Track changes no longer flash the default cover: while the next artwork model resolves, the previous resolved model keeps serving, and while it decodes, the last successfully drawn frame stays on every player cover surface.
- The app icon is restored to the 1.3.0 artwork; the “traditional” option uses its own icon again.
- #750 Scroll restoration completed for genre/year/lyricist/composer/arranger/folder/custom-category detail pages and the folder-playlist page: returning from a deeplink/shortcut destination now restores the reading position (previously the restore request was clamped to the top while the asynchronously-loaded list was still empty).
- Poster-wall stack swipes no longer flash the previous card: the incoming card returns home while invisible and fades in over the promoted rear card, replacing the instant offset snap; the player flow background no longer flickers on track change — the flow clock is now truly continuous, the container color eases over 400ms, and consecutive rendered frames crossfade for 220ms.
- The album case is now finger-tracked: drag horizontally on the intro page's CD jewel case to flip the lid in real time, releasing snaps it open or shut; tap-toggle and long-press preview are unchanged; the "流光效果" option OS1 is renamed to "Disabled" (it already turns the flow effect off).
- Batch edit rework (#725): new "Keep modified time" toggle (restores file lastModified so date-sorted lists stay put) and "Partial replace mode" (per-field match/replace columns that only rewrite the matched fragment); fields can be cleared, mixed values show a <keep> placeholder that leaves the tag untouched until edited, prefills pick the shared segment intersection, and every field can pick from values already present in the category; album and artist long-press menus gain batch edit (11 fields for albums, 3 for artists), composer is limited to composer/artist/album-artist, arranger/lyricist/producer to their own tag, and custom tags gain the standard field set; "Search image" and "Batch edit" move above "Delete permanently" and are ported to the global search category long-press menu.
- Crossfade (toggle, duration, curve) moves from Audio settings into a new Settings → Experimental page; the settings search index points to the new destination.
- #732: The MusicFree JS adapter layer is rewritten — full CryptoJS (AES/DES/3DES/RC4, HMAC, PBKDF2, EvpKDF, OpenSSL format), fetch/XMLHttpRequest, Buffer/btoa/atob, URL/FormData, and node crypto/path/util/events shims; Promise.race+setTimeout plugin patterns now time out correctly; AsyncStorage/localStorage are backed by persistent app storage so plugin tokens survive between calls.
- #765: Long-pressing the artist name on the player page opens the custom artist/genre separator sheet directly; the "tap title to open album" switch now also applies to the song title on the lyrics page.
- Fixed the album case ignoring taps: after the dual-axis tilt rework a tap still ran the old "snap to nearest" logic so the lid could never flip — a tap now toggles open/closed directly and the disc inside is reachable again.
- Create-playlist is now a dialog: all six "new playlist" entries (artist page, category detail, folder detail, song menu, home selection sheet, playlist page) open a centered dialog instead of a bottom sheet.
- #767: Genre, year, lyricist, composer, arranger, folder, folder-playlist, and custom-category detail pages restore their scroll position after opening an artist or album from a song’s more menu and coming back.
- #768: The album merge strategy in Settings groups only the built-in Album category. A custom album category keeps the merge fields saved on that category, including the default album + album artist pair, and does not inherit the global strategy.
- #769: Custom categories sorted by name show the A–Z index (reversed for name descending). Song count, album count, and duration sorts keep the scrollbar.
- #770: The separator sheet opened by long-pressing the artist name on the player shows the values already saved in Settings.
- #771: Batch edit can clear the full-replace field and, in partial-replace mode, both the match and replace fields. “Pick existing value” sits beside that control and opens above or below it based on the distance to the screen edges, without covering the control. In partial-replace mode the picked value fills the replace field. If the match is `<keep>`, empty, or found in none of the selected songs, and the replacement is not `<keep>`, save leaves keep mode and writes that value onto every selected song. Multi-select on the library, categories, category details, albums, artists, folders, playlists, and search adds Batch edit immediately before Play next. It edits title, artist, album, album artist, release date, genre, disc, composer, arranger, lyricist, producer, copyright, publisher, and lyrics, and can add custom tags. Album batch edit adds copyright and publisher above lyrics.
- The player flow background no longer flashes on track change: the previous artwork keeps rendering through the brief null-cover window so the flow composable is never torn down and recreated (landscape layout fixed the same way).
- SMB playback no longer dies after the buffer fills or playback pauses. An idle socket timeout used to stop the packet reader, so the next read waited on a dead session. Sessions encrypt when the server requires it. An SMB 3.1.1 negotiate that fails on an unrecognized context retries as SMB 3.0. Ordinary shares no longer follow DFS referrals, so directory listings do not stall on an IPC$ lookup.
- #772: Search on Settings, category lists, the library, and category detail pages keeps the query and scroll position after opening a result and coming back. Back pressed while still on the search page still dismisses search and clears the field.
- #773: Swiping between dock pages or tapping a dock button keeps each page’s scroll position. System Back that lands on Home drops the saved state of the page being left, so the next visit starts at the top.
- #774: The built-in metadata editor adds Keep modified time at the top. It defaults to off and remembers the last choice. When it is on, the file modified time and the library modified time are restored after both the tags and the cover have been written. Each field label sits above the box, the box can be cleared in one tap, Undo appears at the top right after an edit, and Redo appears after Undo returns the original value.
- #775: Long-press menus for album, artist, playlist, and category results in global search use the same icons as category pages for share, add to playlist, add to queue, play next, add a home-screen shortcut, and delete permanently. The menu uses the same card sheet as other pages: a white card on a gray canvas in light mode, and a gray card on a black canvas in dark mode.
- #779: In Settings' in-page search, opening a result and pressing Back now returns to the results with the scrolled position preserved instead of jumping to the top; leaving search mode and starting a new query still opens at the top.
- When Last.fm ignores a scrobble, the log now records the ignoredMessage code and reason (e.g. timestamp ahead of server time, daily limit reached); ignores caused by a future timestamp (code 4) or the daily limit (code 5) stay in the outbox for automatic retry instead of being dropped.
- LX Music and MusicFree search pages now hide the source URL on the top source card (showing URLs only on the source management screens) and tighten header vertical spacing so more search results fit on screen. The source card now shows the script-declared version and author under the source name (read statically from `@version`/`@author` comments or `version:`/`author:` fields), and management rows show "version · author · URL". The LX source card also gains a runtime status line (green "Running", grey while detecting, red on failure) with the wired-platform count n/m and a row of usable platform tags; the MusicFree source card now inspects the plugin in the QuickJS sandbox too, listing declared capabilities ("Search · Playback · Playlist import · Lyrics") and showing the failure reason with a red dot when init fails.
- "Home display items" is now a real third-level navigation page (reusing the existing `settings_home_display` route), so entering and leaving it uses the standard page transitions instead of an instant in-place swap.
- Tapping the already-selected field in the sort dropdown to flip ascending/descending now keeps the popup open so the direction change is visible in place; picking a different field still closes it.
- Swiping horizontally between home tabs no longer auto-expands the compacted bottom dock — with no vertical scrolling involved, it keeps the collapsed state the user's scroll left it in.
- Fixed switches such as "Music library & scan → Auto-scan local playlist files" visibly flipping from off to on when returning from a third-level page: the 200+ DataStore collections in settings are now seeded with the last emitted value, so a switch stays fixed at its real state when the page re-enters composition.
- Fixed the "Home display items" page opening with no transition at all (it swaps in place instead of navigating): entering now slides content in from the right, returning slides it back from the left, with a light fade.
- The library "Audio quality & format filter" sheet drops its two big bottom buttons: reset (undo arrow) now sits at the title row's top-left and done (check) at its top-right.
- Miuix updated to 0.9.5-rc01 with the new miuix-glass-icons dependency: 348 icon usages across 109 files now use the official MiuixIcons.Glass set — 46 same-name icons (search, close, play, pause, delete, refresh, sort, filter, share, edit, download, volume, and more) map one-to-one, while icons without a direct Glass counterpart use their semantic Glass variants (Home/Folder/Notes/Settings/Lock/Unlock/Image map to their Outline versions, Favorites/FavoritesFill to FavoriteOutline/FavoriteFill, CloudFill to Cloud, Check to Ok, ArrowRight to ChevronForward). The library bottom-dock icon now uses Music1 per the OS4 spec, while entries such as Genre keep the plain Music note.
- Glass components switched from vendored sources to the maven artifact: the 31 embedded miuix-glass copies are removed and the app now consumes the officially published miuix-glass 0.9.5-rc01 artifact, so glass navigation bars, bottom sheets and popups pick up the upstream rc01 fixes (popup safe-area constraints and anchor alignment, navigation-bar display-cutout handling, and more). The top-bar glass button context is now an Ella-owned implementation (button circles were always painted by the app's own GlassCircledButtons rather than the library GlassIconButton, so nothing depends on the library internal protocol). EllaGlassListPopup now builds on the public GlassPopup, with window teardown timed by mirroring the same popupMorph spring instead of the internal onDismissFinished callback; the dead popup-anchor parameter chain is removed (no caller ever created an anchor instance).

Version
- Version name: `1.3.1`
- Version code: `41`

- Fixed OS4 glass dropdowns for sorting, source, rating and settings menus flashing open without an enter animation and collapsing without returning toward the triggering button. The popup window was fully torn down after every close, so each open re-created the morph springs at their terminal value. The window now stays composed once first opened (rendering nothing and intercepting no touches, keys or Back while idle) and defers its first-frame target by one frame, so the expand/collapse morph physically runs on every open including the first, growing out of the trigger button and shrinking back into it.

- The artist image search page now uses the shared OS4 glass search capsule (embedded search icon, clear button and IME search submission) instead of a bare TextField plus a separate search button.

- The artist detail top bar is now scroll-linked Apple-Music-style: at rest it is fully transparent over the artist art, whereas the progressive blur/tint band previously covered the hero even before scrolling. The band now fades in proportionally as the header scrolls up under the bar, and flat mode follows the same scroll ramp.

- Setup wizard reworked to match the MIUI first-boot OOBE: background is the Provision app's aurora shader ported verbatim (an expanding ring on entry, then a flowing aurora), steps slide sideways with the same 875ms spring. The aurora only appears on the welcome and done pages (Provision's Startup/Congratulation); inner steps are plain pages with flat cards. Each page carries a top-right Skip, a centered title block, and a bottom button bar — glass Back/Next circle buttons that slide with the page; the welcome page centers Next with a delayed fade-in like OS3. Done page: no top bar, a "Welcome" title, an above-center "Halcyon" wordmark, and a full-width glass "Enter now" button. Inner pages are locked light; the two aurora pages run the dark scene with white text, using OS4 Provision's palette (#998FEF violet + #98AAFA light blue).

- The song-info card in the song "More" bottom sheet is now a glass card, matching the other cards inside sheets and dialogs.

- Performance: the per-page content backdrop is now recorded at half resolution, cutting the scroll-time RenderThread recording cost from about 4 ms/frame to about 1 ms/frame with no visible change to glass blur.

- #837: Fixed multi-select batch download doing nothing when the library source is NetEase or a source plugin. The selection download only routed through the remote-stream cache, which filtered account-source songs out entirely; it now uses the same dispatch as the single-song download — remote streams go to the stream cache, NetEase songs to the offline download service, plugin songs to the plugin downloader. Fixed dropdown lists inside bottom sheets/dialogs not opening: sheets render in the root Scaffold overlay where the app-level popup host is unreachable, so sheets and dialogs now carry their own popup host and render glass menus in their own layer — the popup samples the sheet's recorded content with the puredThinGlass material. Cards inside sheets/dialogs now use the translucent miuix GlassCard fill instead of a flat container color. Playlist and folder-playlist detail pages get a download button in their selection bar (same dispatch); the log/diagnostics search field and the video player page's top bar and cards are opaque again instead of showing the wallpaper through.

- Internal cleanup: removed 40+ unreferenced functions/classes, ~350 unused string resources across all 10 locales, and 33 stale drawables. The selection toolbar's batch-edit/play-next/add-to-playlist/delete button set is now a shared component wired into a dozen screens; download dispatch converged to a single entry point; ~370 Toast boilerplate calls now use a shared extension; coroutines experimental-API usages carry proper OptIn annotations; and large player/settings files gained region markers for navigation.

- Fixed the settings top bar's progressive blur disappearing after opening a child page and returning. The bar accumulated scroll distance from nested-scroll deltas only, so a page rebuilt at a restored scroll position emitted no deltas and looked like it sat at the top; settings pages now report their real scroll offset.

- First launch no longer opens with system permission dialogs: storage, notification and local-network requests are deferred until the setup wizard completes. The wizard's step 1/3 gains an "Authorization" card — "Music and audio" and "Notifications" rows each carry a checkbox on the right; tapping launches the matching system grant dialog, and once granted the row opens app details for management. After the wizard, the original request semantics resume (storage is still requested whenever missing; notification/local-network ask once).

- Wizard first page is now a brand page: aurora glow with the app name centered in large white text (no step counter); the three settings pages that follow count as 1/3, 2/3, 3/3; the final welcome/enter page is unchanged.

# 1.3.0

From `1.2.9` to `1.3.0` — 播放、歌词与曲库更新 / playback, lyrics, and library updates.

中文更新日志

### 歌词

- 立体歌词与边缘虚化改用单一图层的原生图像滤镜，移除递归录制歌词内容的多层渲染链，修复图层树递归导致的 RenderThread 栈溢出风险。
- 多选列表支持长按后连续拖选，覆盖歌曲、专辑、艺术家、分类、歌单、文件夹歌单、搜索和最近播放；支持边缘自动滚动与回拉收缩范围，保留此前选择与排序把手。
- 多选界面、歌词分享、备份类型和模块排序等选择面板增加反选；仅反转当前可选范围，保留其他范围的选择及数量上限。
- 绘光主歌词唱完后保持正常排版，装饰词片沿光场缓慢漂移并在有限时间内淡出，避免长期散落堆积在一侧。
- #716：恢复原有底栏交互，页面左右滑动完成后及时同步气泡位置，不再触发模拟按压放大；底栏拖动仍在松手后切换页面。
- 平板首页默认显示 8 个快捷按钮，功能块排除快捷区已有项目；保留手动配置。海报卡片修正标题分隔符，左右切歌复用已加载封面并避免旧播放状态覆盖新卡片。
- 艺术家传记增加名称匹配替换规则，可单独开关并指定数据源；按别名、原名、繁转简名称依次匹配，接入备份恢复。
- 液态底栏从 Miuix 0.9.4 的 Apache-2.0 示例重新适配，替换旧 GPL 动画与手势文件，保留外观设置与电视交互；增加来源与许可证检查。

- 海报墙点击封面只展开卡片，暂停时滑动切歌仍保持暂停；隐藏底部迷你播放条。堆叠布局缓存几何数据，弹窗与滑动使用稳定布局的图层动画，降低重复排版和解码开销。
- 凝彩、绘光、回环和商籁补齐逐字羽化扫光；凝彩黑白字按实际背景区域反转，回环保留英文词间空格，商籁保持歌词正常阅读角度，时计相邻歌词支持换行。
- 自定义分类条目使用卡片，删除按钮与箭头垂直对齐。
- SMB、WebDAV、FTP / FTPS 和 SFTP 音乐库扫描只建立目录索引，按需读取当前歌曲元数据；SMB / FTP / SFTP 播放流增加 256 KiB 有界缓冲以减少小块读取的网络往返，WebDAV 移除目录预取并沿用 HTTP 流缓冲，清理旧的大量元数据缓存。

- 歌词页补回立体歌词开关，并与播放页歌词显示菜单共用实时设置；角度也同步。补齐 AM 普通、沉浸、横屏和独立歌词页的立体效果；顶部信息区与底部控制区的边缘虚化固定在视口，立体旋转后仍有柔和过渡。

- 首页在线音乐移除 WebDAV；音乐来源只显示当前来源设置。频谱查看新增每次询问，内置频谱可调用其他应用。
- 海报墙堆叠保留适当间隙并错落排列；下层封面长按松手可置顶，拖动可在同组任意层插入或换组，每组最多 10 张并保存层序。播放保留原完整弹窗，后方叠放相邻弹窗，左右滑动切歌，移除上一曲和下一曲按钮。
- 对照 Folia 重做凝彩的大色块逐字拼贴、绘光的光场与飘散径迹、回环的倾斜椭圆字素环；新增商籁的大小字穿插与几何线稿。保留全局字体和独立歌词配色。
- 全局搜索返回进入前的底栏页面，悬浮底栏的返回图标与目标一致；远程曲库搜索、音质和红心筛选合并后台标签更新，保留完成结果，避免筛选进度反复重置。

- 修复 TTML 重叠演唱和逐字 LRC/ELRC 的多行高亮；拉长音文字与发光同步逐字羽化，限制旧播放采样停滞时的时钟提前。
- Beautiful Lyrics 背景支持非当前行歌词模糊，补齐设置与音频信息页面的应用字体。
- 歌词分享新增旧版 1.2.7、Spotify、杂志、电影感、拍立得、书法等样式；旧版补齐圆角，网易云样式支持 Halcyon 或自定义署名。

- 彩虹色歌词改为整句渐变：当前高亮行共用一条七彩光谱，每个字只取自己所在位置的色段，逐字不再各自循环一遍彩虹，长时间观看不再晃眼睛。

### 音乐库与扫描

- 首页支持按任意歌曲标签配置自定义分类（如编曲家 / ARRANGER），接入显示与排序及 JSON / ZIP 备份恢复；流派、年份和自定义分类可批量写入对应标签，分隔符设置统一为可保存或取消的底部面板。

- WebDAV、SMB、FTP / FTPS 和 SFTP 支持在音乐库设置中管理，递归扫描共享目录、搜索、分类及连续播放；SFTP 支持服务器密钥指纹确认与变化拦截。
- 搜索「所有」页的文件夹歌单分类默认开启，兼容旧分类设置和备份；修复 Release 混淆导致艺术家传记的繁转简匹配组件初始化失败。
- 空曲库可以下拉刷新，修正空状态说明；音质筛选使用底部面板并实际应用到曲库。
- 曲库分析与音质筛选复用缓存，减少重复构建；双指缩放进入详细列表后请求原始高清封面。
- 文件夹卡片随宽度自动排列并居中，显示调节入口仅放在文件夹层次结构首页。
- 修复非沉浸专辑页的随机播放入口与按钮高度，移除首页和文件夹长按的多余遮罩。

- 从「本地扫描目录」移除文件夹只保存设置并提示，不再自动触发扫描（与勾选行为保持一致，需要更新音乐库时手动扫描即可）。

### 播放页与视频

- 收缩迷你播放条支持左右滑动，并显示切歌方向与目标歌曲提示。
- 横屏新增经典分栏布局：左侧大封面与右侧动态背景渐变衔接，歌名、艺术家长文本循环滚动，顶部播放控制下方保留歌词区域。
- Miuix 横屏侧边栏默认收起并支持背景模糊；可视化增加彩虹色选项，缩短波形进度指示线。
- 歌曲、专辑和 MV 评论恢复应用内评论界面。
- 设置新增「其他 → 视频播放器」，支持外部调用、播放视频和 M3U/M3U8、视频下载及 MP4 导出。
- 普通视频隐藏歌手和伴奏入口，提供 0.5x–5x 倍速侧栏；默认长按临时 2x，松手恢复原倍速，长按倍速可自定义。

### 设置与界面

- 统一底栏返回规则：子页面逐级返回，其他标签主页回到首页，首页主页直接退出；搜索优先收起输入法，底栏搜索回到进入前的标签，其他搜索入口按页面栈返回。仅当前 Pager 页面接收返回，防止相邻隐藏页面拦截以及切换动画期间的旧页面覆盖返回目标。

- 恢复音符与海浪背景的「传统」应用图标作为可选项，并同步应用内通知图标。

- 新增「打开应用进入播放界面」（设置 → 外观 → 底栏入口 → 启动时打开）：开启后打开应用直接进入当前播放界面，而不是启动页。

### 远程曲库

- 网易云登录后同步内容新增：每日推荐歌单（含每日推荐单曲榜）和心动模式歌单——每日推荐歌单最多同步 20 个，心动模式以最近播放/喜欢的歌曲为种子生成，随「同步」一起刷新。
- 自建的 Navidrome / OpenSubsonic / Emby / WebDAV 服务器可以直接填写 `http://` 明文地址（含公网 IPv6），不再强制 HTTPS；只有在地址里内嵌账号密码时才会拒绝，并且 HTTPS 请求不会被允许跳转到 HTTP。使用 HTTP 时服务器编辑页会提示数据可能在网络中被窃听。

English Changelog

### Lyrics

- Fixed overlapping TTML vocals and simultaneous word-timed LRC/ELRC lines. Held-note text and glow now share the timed feather mask, with bounded interpolation when playback samples stall.
- Beautiful Lyrics backgrounds support inactive-line blur; settings and audio information surfaces follow the application font.
- Added historical 1.2.7, Spotify, magazine, cinematic, polaroid, calligraphy and other lyric-card styles. The historical card has rounded corners; NetEase cards use Halcyon or a custom footer name.

- Rainbow lyrics now paint one gradient per line: the highlighted line shares a single seven-color spectrum and each character only shows its own slice, instead of every character sweeping the whole rainbow.

### Library and scanning

- Empty libraries support pull-to-refresh and show accurate guidance. Audio-quality filtering uses a bottom sheet and applies to the library.
- Library analysis and quality filters reuse cached results. Pinching into detailed rows loads original high-resolution artwork.
- Folder cards wrap according to available width and center their contents; display controls appear at the hierarchy root.
- Restored shuffle in non-immersive album pages, refined action heights, and removed extra long-press overlays.

- Removing a folder from Local scan directories only saves the selection and shows a hint; it no longer starts a scan on its own (matching the row checkbox). Run a manual scan when the change should apply.

### Player and video

- Collapsed mini players support horizontal swipes with direction and target-song previews.
- Added a classic landscape split with a full-height cover, a transition into the shared dynamic background, marquee metadata, compact header controls and a larger lyric area.
- Miuix landscape navigation starts collapsed and supports background blur. Visualizers have a rainbow option; waveform seek markers are shorter.
- Song, album and MV comments open the native comments interface.
- Added Other → Video player for external intents, video and M3U/M3U8 playback, downloads and MP4 export.
- Generic videos hide artist and accompaniment actions and offer a 0.5x–5x speed sidebar. Hold for temporary 2x by default, release to restore the selected speed, and customize the hold speed in the sidebar.

### Settings and interface

- Restored the traditional note-and-wave launcher icon as an optional choice and synchronized in-app notification icons.

- New "Open the player on launch" switch (Settings → Appearance → Bottom bar entries → Startup destination): opening the app goes straight to the now-playing screen instead of the startup page.

### Remote libraries

- Signed-in NetEase sync now also brings the daily-recommended playlists (including the daily recommended songs list, capped at 20 playlists) and a Heartbeat Mode playlist seeded by a recent/favorite song; all refresh with the same sync action.
- Self-hosted Navidrome / OpenSubsonic / Emby / WebDAV servers may use a plain `http://` address (including a public IPv6 one) instead of requiring HTTPS. Credentials embedded in the address stay rejected and an HTTPS origin is never allowed to redirect down to HTTP; the server editor warns that HTTP traffic can be intercepted.

Version
- Version name: `1.3.0`
- Version code: `40`

# 1.2.9

From `1.2.8` to `1.2.9`.

中文更新日志

### 升级须知

- 从旧版本覆盖安装后会提示是否清除数据，可一键前往系统应用信息或维护页面；恢复旧版本备份时会比对设置项，发现已移除、新增或格式变化的设置会建议重新配置，也可坚持恢复。
- 反馈问题前请确认使用最新版本，并在清除数据后的干净安装中复现；旧版本覆盖安装且未清除数据时，残留设置可能导致正常使用中不会出现的问题。

### 播放、音频与播放队列

- USB DAC「独占模式」改为真正的 AAudio Exclusive 开流：bit-perfect、不做重采样，失败时回退共享模式，设置页显示实际状态。
- 修复切歌时音频格式切换时序导致的杂音与中断；MP3 统一使用 FFmpeg 解码，改善部分设备跳歌和播放中途无声的问题；播放队列改为逐首流式保存，降低大队列切歌时的内存与写入开销。
- 启动时不再在主线程等待音乐库与播放队列恢复，老设备冷启动明显加快。
- 新增「冷启动自动扫描新增歌曲」（默认开启），本地与远程曲库每次冷启动都会检查新增歌曲。
- 迷你播放条与播放页之间改为连续形变过渡，上滑打开与下滑关闭均跟手，展开态、收缩态与普通底栏共用同一效果。
- 播放列表删除、拖拽排序不再关闭面板（`#604`）；无声 MV 暂停/继续立即同步（`#605`）；定时关闭倒计时直接显示在快捷区与更多菜单。

### 在线音乐

- 新增在线音乐账号作为音乐库来源：收藏歌曲作为音乐库，账号歌单显示在歌单页，听歌记录可并入最近播放。
- 支持播放音质与下载音质分别选择、播放缓存（切回已播歌曲不再重复下载，可在维护中清除）、下载到本地并写入完整标签、歌词、封面与翻译 / 音译，下载内容显示在文件夹的「本地下载」中。
- 支持在线 MV 播放与画质切换、评论区浏览 / 点赞 / 回复，艺术家图片、简介与专辑介绍可直接在线获取；播放页长按音质标签可切换音质，长按音频信息查看详细信息。
- 恢复在线音源插件支持：可从本地文件、链接或插件仓库导入，搜索来源按插件声明的平台自动生成；应用不内置任何音源。
- 首页右下角搜索入口可选择搜索本地音乐库或在线来源。
- 软件更新页右上角可选择稳定版或预发布渠道，并修复预发布版本号比较。

### 播放页与可视化

- 进度条新增波形与分段刻度两种样式：打开即逐步显示真实波形，暂停时保持形态轻微缩放；可调波形密度、峰值高度与缩放动画开关（`#674`，已修复待验证）。
- 可视化重做：默认曲线参考 BetterLyrics，律动粒子 / 共鸣琴弦 / 经典柱状 / 律动水波参考光锥重写，新增覆盖在封面上的频谱样式；所有样式高度统一并可调节，支持透明度与模糊，可用于全部横竖屏播放页。
- 播放页新增标题居中选项、查看 MV 操作（可加入快捷操作与竖向菜单），Apple Music 风格的收藏与更多按钮在 Apple Music 播放页默认开启。
- 歌词 HDR 高亮在支持 HDR 的屏幕上真正提亮长音发光与辉光进度条（Android 14 及以上）。
- 平板与手机横屏统一使用可展开的侧边栏，横屏液态玻璃播放条保持样式。

### 歌词与分享

- 逐字歌词动画参考 Apple Music：逐词上浮、渐变高亮、逐行弹簧跟随；新增「长音上浮与呼吸」开关，并修复靠近底部的歌词行丢失弹簧动画。
- TTML 注音按整词居中对齐（含一个词对应多段读音的情况）；TTML 支持文件偏移、父级时间与更多时间格式（`#676`，已修复待验证）。
- 在线匹配歌词可选择保存为外置 `.lrc` / `.ttml` 文件，不修改歌曲文件本身；保存后该歌曲优先显示外置歌词，修复未标注演唱者的 TTML 覆盖歌词居中设置的问题。
- 歌词分享卡片为 Apple Music 贴纸样式并新增一种简约大字样式，歌曲来源可识别时附带歌曲二维码；歌词视频分享修复换句时上一句残留。
- 深度适配小米 HyperOS 超级小岛 / 焦点通知歌词，在线歌曲也显示封面；歌词源支持 Lyrico Plugin API 5 规范插件。

### 音乐库、扫描与标签

- 两阶段扫描：几秒内先显示全部歌曲与封面，后台再补全完整标签；音乐库改为下拉刷新。
- 扫描目录勾选仅保存设置并提示手动扫描，可按需选择扫描或强制重扫，离开设置页不再因此自动扫描。
- 修复最近播放切换标签及滑动预览时内容错位、日期标题被遮挡的问题；补全在线歌曲历史信息，支持封面展示、播放及更多菜单。
- 音乐库支持双指缩放在列表、封面网格与详细信息视图之间切换，切换时封面连续过渡。
- 修复专辑名与所在文件夹同名时显示为「未知专辑」；自定义艺术家分隔符修改后立即重新分组，支持一行输入多个符号，字母分隔符不再误拆单词（`#675`，已修复待验证）。
- 艺术家图片来源新增多个可选来源并可排序，同名艺术家优先精确大小写匹配（`#668`，已修复待验证）；专辑介绍与艺术家简介每次可选择获取来源。
- 音乐库与歌单支持红心 / 星级漏斗筛选；标签编辑器改为分卡片布局。

### 设置、界面与兼容性

- 界面整体打磨：统一弹层、卡片与对号样式，设置页顶栏支持渐进模糊（可关闭），首页快捷按钮与功能块分开配置并新增多种功能块风格；优化歌词页进入时的字号过渡、沉浸歌词封面切歌手势和升级提示文案，以及大量间距、图标与细节调整。
- 设置搜索覆盖各级页面中的具体选项，并能跳转到对应位置、自动展开所在弹层。
- 设置向导新增音乐库来源、冷启动自动扫描、底栏样式、浏览页流光（低端设备建议关闭）与播放页背景明暗选项；修复向导跳转设置页后反复覆盖的问题。
- 新增土耳其语与阿拉伯语，共支持 10 种界面语言并适配 RTL 布局；内置 Inter 与 MiSans 字体。
- 修复部分设备闪退与卡顿：超级岛歌词闪退、闪退日志过大导致打开卡顿甚至崩溃、老设备启动缓慢、车机合并搜索入口无法取消等。
- 桌面组件暂停时停止计时（`#611`，已修复待验证）；开头空白歌词可拖动跳转（`#615`，已修复待验证）。

English Changelog

### Upgrade notes

- After installing over an older version, Halcyon offers to clear app data and can open system App info or the Maintenance page. Restoring an older backup compares settings keys and suggests reconfiguring when settings were removed, added, or changed format; you can still restore anyway.
- Before reporting a problem, please use the latest version and reproduce it on a clean install after clearing app data. Stale settings from an old install can cause bugs that do not occur in normal use.

### Playback, audio, and queue

- USB DAC exclusive mode opens true AAudio Exclusive: bit-perfect without resampling, shared fallback on failure, and the real status in settings.
- Fixed crackles and dropouts caused by audio-format switching order on track changes; MP3 now uses FFmpeg in every decoder mode to address skipped tracks and mid-song silence on some devices. The queue is saved song by song, reducing memory and writes for large queues.
- Startup no longer waits on the main thread for the library and queue to restore, so cold starts on older devices are much faster.
- New "Scan for new songs on cold start" (on by default) for local and remote libraries.
- The mini player morphs continuously into the player: swipe up to open and down to close, both following the finger, for expanded, collapsed, and standard docks alike.
- Removing or reordering queue items no longer closes the sheet (`#604`); silent MV pause/resume syncs immediately (`#605`); an active sleep timer shows its countdown in shortcuts and the more menu.

### Online music

- An online music account can be used as the library source: liked songs become the library, account playlists appear under Playlists, and listening history can merge into Recently Played.
- Separate playback and download quality, a playback cache (replaying a song does not download it again; clearable in Maintenance), and downloads with full tags, lyrics, artwork, and translation / transliteration, listed under Folders → Local downloads.
- Online MV playback with quality switching, comments with likes and replies, and online artist images, biographies, and album introductions. Long-press the quality badge to switch quality; long-press audio details to see stream info.
- User-supplied online source plugins are supported again, imported from local files, links, or plugin repositories; search sources come from the platforms each plugin declares. No sources are bundled.
- The home search button can search the local library or an online source.
- The update page can check the Stable or Prerelease channel, and prerelease version comparison is fixed.

### Player and visualizers

- New Waveform and Segments progress bars: the real waveform appears progressively right away and keeps its shape (slightly scaled) when paused; density, peak height, and the scale animation are adjustable (`#674`, fixed, pending verification).
- Visualizers rebuilt: the default curve follows BetterLyrics, the particle / string / bar / wave styles are rewritten after ConePlayer, and a new spectrum overlays the album cover. All styles share one adjustable height, support opacity and blur, and work on every portrait and landscape player.
- The player adds a centered-title option and a View MV action (available in quick actions and the vertical menu). Apple Music-style favorite and more buttons are on by default on the Apple Music player.
- Lyric HDR highlight now truly brightens sustain glow and the glow progress bar on HDR-capable screens (Android 14+).
- Tablets and landscape phones use an expandable side rail; the landscape liquid-glass mini player keeps its style.

### Lyrics and sharing

- Word-by-word lyrics follow Apple Music: per-word lift, gradient fill, and per-line spring follow. A "long-note float and breathe" switch is added, and the lowest lyric lines no longer lose their spring animation.
- TTML readings are centered over whole words, including words with several reading segments. TTML honors file offsets, parent timing, and more time formats (`#676`, fixed, pending verification).
- Online lyric matches can be saved as external `.lrc` / `.ttml` files without modifying the audio file; the saved file is then preferred for that song. TTML without singer assignments no longer overrides the selected lyric alignment.
- Lyric share cards use the Apple Music sticker layout plus a new bold minimal style that adds a song QR code when the source is recognized. Lyric video sharing no longer leaves the previous line behind.
- Deep HyperOS Super Island / Focus notification lyrics, now also showing artwork for online songs; lyric sources support Lyrico Plugin API 5 plugins.

### Library, scanning, and tags

- Two-stage scanning shows all songs and artwork within seconds, then completes full tags in the background; the library uses pull-to-refresh.
- Selecting scan folders only saves the selection and prompts for a manual scan. Choose Scan or Force rescan as needed; leaving settings no longer starts a scan because of selection changes.
- Fixed incorrect content during Recently Played tab switches and swipe previews, and hidden date headings. Online song history now retains the information needed for artwork, playback, and the more menu.
- Pinch to switch the library between list, cover grid, and detail views, with continuous artwork transitions.
- Albums named like their folder no longer show as "Unknown Album"; custom artist separators regroup immediately, accept several symbols on one line, and letter separators no longer split words (`#675`, fixed, pending verification).
- More selectable, reorderable artist-image sources, preferring exact-case artist matches (`#668`, fixed, pending verification); album introductions and artist biographies let you pick the source each time.
- Library and playlist loved / star-rating funnel filters; the tag editor uses section cards.

### Settings, interface, and compatibility

- Broad interface polish: consistent sheets, cards, and check marks, optional progressive blur on settings top bars, separately configured home shortcuts and feature tiles with new tile styles, lyric-page entry sizing, immersive-lyrics cover gestures, upgrade prompts, and many spacing, icon, and detail refinements.
- Settings search covers specific options on every level and jumps to them, opening the containing sheet when needed.
- The setup wizard adds library source, cold-start scanning, dock style, browse-page flow background (not recommended on low-end devices), and player background brightness; it no longer keeps covering settings pages it opens.
- Turkish and Arabic added for 10 interface languages with RTL layout; bundled Inter and MiSans fonts.
- Fixed crashes and stalls on some devices, including the Super Island lyric crash, oversized crash logs that stalled or crashed the log viewer, slow startup on older devices, and the car-display merged search entry that could not be removed.
- Widgets stop their timer while paused (`#611`, fixed, pending verification); opening blank lyrics can be scrubbed (`#615`, fixed, pending verification).

Version
- Version name: `1.2.9`
- Version code: `39`

# 1.2.8

From `1.2.7` to `1.2.8`.

中文更新日志
- 新增可选的「所有文件访问权限」入口，方便完整扫描和编辑本地音频；快速增量扫描加入轻量文件内容指纹，外部编辑歌曲标签但保留原修改时间时也能识别变化，避免继续沿用旧缓存。
- 非全标签扫描改为按系统媒体库收录音频（扩展名与文件大小），不再因时长未写入或文件对应用不可见而漏歌。
- 列表、播放页、通知和更多菜单统一按当前歌曲解析封面，同一专辑不同内嵌封面不再串图。
- 音乐库支持单行列表、双列/多列列表和封面网格，可通过双指缩放切换布局，并按手机/平板分别设置封面网格列数；切换布局会尽量保持当前位置，侧边快速定位条在各布局中都支持拖动。
- 双列歌曲标题支持来回滚动显示；可从歌曲名识别 `feat.` / `ft.` / `featuring` 艺术家，并改进歌曲、歌单和文件夹歌单的排序、筛选、范围选择及拖拽操作。
- 艺术家图片支持 Last.fm、Spotify 和网易云来源、独立优先级与自动下载策略；语言、图片地区和来源分开保存，精确匹配失败时再回退到不区分大小写，并提供缓存清理和占位图过滤。艺术家简介下载默认改为所有网络。
- WebDAV 目录支持搜索、收藏整个目录和按目录创建歌单；远程目录加载、分页和 FLAC 元数据处理更稳定。LX 源导入会识别网页、JSON 配置和网盘分享页并给出明确提示。
- 播放队列保留重复歌曲的实际队列位置，恢复队列和跨来源跳转更可靠；播放/暂停状态增加异步命令确认与乐观状态投影，修复按钮图标反转、暂停后继续反向切换等问题。
- 蓝牙音频断开和系统音频路由丢失时会按设置暂停播放，连接后可自动播放；交叉淡入淡出、系统 Dolby/FFmpeg 自动解码、音频输出状态和投放设备同步得到强化。
- 重做歌词解析和打轴流程，支持更完整的 LRC/ELRC/TTML 处理、逐词时间轴、内嵌歌词与旁车文件导出；歌词页和非沉浸迷你歌词恢复羽化、逐字推进、弹簧换行、偏移与对齐过渡。罗马音 + 原词 + 翻译时，原词与上方罗马音、下方翻译的垂直间距对齐（`#602`）。
- ColorOS Live Lyrics Bridge 4.0 的锁屏歌词发送改为跟随当前 MediaItem，换曲清理旧歌词并保留一次兼容重发；Android 16 实时活动、桌面歌词、状态栏歌词和小米超级岛的同步与失败重试更稳定。
- 底栏统一接入普通、悬浮和液态玻璃样式，支持圆角和液态玻璃参数自定义；系统栏隐藏/显示不再留下错误占位，ColorOS 手势栏也保持底栏抬高，底栏与迷你播放条保留连续收缩动画，收缩态播放条贴住两侧按钮。
- 歌曲评分、定时关闭、变速变调、歌词偏移、音频工具和歌曲标签入口统一使用 Miuix BottomSheet 风格，整理卡片边界、滑块、确认按钮和底部留白；播放页与列表操作菜单支持独立排序和隐藏。
- ZIP 备份可包含自定义字体、歌词源插件、音乐库展示设置和更多应用数据，并支持按分类恢复；维护页补充缓存清理与恢复默认配置。
- 日志页直接读取当前进程 logcat，导出报告自动附带应用/设备信息、`getprop` 与可读取的 `build.prop`，便于提交可复现的播放、歌词和扫描问题。
- 增加 Android TV 入口和本地 MV 画中画/横屏体验，艺术家、专辑、听歌统计和封面加载继续采用延迟解析与缓存，降低大曲库打开时的卡顿。

English Changelog
- Added an optional “All files access” entry for complete local-library scanning and audio-tag editing. Fast incremental scans now use a lightweight content fingerprint, so tag edits that preserve the file timestamp still invalidate stale cache rows.
- Non-full-tag scans now keep system MediaStore audio by extension and file size, so tracks are no longer dropped when duration is missing or the file is hidden from the app process.
- Artwork is resolved per current song across lists, the player, notifications, and more menus, so mixed embedded covers in one album no longer share a single picture.
- The library now supports single-column list, two-/multi-column rows, and cover grids with pinch-to-switch layouts and separate phone/tablet grid-column settings. Layout changes preserve the current position when possible, and the side fast-index bar remains draggable in every layout.
- Long titles in the two-column list can marquee, and `feat.` / `ft.` / `featuring` artists can be extracted from song titles. Sorting, filtering, range selection, and drag actions are refined across songs, playlists, and folder playlists.
- Artist artwork supports Last.fm, Spotify, and NetEase sources with independent priority and download policies. Language, image region, and source are stored separately; exact-case matching is preferred before case-insensitive fallback, with cache cleanup and placeholder filtering. Artist-biography downloads now default to all networks.
- WebDAV directories support search, collecting a whole directory to Favorites, and creating a playlist from a directory. Remote loading, pagination, and FLAC metadata handling are more reliable. LX imports now explain when a URL is an HTML page, JSON configuration, or cloud-share page instead of a JavaScript source.
- Queue entries retain their actual position even when the same song appears more than once. Queue restoration and cross-source navigation are more reliable, while asynchronous transport acknowledgement and optimistic projection fix play/pause glyph inversion and repeated reverse toggles.
- Bluetooth audio disconnects and lost system audio routes can pause playback according to the setting, while reconnecting can auto-play. Crossfade handoff, system Dolby/FFmpeg auto-decoding, realtime output status, and casting-device synchronization are improved.
- Reworked lyric parsing and timing flows with broader LRC/ELRC/TTML handling, word timing, embedded lyrics, and sidecar export. Lyric pages and non-immersive mini lyrics restore feathered word progression, spring line-wrap transitions, offset control, and alignment animation. Romanization-above and translation-below now share the same gap from the original line (`#602`).
- ColorOS Live Lyrics Bridge 4.0 now publishes lock-screen lyrics through the current MediaItem, clears stale lyrics on track changes, and keeps one compatibility republish. Android 16 Live Updates, desktop/status-bar lyrics, and Xiaomi Super Island synchronization and retry handling are more robust.
- Bottom docks now share Normal, Floating, and Liquid Glass implementations with configurable corner radius and Liquid Glass parameters. System-bar hide/show no longer leaves incorrect reserved space, ColorOS gesture-bar layouts keep the dock lifted, and the compact mini-player stays adjacent to the side buttons during the collapse animation.
- Rating, sleep timer, speed/pitch, lyric-offset, audio-tool, and tag-entry sheets now follow the Miuix BottomSheet presentation with cleaner card boundaries, sliders, confirmation buttons, and spacing. Player and list action menus can be independently reordered or hidden.
- ZIP backups can include custom fonts, lyric-source plugins, library-presentation settings, and more app data, with category-based restore. Maintenance adds cache cleanup and restore-defaults controls.
- The log screen reads the current process logcat directly. Exported reports include app/device context, `getprop`, and readable `build.prop` files to make playback, lyric, and scan reports self-describing.
- Added Android TV entry points and improved local-MV picture-in-picture/landscape handling. Artist, album, listening-statistics, and artwork screens use deferred parsing and caching to reduce large-library startup work.

Version
- Version name: `1.2.8`
- Version code: `36`

# 1.2.7

From `1.2.6` to `1.2.7`.

中文更新日志
- 设置下拉项不再用「当前：xxx」当说明，改为功能注释；「保留隐藏系统栏的占位」默认关闭。搜索跳转按条目键打开对应三级页并滚到那一行（如 Apple Music 流光速度），对齐小米设置的 preference key 定位。
- 设置搜索会记下历史；点结果跳到那一条设置并高亮，不再滚到整张卡片或同页另一块。歌曲信息修改时间用系统 utime 写入（`#581`）。
- 传记源菜单改为左右分栏：语言名（English / 日本語）左对齐，右侧用维基 / Last.fm / 网易云图标切换来源，不再按 VPN 自动换源（`#579`）。
- 歌词来源优先级用右侧复选框开关，不再用滑动开关（`#580`）。
- 从播放页进入艺术家 / 专辑后再返回，直接回到播放页，不再闪一下底下的列表（`#564`）。
- 艺术家传记语言与艺术家图片地区分开保存，互不影响（`#578`）。
- 底栏「设置」改为一级页：选中后保留底栏，不再当成叠在首页上的二级页。从设置长按迷你条跳回歌曲列表后，设置按钮仍可切换回去。
- 歌曲信息条目和播放列表顶栏可在设置里排序、隐藏；点击修改时间可编辑文件时间。
- 列表可在单行 / 多行 / 网格间切换。开头空白歌词支持拖动跳转。沉浸歌词标题下移，不再压在封面上。
- ZIP 备份会打包自定义字体，恢复时写回本机并保留系统字体路径；播放页迷你歌词不再为未唱到的 x-bg 预留下空白行。
- 艺术家封面：文件夹匹配跟随「标签忽略大小写」；下载源优先精确大小写并跳过占位图；长按预览当前显示的图，下载图标题带上来源。专辑分类进详情不再先转圈；听歌统计最爱专辑用原图。
- 歌词来源可单独开关并修正文案；听歌统计阈值改为 0–100% / 0–6 分钟滑块；歌曲信息显示播放次数和听歌时长。
- 日志页改为直接读取本进程 logcat（不再落盘 TSV、取消 3000 条上限）。导出完整 logcat，清空只清界面快照。
- 播放页会读取歌曲目录里的 cover.jpg / folder.jpg 等封面。自动解码时系统有杜比解码器走系统，没有才回退 FFmpeg，避免 FFmpeg 音量偏小、放不出 6 声道。
- LX 源导入会拒绝网页 HTML（提示用 .js 直链）；在线歌词覆盖更多平台；下载会写入封面和歌词。介绍页会抽取 latest.js，青听 JSON/网盘分享页给出明确错误；聚合 API 源的 303 跳转和请求体解析已对齐。
- 新增统一「投放设备」页：集中提供系统音频输出、Chromecast 和 DLNA MediaRenderer；DLNA 使用应用内局域网媒体服务投放当前歌曲，并同步投放状态。
- 播放页新增流光、波形和分段刻度进度条，以及全宽流光曲线 / RawS 镜像频谱可视化；可视化样式统一收进设置，Apple Music 播放页保持原本布局（`#539`）。
- Apple Music 流光增加独立速度调节；Beautiful Lyrics 补充速度、亮度和模糊调节。当前歌曲流光可延伸到首页、音乐库和列表页，并与沉浸播放页 / 歌词页统一坐标、取色和过渡（`#522`、`#551`）。
- 封面改为按当前歌曲解析：同一专辑含多张内嵌封面时，播放页、迷你播放条、更多菜单、通知、锁屏与封面取色保持一致；补充旧版 MediaSession / OEM 锁屏封面兼容（`#405`、`#514`、`#541`）。
- 新增实时音频输出面板，显示音源、实际播放链、重采样状态与输出设备；原有长按音频面板 / 系统输出选择手势与信息胶囊切换开关互不冲突（`#393`、`#507`）。
- 均衡器新增独立总增益，在全部软件音效之后以平滑增益统一调整音量，并提示正增益的峰值限制与削波风险。
- 频谱查看器补充 5 kHz / 10 kHz / 15 kHz / 20 kHz 频率刻度，优化高采样率频谱布局并保留 Aspect Pro / Kaspek 外部入口。
- 完善交叉淡入淡出：提前把界面交给已经淡入的下一首，去除切换点的暂停与爆音，稳定长时长交叉区间，并在暂停状态切歌时继续保持暂停（`#403`、`#512`、`#513`）。
- 播放页音质 / 音频信息 / 输出设备胶囊可分别显示；ReplayGain 可合并进音频信息或作为独立胶囊，胶囊字体跟随播放页字体。Hi-Res 封面标识默认关闭（`#393`）。
- 播放页和歌曲列表的「更多操作」支持分别排序、隐藏和恢复默认布局；封面长按预览新增独立开关（`#508`、`#549`）。
- 播放页迷你歌词新增独立缩放、字号、行距与对齐设置；暂无歌词保持居中，修复 00:00 歌词顶边、滚动越界和回退抖动（`#301`）。未唱到的 x-bg 和声不再预留下空白行。
- 内置 LunaBeat TTML Hub 歌词源，支持搜索高精度逐拍 TTML；Lyrico 匹配结果显示封面，并完善插件运行时与来源导入（`#506`）。
- 歌词点击支持逐字精确定位与连续时间跳转，新增可关闭的扩散轮廓反馈；开头模板歌词按连续进度 seek，避免短标题只能跳到 00:00（`#548`）。
- 开头空白可用模板显示歌曲名、艺术家、专辑、流派、年份等元数据；完善长音高亮、Apple 风格间奏等待符、暂停时仅高亮当前句和沉浸歌词区域横滑切歌（`#516`、`#517`、`#518`、`#551`）。
- 歌词样式中的非当前歌词模糊同步到设置页；桌面歌词修复逐字推进卡顿、锁定触控死区、宽度与封面内容色同步，SuperLyric 增加失败重试（`#509`、`#510`、`#515`、`#536`、`#547`）。
- LX 在线搜索增加网易云、QQ 音乐、酷狗和咪咕横向来源切换，并完善加密 LX 用户源运行时；修复酷狗结果无法播放、网易云结果缺少封面、返回后退出 LX 页和冗余来源提示（`#201`、`#540`）。
- WebDAV 自动备份会发现并提示较新的云端备份，可预设默认恢复分类；本地 / WebDAV 备份新增艺术家与专辑置顶等音乐库展示设置（`#345`）。
- 歌单与文件夹歌单的星级 / 红心筛选新增独立开关；音乐库增加列表 / 网格布局并在切换时保持当前位置，修复文件夹歌单排序跳到底部（`#267`、`#374`、`#530`、`#551`）。
- 搜索结果新增插入下一首、追加队尾或替换队列三种播放策略；修复重复条目身份、播放后键盘未收起和 LX 播放页返回链路（`#543`、`#546`）。
- 听歌统计可分别设置计次所需的播放比例与时长；修复日历切换时封面 / 全局图片资源异常，曲库分析图例支持长按查看对应歌曲（`#172`、`#521`）。
- 点击通知或锁屏媒体卡片可按设置直接进入播放页；修复锁屏、第三方灵动岛等 MediaSession 控制切歌卡住或上一首被解释为重播当前曲，并保持暂停切歌不自动播放（`#415`）。
- 艺术家传记增加网易云与 Wikipedia 跳转，国内网络下可回退加载；匹配优先精确大小写并在无精确结果时回退到不区分大小写（`#505`、`#545`）。
- 首页 AI 播放助手默认开启并显示实际曲库歌曲数，卡片改为浅蓝 / 浅绿渐变；设置向导流光与关于页统一，改善浅色 / 深色标题对比度和悬浮底栏高亮状态（`#550`）。
- 修复「全部随机」只改队列未切换播放模式、继续播放来源判断、最近听过手动播放来源、液态玻璃高亮与底栏状态、封面网格清晰度和布局切换定位等问题（`#519`、`#520`、`#542`、`#550`）。

English Changelog
- Dropdown settings use descriptive summaries instead of “Current: …”, and hidden system-bar space reservation is off by default. Search opens the matching tertiary page and scrolls to that row (for example Apple Music flow speed), following Xiaomi Settings’ preference-key jump.
- Settings search stores history and jumps to the matched preference instead of the whole card. Song-info modified time uses utime so saving no longer fails on scoped storage (`#581`).
- The biography source sheet uses left-aligned language names with Wikipedia / Last.fm / NetEase icons, and source choice is manual instead of VPN-based (`#579`).
- Lyric source priority uses checkboxes on the right instead of switches (`#580`).
- Returning from the artist or album page opened from the player goes straight back to the player instead of flashing the page underneath (`#564`).
- Artist biography language and artist-image region are stored separately and no longer affect each other (`#578`).
- Dock Settings is now a first-level tab: the bottom bar stays selected on Settings instead of pushing it as a secondary page. Long-pressing the mini player from Settings still lets the Settings tab switch back from the song list.
- Song-info fields and the queue toolbar can be reordered or hidden in Settings. Tapping Modified time edits the file timestamp.
- Song lists cycle list / multi-row / grid. Opening lyrics can be dragged to seek. Immersive lyric titles sit below the cover.
- ZIP backups pack custom fonts and restore them locally while keeping system font paths. Player mini lyrics no longer reserve empty x-bg rows.
- Artist covers follow the library ignore-case setting, skip placeholder download images, preview the currently visible image, and show the download source. Album-category details no longer flash a spinner; analytics favorite albums use original artwork.
- Lyric sources can be enabled independently. Play-count thresholds are 0–100% / 0–6 minute sliders. Song info shows play count and listen time.
- The log screen now reads this process logcat directly (no TSV snapshot, no 3000-entry cap). Export dumps full logcat.
- The player reads folder sidecar covers such as cover.jpg. Auto decoder uses the system Dolby decoder when present and falls back to FFmpeg only when the device has none, so 6-channel output is preserved.
- LX source import rejects HTML pages, online lyrics cover more platforms, and downloads embed cover art and lyrics.
- Added a unified Casting Devices page for system audio routes, Chromecast, and DLNA MediaRenderers. DLNA serves the current track through an in-app local-network media server and reports active casting state.
- Added glow, waveform, and segmented progress styles plus full-width flowing-curve / RawS mirrored-spectrum visualizers. Visualizer selection now lives in settings while the Apple Music player keeps its original layout (`#539`).
- Added an independent Apple Music flow-speed control and Beautiful Lyrics speed, brightness, and blur controls. The current-track flow can extend across Home, Library, and list pages with shared coordinates, palette, and transitions on immersive player / lyrics pages (`#522`, `#551`).
- Artwork is resolved per current track: albums containing multiple embedded covers now stay consistent across the player, MiniPlayer, action sheets, notifications, lock screen, and palette extraction. Legacy MediaSession / OEM lock-screen artwork compatibility is included (`#405`, `#514`, `#541`).
- Added a realtime audio-output panel for source format, effective playback chain, resampling state, and output device. Existing long-press audio-panel / system-route gestures remain independent from the information-capsule cycling option (`#393`, `#507`).
- Added an independent equalizer master gain applied smoothly after all software effects, with peak-limiter and clipping guidance for positive gain.
- Added 5 kHz / 10 kHz / 15 kHz / 20 kHz frequency marks to the spectrum viewer, refined high-sample-rate layout, and retained Aspect Pro / Kaspek launchers.
- Refined crossfade to hand the UI to the incoming track as it fades in, remove the pause/click at the transition boundary, stabilize long overlap intervals, and preserve the paused state when skipping (`#403`, `#512`, `#513`).
- Quality, audio-information, and output-device capsules can be shown independently. ReplayGain may be merged into audio details or shown as a separate capsule, capsule typography follows the player font, and the Hi-Res cover badge is off by default (`#393`).
- Player and list action menus can be independently reordered, hidden, or reset. Artwork long-press preview now has its own switch (`#508`, `#549`).
- Added independent scale, font-size, spacing, and alignment controls for player mini lyrics. No-lyrics content remains centered, and 00:00 top alignment, overscroll, and backward-jump issues are fixed (`#301`). Inactive x-bg backing vocals no longer reserve empty rows.
- Bundled a LunaBeat TTML Hub source for high-precision beat-timed TTML. Lyrico matches now show artwork, and plugin runtime / source importing is more complete (`#506`).
- Lyric taps support exact word timing and continuous timestamp seeking with an optional expanding outline response. Opening-template lyrics use continuous seeking so short titles no longer remain stuck at 00:00 (`#548`).
- Opening gaps can show title, artist, album, genre, year, and other metadata through a template. Sustained-word highlights, Apple-style interlude wait marks, paused current-line-only highlighting, and optional lyric-area swipe-to-skip are refined (`#516`, `#517`, `#518`, `#551`).
- Non-current lyric blur is synchronized with the Settings page. Floating lyrics fix word-progress stutter, locked touch dead zones, width / artwork-content-color sync, and SuperLyric gains retry handling (`#509`, `#510`, `#515`, `#536`, `#547`).
- LX online search now switches horizontally between NetEase Cloud Music, QQ Music, KuGou, and Migu, with expanded encrypted LX user-source runtime support. Fixed unplayable KuGou results, missing NetEase artwork, incorrect back navigation, and redundant source notices (`#201`, `#540`).
- WebDAV automatic backup detects newer cloud backups and can remember default restore categories. Local / WebDAV backups now include library-presentation state such as pinned artists and albums (`#345`).
- Added independent rating / favorite filter switches to playlist and folder-playlist pages. The library gains list / grid layouts that keep the current position, and folder-playlist sorting no longer jumps to the bottom (`#267`, `#374`, `#530`, `#551`).
- Search results can insert after the current item, append to the queue, or replace the queue. Fixed duplicate queue-entry identity, keyboards remaining open after playback, and LX player back navigation (`#543`, `#546`).
- Listening-count percentage and elapsed-time thresholds are configurable. Fixed calendar navigation causing artwork / global-image loss, and analytics legends can be long-pressed to inspect matching songs (`#172`, `#521`).
- Notification or lock-screen media cards can open the player directly. Fixed lock-screen and third-party Dynamic Island MediaSession controls freezing on skip or treating Previous as replay-current, while paused skips remain paused (`#415`).
- Artist biographies add NetEase and Wikipedia destinations, with fallback loading on mainland networks. Matching prefers exact case and falls back to case-insensitive results when needed (`#505`, `#545`).
- The Home AI playlist assistant is enabled by default, shows the actual library track count, and uses a light-blue / light-green gradient. Setup-wizard flow now matches the About page, with improved light / dark title contrast and floating-dock selection state (`#550`).
- Fixed Shuffle All changing only the queue, continue-playback source detection, manual Recent Plays source tracking, Liquid Glass highlights / bottom-dock state, grid artwork sharpness, and layout-switch positioning (`#519`, `#520`, `#542`, `#550`).

Version
- Version name: `1.2.7`
- Version code: `35`

# 1.2.6

From `1.2.5` to `1.2.6`.

中文更新日志
- 伴奏不再打包人声分离模型，改回实时中央声道衰减。平板 Apple Music 收起歌词时封面按剩余高度约束，不再盖住歌名。无损胶囊改用 Apple Music 波形标，Hi-Res 封面角标默认用内置金标。歌曲列表杜比角标改用 Apple Music 的双 D 标志。
- 动态封面不再先清空再扫盘：静态封面一直垫底，视频出第一帧再淡入；查找改为索引缓存，避免 SAF/大目录 listFiles 卡到十几秒并闪一下。
- 首次打开会进入全屏流光设置向导（miuix-blur 背景，风格对齐系统开机引导）。播放页杜比胶囊改用 Apple Music 的 Dolby Atmos 标志。
- 播放页背景选项改为短名「Apple Music / Beautiful Lyrics」；选中 Apple Music 后才出现「动态效果」开关。外观与主页拆成主题、系统栏、壁纸、播放页、列表等三级页。「封面与影像」改名为「封面与 MV」。传记地区改为国家名。播放列表「来源」增加链接图标。日志页背景与其他设置页对齐。
- 设置向导底部「下一步」避开迷你播放条。CoverFlow / MV 横屏作为默认样式时不再叠一层返回到自适应播放页。Apple Music 平板横屏改为收起时封面居中、展开时左封面右歌词。播放页时间/音质胶囊跟随西文字体，底部「词 / 播放模式 / 队列」图标加大。
- 播放页音质胶囊改为 Apple Music / Flamingo 风格：波形图标 +「无损 / Hi-Res」，不再用 ∞ Apple Lossless。
- 播放页专辑封面任意位置下拉即可最小化，不再只认顶部一小条。
- 艺术家封面、动态封面、MV 归到同一级「封面与影像」设置；扫描菜单不再夹艺术家封面目录。
- 专辑/艺术家/文件夹等列表在内容算完前显示加载，不再先闪「未找到」或点进去像卡住。
- 开启 Apple Music 播放页后，平板横屏使用封面居中的 AM 布局，不再沿用左封面右歌词。
- 设置增加向导；搜索命中后跳到整块开关卡片并闪两下（例如「播放页显示歌曲注释」）。
- 按最新 ColorOS Live Lyrics Bridge 4.0 播放器接入协议补回锁屏岛歌词：首曲首次发布前把完整 `lyricInfo` 写入当前 MediaItem，换曲立即清理旧歌词，800ms 仅做一次兼容性重发，开启锁屏歌词时 TITLE/ARTIST 保持歌曲身份。模块模式额外提供 `rawLyric` 逐字时间轴与同时间戳翻译行。
- 隐藏状态栏/导航栏时 BottomSheet 不再把系统栏顶回来挡住滑块；横屏歌词样式表可滚动。歌词页右上角更多菜单始终提供歌词显示/样式设置，不再仅限平板沉浸横屏。
- 修复约 392–393dp 宽屏上艺术家页 Tab 被挤扁（`#503`）；传记 Tab 隐藏多选/搜索/排序，地区列表将 English / 简体中文 / 日本語 置顶，并改用 Last.fm API + Wikipedia 以便国内无 VPN 加载（`#504`）。
- Apple Music 播放页底部中间按钮由歌曲信息改为播放模式。
- 艺术家页在「发行专辑」和「MV」之间新增 Last.fm 传记 Tab（`#496`），可按官方站点切换 English / Deutsch / Español / Français / Italiano / 日本語 / Polski / Português / Русский / Svenska / Türkçe / 简体中文。
- 文件夹层次详情页加入面包屑导航（`#497`）；非当前层改为灰色，点击父目录会进入该层但保留更深的路径，可再点回去（`#500`）。
- 搜索栏移到底栏：左侧为进入搜索前的 Tab 图标，右侧为加长搜索框；新增「再次进入搜索」设置（清空 / 保留 / 全选上次内容）。
- 歌曲信息条目可跳转到对应艺术家、专辑、目录、格式和音质页；从播放页跳转会收起播放覆盖层。在文件夹层次页打开「目录」不再把播放页留在上层（`#499`）。
- 「继续播放」只在当前分类就是播放来源时隐藏，歌曲碰巧在列表里不再误藏（`#492`）。
- 从当前播放列表或长按迷你条跳转播放来源时，会定位到正在播放的歌曲；覆盖音频格式/音质详情、文件夹层次、文件夹详情和文件夹歌单（`#494`、`#498`）。
- 从播放页、歌曲详情页、歌词页跳转到其他页面时，不再闪一下播放页下面的页面（`#495`）。
- Apple Music 歌词页的「文 A / 麦克风」仅在控制层可见时显示，全屏歌词两秒后随 chrome 隐藏；封面滑到歌词使用共享元素形变。
- 逐字假名按 TTML 时间跨度对齐，避免挤在一起或吞字；切歌/跳过改为本地队列立刻换曲。
- 液态玻璃底栏的发光描边补到迷你播放条和搜索圆块；小米超级岛控制图标和桌面歌词浮层边框更完整。
- 杜比（AC-3 / E-AC-3 / AC-4）音源播放页只保留双 D 杜比标识，不再叠加 Hi-Res 的 ∞。

English Changelog
- Karaoke accompaniment no longer ships a stem-separation model and uses realtime center-channel reduction again. Collapsed tablet Apple Music cover is sized to remaining height so it no longer covers the title. The lossless capsule uses Apple Music's waveform mark, the Hi-Res cover badge defaults to the bundled gold badge, and song-list Dolby tags use Apple Music's double-D mark.
- Dynamic covers keep the static artwork visible until the first video frame; lookup uses a folder index so SAF/large-folder scans no longer stall for ~20s or flash.
- First launch opens a full-screen flowing-light setup wizard. The player quality capsule uses Apple Music's Dolby Atmos mark.
- Player quality capsule now uses an Apple Music / Flamingo waveform + Lossless/Hi-Res mark instead of ∞ Apple Lossless.
- Pull down from anywhere on the album cover to minimize the player, not just the top edge.
- Artist covers, dynamic covers, and music videos share one Cover and video settings page instead of living under Scan vs Appearance.
- Album, artist, and folder screens show a spinner until their lists resolve instead of flashing “not found” or hanging on tap.
- Apple Music player style now has a matching centered landscape tablet layout.
- Settings gain a setup wizard, and search jumps to the whole switch card and flashes it twice.
- Restored ColorOS Live Lyrics Bridge 4.0 alignment: pre-seed `lyricInfo` in the first MediaItem, clear it on track changes, keep TITLE/ARTIST as song identity while lock-screen lyrics are on, and retain one delayed compatibility republish (`#444`).
- Stop artist tabs from being crushed on ~392–393dp widths (`#503`). Hide multi-select/search/sort on the biography tab, pin English / 简体中文 / 日本語 in the region list, and load bios via the Last.fm API plus Wikipedia without a VPN (`#504`).
- Apple Music player footer center button is now playback mode instead of song info.
- Artist pages gain a Last.fm biography tab between release albums and music videos (`#496`), with the official Last.fm language switcher (English, Deutsch, Español, Français, Italiano, 日本語, Polski, Português, Русский, Svenska, Türkçe, 简体中文).
- Folder-hierarchy details now show breadcrumbs (`#497`). Ancestors are gray; tapping a parent opens that folder while keeping the deeper trail so you can jump back (`#500`).
- Search moves into the bottom dock: the previous tab icon on the left and a long search field on the right. A setting controls reopen behavior (clear / keep / select the last query).
- Song-info rows jump to the matching artist, album, directory, format, or quality page and dismiss the player overlay. Opening Directory from a folder-hierarchy page no longer leaves the player stuck on top (`#499`).
- The continue-playback row hides only when this category is the current playback source, not merely because the playing song happens to be in the list (`#492`).
- Jumping to the playback source from the queue or a long-press on the mini player now locates the current song, including audio-format/quality buckets, folder hierarchy, folder details, and folder playlists (`#494`, `#498`).
- Navigating away from the player, song-details, or lyrics pages no longer flashes the page underneath (`#495`).
- Apple Music lyrics show 文A / mic only while chrome is visible; they hide with the 2-second fullscreen fade. Cover-to-lyrics uses a shared-element morph.
- Timed furigana follows TTML spans instead of concatenated glyphs. Next/previous skip updates the local queue immediately.
- Liquid-glass edge glow is applied to the mini player and search pill. Super Island control icons and desktop-lyric overlay chrome are completed.
- Dolby (AC-3 / E-AC-3 / AC-4) player capsules keep the double-D mark only and no longer also prefix the Hi-Res ∞.

# 1.2.5

From `1.2.4` to the latest `main` commit on 2026-08-09.

中文更新日志
- 更新 AndroidX Media3 至 `1.11.0`。
- 新增 Android 16 Live Update 歌词通知，支持原文/翻译/注音选择、封面、Promoted Ongoing Notification，以及逐字歌词实时更新。
- 新增小米 HyperOS 超级岛歌词，通过 Shizuku 接入 XMSF，支持可配置 Focus 歌词、封面、更新节流和桌面歌词重新同步，并避免影响媒体通知歌词与歌词页 seek。
- 新增 iOS 风格液态玻璃悬浮底栏；移除 Kyant Backdrop，玻璃表面迁移至 miuix blur，支持拖拽切换、阻尼回弹、高光折射、按压气泡、内阴影和色散效果。
- 修复底栏宽度塌陷、点击/滑动切换、指示气泡同步、拖拽回首页路由和从底栏进入设置页的标题间距；统一 GlassPill、MiniPlayer 与底栏的阴影和浮层高度，并放大 HyperOS 播放模式、随机和队列图标。
- 修复暂停、seek、逐字、逐行、后台/不可见、静态歌词和暂无歌词渲染，避免暂停或多行歌词错误全亮、重复推进和滚动错位。
- 恢复迷你播放条旧版播放图标，增加“播放条上滑进入播放页”开关，首页最近内容可在“最近听过/最近添加”之间切换；补充桌面小组件歌词和播放会话统计。
- 频谱频率刻度改为自适应，新增荣耀 HD Audio 播放支持。
- 完善音乐库多选拖拽、排序、文件夹歌单管理、批量置顶和置顶状态持久化；修复艺术家、专辑、流派、年份、作词家、作曲家、编曲家分类页多选置顶按钮点击区域问题。
- 优化评分筛选、行内随机、导航状态、搜索分类顺序、内容筛选和歌词标签去重；合并 `#390`、`#410`、`#432`、`#435`、`#437` 修复，并保留歌词/自定义标签元数据供筛选使用。
- 优化小米媒体岛分享、歌词分享卡片取色、歌词视频分享进度弹窗和全局拖拽音频 MIME 类型；恢复 Web 播放器和 Beautiful Lyrics 播放器封面显示。
- 完善 MV 浏览、专辑歌曲计数、MV 加载和歌词视频分享；保留远程音乐源切换，并更新设置分类和本地化文案。

English Changelog
- Updated AndroidX Media3 to `1.11.0`.
- Added Android 16 Live Update lyric notifications with original / translation / pronunciation selection, artwork, promoted ongoing notification support, and word-level updates.
- Added Xiaomi HyperOS Super Island lyric delivery through a Shizuku-backed XMSF bridge, with configurable Focus lyrics, artwork, throttled updates, and desktop-lyric resynchronization without disturbing media-notification lyrics or lyric-page seeking.
- Added an iOS-style liquid-glass floating bottom bar. Removed Kyant Backdrop and migrated glass surfaces to miuix blur, with drag-to-switch navigation, damped rubber-band motion, highlight refraction, press bubbles, inner shadows, and chromatic aberration.
- Fixed bottom-bar width collapse, click/slide switching, indicator synchronization, drag-to-home routing, and Settings title spacing; aligned GlassPill and MiniPlayer shadows with the bottom bar and enlarged HyperOS playback-mode, shuffle, and queue icons.
- Fixed pause, seek, word-by-word, multi-line, off-screen, static, and no-lyrics rendering so paused or multi-line lyrics do not highlight, advance, or scroll incorrectly.
- Restored the legacy mini-player play glyph, added the swipe-up-to-open-player setting, made the home recent section switchable between played and added songs, and added widget lyrics and playback-session statistics.
- Made the spectrum frequency scale adaptive and added Honor HD Audio playback support.
- Improved library multi-select drag, sorting, folder-playlist management, batch pinning, and pin persistence; fixed the multi-select pin hit area in artist, album, genre, year, lyricist, composer, and arranger category pages.
- Refined rating filters, inline shuffle, navigation state, search category ordering, content filters, and lyric-tag de-duplication; included fixes for `#390`, `#410`, `#432`, `#435`, and `#437`, while preserving lyric and custom-tag metadata for filtering.
- Improved Xiaomi media-island sharing, lyric-share-card palette handling, lyric-video progress presentation, and global drag payload MIME types; restored artwork in the web and Beautiful Lyrics players.
- Improved MV browsing, album track counts, MV loading, and lyric-video sharing; retained remote-provider switching and updated settings organization and localization.

Version
- Version name: `1.2.5`
- Version code: `33` (updated from `32`)

# 1.2.4

From `1.2.3` to `1.2.4`.

中文更新日志
- 完善本地 MV：支持配置独立 MV 文件夹，并按歌手与歌名、音频文件名及 `_MV` / `-MV` 后缀匹配 MP4、MKV、WebM 和 MOV；修复切歌后详情页 MV 残留、播放器重复创建、后台播放和歌词页被视频加载阻塞等问题。
- 加入网易云 MV 与 LunaBeat 偏移兼容：可从独立 `163 key`、Comment 或 Description 中读取 `mvid` 并跳转网易云 MV；支持导入 `mv_offsets.json`，分别校正不同 MV 的歌词/字幕时间。
- 信息页打开 MV 默认直接进入横屏；重做横屏交互，扩大进度、亮度和音量手势区域并将反馈条显示在操作手势的对侧；字幕设置改为半透明可滚动侧栏，并加入字幕翻译、双击播放暂停、自动隐藏控制、可拖动/锁定字幕、截图分享、KTV 歌词与伴奏测试。
- MV 支持手动进入画中画，播放期间切到后台也会自动进入 PiP；画中画与信息页横屏 MV 共用同一播放器、进度和播放状态，避免系统误控歌曲播放器造成二重奏；为 MV 分配独立媒体会话 ID，修复与歌曲播放会话冲突导致打开 MV 立即崩溃；画中画中只保留视频及已启用的普通字幕，退出后恢复完整控制层。
- 新增横屏播放样式、系统栏显示方式和保留系统栏占位设置；加入应用字体大小与界面缩放，改善车机、平板和超宽屏上的可读性。
- 新增可编辑的专辑介绍页：优先读写专辑目录 `album.nfo` 的 `<review>`，无写入权限时安全保存到应用内部；同时完善艺术家封面选择和发行时间降序规则。
- 更新桌面播放小组件：恢复并持久化封面，使用封面取色的模糊背景、实时计时和紧凑/展开布局；加入防止非 4×6 桌面网格裁切控制按钮的兼容布局。
- 改善交叉淡入淡出：支持恒定响度、线性、平滑和保持原音量曲线，避免淡入前段过静；修复局部渐变切歌卡顿及播放状态交接。
- 完善歌词与系统歌词：可隐藏“作词/作曲/词/曲”等额外信息，状态栏歌词支持独立颜色和字号，桌面歌词与状态栏歌词的宽度最低可调至 30%；优化歌词载入、翻译显示和长句布局。
- 修复 MediaInfo 跳转、WAV 目录迁移后的完整扫描、CUE 分轨乱码、频谱高采样率显示和超过 22 kHz 的频段；完善多音频流预览与导出。
- 新增局域网 Web 音乐服务 Beta，可在可信局域网内浏览、播放和上传音乐；当前版本没有访问密码，请勿在公共网络开启。
- 更新 Media3、Miuix、Lyrico 等依赖并拆分大型播放器、设置、扫描器和歌词解析模块，降低维护成本并补充回归测试。
- MKV、WebM 和 MOV 表示容器支持，实际视频仍由设备解码能力决定；H.264 High 10、部分 HEVC Main 10 / TrueHD 组合在不支持相应硬解的设备上仍可能无法播放。

English Changelog
- Expanded local MV support with configurable MV-only folders and artist/title, audio-file-name, `_MV`, and `-MV` matching for MP4, MKV, WebM, and MOV. Fixed stale detail-page entries after track changes, duplicate players, background playback, and video loading blocking the lyric page.
- Added NetEase MV and LunaBeat offset compatibility. `mvid` can be read from a standalone `163 key`, Comment, or Description, while imported `mv_offsets.json` entries adjust lyric/caption timing per MV.
- Detail-page MVs now open directly in landscape. Landscape interaction has larger seek/brightness/volume gesture regions with feedback shown opposite the gesture side. Caption settings use a translucent, scrollable side panel and include translation control, full-screen double-tap play/pause, auto-hidden controls, draggable/lockable captions, screenshot sharing, KTV lyrics, and accompaniment testing.
- MVs can enter picture-in-picture manually and automatically when a playing MV is sent to the background. PiP and the landscape detail MV now share the same player, progress, and playback state, preventing system controls from resuming the song player and causing doubled audio. Each MV now receives a distinct media-session ID, fixing an immediate crash caused by colliding with the song playback session. PiP keeps only the video and enabled regular captions, restoring the complete controls after return.
- Added selectable landscape playback styles, system-bar visibility/reserved-space behavior, app font sizing, and full interface scaling for car displays, tablets, and ultra-wide screens.
- Added a dedicated editable album-introduction page. Local albums prefer the `<review>` field in `album.nfo` and safely fall back to app storage when the folder is not writable. Artist-art selection and descending release-date sorting were also refined.
- Refreshed playback widgets with persisted artwork, blurred artwork-derived backgrounds, live elapsed time, compact/expanded layouts, and a compatibility layout for launcher grids that crop control outlines.
- Improved crossfade with equal-power, linear, smooth, and full-volume curves to avoid a nearly silent fade-in, while stabilizing local transition timing and playback handoff.
- Refined lyrics and system lyrics: optional filtering now covers composer/lyricist credit lines including short `词` / `曲` forms; status-bar lyrics have independent color and size controls, while desktop and status-bar lyric widths can be reduced to 30%; lyric loading, translations, and long-line layout are improved.
- Fixed MediaInfo launching, full rescans after WAV folder moves, CUE filename/tag decoding, high-sample-rate spectrum rendering above 22 kHz, and multi-stream preview/export.
- Added a Beta LAN Web music service for browsing, playback, and upload on trusted local networks. This release has no access password, so it must not be exposed to public networks.
- Updated Media3, Miuix, Lyrico, and related dependencies, split large player/settings/scanner/lyric-parser modules, and added regression coverage.
- MKV, WebM, and MOV support refers to their containers. Actual video playback still depends on the device decoder; H.264 High 10 and some HEVC Main 10 / TrueHD combinations can still fail on devices without compatible hardware decoding.

# 1.2.3

From `1.2.2` to `1.2.3`.

中文更新日志
- 大幅优化 MV 横屏体验：详情页 MV 与播放页静音 MV 的暂停/继续状态保持同步，避免后台重复播放和双重声音；完善返回、全屏、截图分享、字幕显示及安全区域避让。
- 完善横屏 KTV 歌词与普通字幕：过滤 `x-bg` 背景人声元数据，修复长句截断、对唱左右交替、间奏等待符、描边和歌词时间同步问题；CoverFlow 与详情页各自保留合适的视觉样式。
- 调整播放页布局与取色：恢复可选的封面取色文字/图标，默认使用深色流光背景；优化迷你歌词、封面和播放控制区的对齐，并合并平板信息胶囊及统一 ReplayGain 胶囊的半透明取色。
- 歌曲评分改为可直接点选星级并保存；未评分状态使用空心星，音乐库、播放页和标签编辑器保持一致。
- 重写听歌历史的本地持久化与删除流程：为每条记录保留稳定 ID、使用原子写入，并允许本地隐藏错误的 Last.fm 缓存记录，避免同步后重新出现。
- 修复内存紧张后封面被错误降级为默认封面、日志短暂显示 0 条的问题；缓存释放后会重新解析封面，日志读取失败时保留上次成功内容。
- 完善内置频谱与外部频谱入口，并加入本地音频格式转换、多音频流导出和 CUE 整轨分轨工具。

English Changelog
- Substantially refined landscape MV playback: detail-page MVs and the player's silent MV stay synchronized through pause/resume, preventing duplicated background playback and double audio; back/full-screen behavior, screenshot sharing, subtitles, and display-cutout handling are improved.
- Refined landscape KTV lyrics and regular subtitles: `x-bg` backing-vocal metadata is filtered, and long-line clipping, alternating duet sides, interlude wait marks, outlines, and lyric timing are corrected. CoverFlow and the detail MV keep their appropriate visual styles.
- Adjusted player layout and color handling: optional cover-derived text/icon color is restored while the default flowing background remains dark; mini lyrics, artwork, and controls align more cleanly, and tablet information capsules now share consistent translucent ReplayGain coloring.
- Song rating is now selected directly with stars and saved explicitly. Unrated songs use outlined stars consistently in the library, player, and built-in tag editor.
- Reworked local listening-history persistence and deletion: every record has a stable ID, writes are atomic, and invalid cached Last.fm entries can be hidden locally so they do not return after synchronization.
- Fixed artwork incorrectly falling back to placeholders after memory pressure and logs briefly showing zero entries; artwork is resolved again after cache eviction and log reads retain the last successful result on failure.
- Refined the built-in spectrum viewer and external spectrum launchers, and added local format conversion, multi-stream audio export, and CUE album splitting tools.

# 1.2.2

From tag `1.2.1` to `1.2.2`.

中文更新日志
- 重构逐字歌词为 Compose 实现，并完善 Apple Music 风格动态歌词背景、逐词上浮、平滑重排和沉浸歌词页过渡；优化桌面歌词、状态栏歌词、TTML / ELRC 及歌词字体体验。
- 大幅完善播放页与动态封面：统一沉浸与非沉浸取色，修复动态封面匹配、切换与预览问题；原图预览支持缩放、跟手拖动、分享和保存，播放页 / 队列补全评分、收藏和播放模式等交互。
- 完善 MV 播放：预加载静音 MV，进入 MV 时暂停歌曲音频并使用视频声音，退出后恢复歌曲；修复切歌残留、横屏入口和进度同步问题。
- 首次扫描会询问是否启用全标签搜索；全标签模式可搜索完整元数据，快速模式改用基础媒体库扫描以提升大曲库速度，并避免冷启动或后台重复自动扫描。
- 设置搜索现在会索引具体的音乐库、艺术家、封面、分隔符、全标签搜索和歌词打轴设置；内置逐行 LRC 歌词打轴可按播放进度打点、微调并写入歌曲内嵌歌词。
- 完善 Last.fm 历史的授权、完整历史同步、自动 Scrobble、离线缓存和本地 / Last.fm / 合并历史视图；凭据由 Android Keystore 加密且不写入备份。
- 完善交叉淡入淡出、紧凑 / 扩展桌面播放小组件、可配置的应用图标与桌面快捷方式。
- 优化专辑 / 艺术家元数据、封面预览、歌曲评分、歌单拖拽与排序、搜索滚动恢复、文件夹交互和听歌统计等音乐库体验。
- 改善 Android / HyperOS 系统适配：深色启动界面避免系统遮罩闪白，接入内存回收回调，修复启动恢复、预测性返回、蓝牙自动播放和多项播放器稳定性问题。

English Changelog
- Rebuilt word-by-word lyrics with Compose and refined Apple Music-style dynamic lyric backgrounds, word lift, smooth relayout, and immersive lyric transitions; desktop lyrics, status-bar lyrics, TTML / ELRC, and lyric-font behavior were also improved.
- Extensively refined the player and dynamic covers: immersive and non-immersive palette handling is now aligned, dynamic-cover matching / switching / preview issues are fixed, original-cover preview supports zoom, direct panning, sharing, and saving, and player / queue rating, favorite, and playback-mode interactions are completed.
- Improved MV playback: silent MVs are preloaded, entering MV pauses the song audio and uses the video audio, and leaving it resumes the track; fixed track-change residue, landscape entry, and progress synchronization.
- The first scan now asks whether to enable full-tag search. Full-tag mode searches complete metadata, while fast mode uses the basic media-library scanner for large libraries and avoids repeated automatic scans during cold start or in the background.
- Settings search now indexes individual library, artist, artwork, separator, full-tag-search, and lyric-timing settings. The built-in line-by-line LRC timing tool captures playback positions, supports fine adjustment, and writes embedded lyrics.
- Refined Last.fm listening-history authorization, full-history sync, automatic scrobbling, offline cache, and Local / Last.fm / combined views. Credentials are encrypted with Android Keystore and excluded from backups.
- Refined crossfade, compact / expanded playback widgets, configurable app icons, and launcher shortcuts.
- Improved album / artist metadata, cover preview, song ratings, playlist reordering and sorting, search scroll restoration, folder interactions, and listening statistics.
- Improved Android / HyperOS integration: a dark launch screen avoids bright flashes beneath system masks, memory-trim callbacks are handled, and startup restore, predictive back, Bluetooth auto-play, and player stability have been fixed in multiple places.

# 1.2.1

From tag `1.2.0` to `1.2.1`.

中文更新日志
- 重写播放进度交互，修复部分歌曲无法拖到末尾、MV 切歌后状态残留等问题，并完善动态封面与横屏播放体验。
- 播放页默认改为非沉浸圆角封面布局；非 1:1 封面按图片实际边界裁圆角，迷你歌词固定占位，避免 TTML 背景歌词挤压控制区。
- 完善歌词字体设置、罗马音/翻译显示和 TTML 解析；状态栏歌词长文本改为带间隔的连续循环滚动，合并副歌词时使用单空格。
- 新增西文字体、默认字体与中日韩默认字体的独立配置，并修复歌词非当前行字重、换行和分享文字显示问题。
- 优化艺术家页：艺术家封面按“自定义 → 独占专辑艺术家 → 独占歌曲艺术家 → 合作专辑艺术家 → 合作歌曲艺术家”选择。
- 完善文件夹层次结构：子文件夹长按支持完整操作菜单与置顶，桌面快捷方式使用专用层次结构图标。
- 切换歌曲、专辑、艺术家、文件夹、歌单及分类排序时立即更新列表，减少排序菜单点击后的卡顿感。
- 优化专辑发行方展示、歌单多选/拖拽、媒体通知歌词、远程音乐源与下载音质地址等细节，并修复多项播放器和设置页问题。
- 支持显示歌曲MV，请将”歌曲文件名-MV.mp4”或“歌曲文件名_MV.mp4”放到与歌曲同目录，播放到有MV的歌曲时候会显示MV按钮。

English Changelog
- Reworked playback seeking and fixed cases where some songs could not seek to the end, stale MV state after track changes, and several dynamic-cover and landscape-player issues.
- Made the non-immersive rounded-cover player layout the default. Non-square covers now round the actual artwork bounds, while mini lyrics keep a fixed viewport so TTML background lines do not push transport controls down.
- Improved lyric font settings, romanization/translation display, and TTML parsing. Long status-bar lyrics now loop continuously with a gap, and merged secondary lyrics use a single space.
- Added separate Western, default, and CJK default font settings, and fixed non-current lyric weight, wrapping, and lyric-share text rendering.
- Improved artist artwork selection with this priority: custom asset → sole album artist → sole song artist → collaborative album artist → collaborative song artist.
- Improved folder hierarchy actions: child folders now expose the full long-press menu and pinning, and hierarchy shortcuts use a dedicated icon.
- Made song, album, artist, folder, playlist, and category sorting update immediately after selection to reduce perceived UI stalls.
- Refined album publisher display, playlist multi-select/reordering, media-notification lyrics, remote music sources, download-quality URLs, and numerous player and settings details.
- Supports displaying the song's music video (MV). Please place "SongFileName-MV.mp4" or "SongFileName_MV.mp4" in the same directory as the song. When playing a song that has an MV, the MV button will be displayed.

# 1.2.0

From `1.1.97` to current `HEAD`.

中文更新日志
- 新增自定义艺术家封面文件夹，支持按艺术家名称匹配封面资源。
- 新增音乐库来源切换器，支持本地 / Navidrome / Emby，并扩展为多地址远程音乐源管理。
- 新增 WebDAV 接入音乐库来源，支持递归索引 WebDAV 音频并纳入歌曲、专辑、艺术家等库视图。
- 修复 Navidrome / Emby 大曲库只能加载部分歌曲的问题，远程曲库改为分页与完整加载策略。
- 支持远程 HTTP 音频读取内嵌歌词 / 标签头部缓存，改善 Navidrome / Emby 等远程歌曲内嵌歌词识别。
- 新增 Apple Music 风格动态流光背景，并加入低功耗可见性门控。
- 歌词更多菜单增加罗马音 / 注音显示位置设置，并优化菜单结构。
- 修复媒体通知歌词元数据补丁导致的歌词重载闪烁，并进一步平滑歌词换行与重排动效。
- 优化歌词插件搜索，并行化检索流程并增加超时控制。
- 新增软件均衡器能力，扩展参数 Q、音色、压缩器、立体声宽度、混响等 DSP 效果。
- 优化文件夹歌单分类页和详情页，支持多选、排序记忆、菜单跳转与封面。
- 新增全标签搜索开关，优化专辑艺术家 / 艺术家显示与搜索去重。
- 修复扫描 toast 重复弹出、隐藏播放页拦截返回键、163 key 解密结果显示等问题。
- 优化远程歌曲列表分页加载、歌词对唱显示、播放页和横屏页面细节。
- 打包字体去重，减小 APK 体积，并在 release APK 文件名中嵌入 git 短哈希便于溯源。
- 补全 RawS Music 开源引用与第三方许可信息。

English
- Added custom artist-cover folders with artist-name based cover matching.
- Added a library-source switcher for Local / Navidrome / Emby, then expanded it into multi-server remote source management.
- Added WebDAV as a music library source, including recursive WebDAV audio indexing for songs, albums, artists, and related library views.
- Fixed Navidrome / Emby large libraries only loading a partial song set by improving remote pagination and full-library loading.
- Added embedded lyric / tag-header caching for remote HTTP audio, improving embedded lyric detection for Navidrome / Emby and other remote songs.
- Added an Apple Music style flowing dynamic background with low-power visibility gating.
- Added romanization / pronunciation placement controls to the lyric menu and cleaned up the menu structure.
- Fixed lyric reload flicker caused by media-notification metadata patches and further smoothed lyric line wrapping / relayout animations.
- Optimized lyric plugin search with parallel lookup and timeout control.
- Expanded software equalizer support with parameter Q, tone, compressor, stereo width, reverb, and related DSP effects.
- Improved folder playlist category/detail pages with multi-select, sort persistence, menu navigation, and covers.
- Added a full-tag search toggle and improved album-artist / artist display and search deduplication.
- Fixed repeated scan toasts, hidden player pages intercepting back navigation, and missing 163 key decrypt result display.
- Improved remote song-list pagination, duet lyric display, player page details, and landscape playback details.
- Reduced APK size by deduplicating bundled fonts and embedded the git short hash in release APK filenames for traceability.
- Added RawS Music credits and third-party license references.

- The "flowing light" setting now only controls the About page glow; the setup wizard is no longer affected by it (the wizard always follows its own OOBE glow logic).

- Renamed the player/lyrics background option "Apple Music" to "Cover overlay" across all 10 locales.

- Fixed the library-source menu on Home opening from the top-right corner of the app bar on long-press; it now opens at the top-left title position.

- Fixed the queue panel's "随机排序" doing nothing during virtual-queue playback: in virtual mode it now reorders the display queue and re-points the virtual index at the moved entry, leaving the resolved track playing untouched.

- Fixed the top bar's progressive blur band inflating the measured bar height and pushing content down; the band now extends via scaleY drawing (matching the upstream approach) and no longer counts toward layout height.

- Settings sheets (custom separators, etc.) and reorder/selection sheets (e.g. Home modules & ordering) now wire their close/confirm buttons through GlassBottomSheet header slots: bare at rest, glass circles with the header's progressive blur fade once content scrolls underneath (matching the miuix demo); reorderable/checkmark entry cards and the "Restore" button are now glass cards.
