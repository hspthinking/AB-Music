# AB Music — Codex 本地开发规格文档

- 文档版本：1.0
- 日期：2026-12-30
- 目标版本：V0.1.0（首个可安装、可真机测试的 MVP）
- 面向：月光 / Codex 本地开发代理
- 目标平台：Android；主验收设备为小米 15（澎湃 OS 4 / Android 17，按真机实际版本确认）
- 状态：产品方向已确认；本文其余实施细节为建议默认值，变更时记录理由

> **Codex 执行摘要**：在本地创建一个原创、纯离线、无广告、中文 Android 音乐播放器。支持扫描本地音乐和授权指定文件夹；每首歌独立保存一组 A/B 循环起止点与是否启用。切歌、关闭应用、再次启动、重启手机及覆盖升级后，不应丢失已保存的设置。后台息屏仍正常循环播放。以可编译的 APK 和可重复验收为交付，不是仅提交页面原型。

---

## 1. 产品定义与版本边界

### 1.1 已确认内容

| 项目 | 确定方案 |
|---|---|
| 应用名称 | AB Music |
| 使用场景 | 播放手机本地音乐、反复聆听某一片段 |
| 音乐来源 | 系统媒体库全盘扫描 + 用户指定文件夹 |
| AB 区间 | 每首歌曲一组，独立保存 |
| 记忆要求 | 默认记忆 A、B 点和该曲上次 AB 启用/关闭状态 |
| 界面 | Material 3，简体中文优先 |
| 网络与商业化 | 纯离线，无广告、会员、账户、联网音源及统计追踪 |

“全盘扫描”在本文指 Android 系统允许访问、已索引的共享音频媒体，不是获取整个文件系统权限；指定文件夹可补充未被系统索引的授权音频。本版不依赖 Root 或 Shizuku。

### 1.2 V0.1.0 必须交付（P0）

1. 扫描授权的本地音频；添加、管理并重新扫描指定目录；音乐列表与文件夹浏览。
2. 搜索（歌曲名、歌手、文件名）、排序（歌曲名、歌手、添加时间），空状态、权限异常和扫描结果反馈。
3. 播放、暂停、上一首、下一首、拖动进度、播放队列；顺序、列表循环、单曲循环、随机。
4. 当前歌曲 AB 设置、进度条标记、精确微调、开关、清除；每曲一组并自动保存。
5. 从每首歌加载独立记录；应用重启后恢复上次歌曲、进度和 AB 状态；不在冷启动时擅自播放。
6. 正常后台、锁屏及媒体通知控制；处理音频焦点、耳机断开。
7. 设置页、必要的错误处理、测试代码、README、可安装 APK。
8. 默认跟随系统浅色/深色主题；主要界面及提示中文。不要求自定义主题切换。

### 1.3 延后版本（P1 / 正式版候选）

收藏、用户自建歌单、LRC 歌词、备份/恢复、主题手动切换、排序扩展、倍速与均衡器、多语言。是否进入 V1.0.0 另行确认。不做空按钮、无效入口或“即将推出”的冗余页面。

本版不包含：在线播放、音乐下载、音源插件、用户登录、云同步、音乐标签编辑、删除原始音乐、桌面小组件、系统级实时歌词、独立播放历史统计、多组 AB、无损音质增强。

## 2. 软件架构与开发环境

| 层 | 建议选型 |
|---|---|
| 语言与 UI | Kotlin + Jetpack Compose + Material 3 |
| 播放 | AndroidX Media3 ExoPlayer + MediaSessionService + MediaController |
| 音频发现 | MediaStore + Storage Access Framework（SAF） |
| 持久化 | Room（歌曲索引、AB 记录、播放队列/快照、目录）+ Preferences DataStore（全局偏好） |
| 状态管理 | ViewModel、StateFlow、协程、Repository；单一播放状态源 |
| 构建 | Gradle Kotlin DSL + Gradle Wrapper + version catalog |
| 测试 | JUnit（纯逻辑）、Room/Compose instrumented tests、ADB 真机验收 |
| 工具 | Android Studio、与 Android Gradle Plugin 匹配的 JDK、Android SDK / Platform Tools、Git |

- 初始建议 minSdk 29（Android 10）；compileSdk / targetSdk 使用与实际本机 SDK 和当前稳定 AGP/Media3 兼容的版本，尽量覆盖测试设备系统。不能虚构尚未稳定的版本号；在 README 记录最终选择与依据。Android 17 真机兼容性仍需实测。
- applicationId 建议初始为 `io.github.hspthinking.abmusic`，发布前由用户确认；此为拟定值，需检查是否与其他项目冲突。versionName = 0.1.0，versionCode = 1。
- 许可证建议 GPL-3.0（此前设计建议，未最终确认）。首次公开仓库或分发正式版前确认许可证与依赖许可；代码完全原创，仅使用合法开源库及自制/用户提供的测试音频。
- 保持首版为单 app 模块，按职责分包；非必要不引入复杂 DI 框架、服务器或多模块架构。
- 依赖版本固定在 `libs.versions.toml`；Media3 各模块版本一致。使用官方 Maven 仓库，禁止不可信镜像和动态版本。
- 不声明 INTERNET 或 MANAGE_EXTERNAL_STORAGE，不加入广告/统计/遥测 SDK。验证合并后的 Manifest。无需 Root、Shizuku、访问联系人/位置/照片/视频权限。不要为了兼容性关闭系统的安全机制。

### 2.1 推荐项目目录

```text
AB-Music/
  README.md
  docs/PRODUCT_SPEC.md
  settings.gradle.kts
  build.gradle.kts
  gradle/libs.versions.toml
  gradle/wrapper/...
  gradlew
  gradlew.bat
  app/
    build.gradle.kts
    src/main/
      AndroidManifest.xml
      java/.../abmusic/
        ABMusicApplication.kt
        MainActivity.kt
        data/
          local/           # Room entities / DAO / database / migrations
          media/           # MediaStore / SAF 扫描、元数据、身份识别
          repository/      # Song / AB / Settings / PlaybackSnapshot
        domain/
          model/
          abloop/          # 可独立单元测试的 AB 状态转换与校验
        playback/
          PlaybackService.kt
          AbLoopEngine.kt
          PlaybackCoordinator.kt
          PlaybackController.kt
        ui/
          library/
          folders/
          player/
          queue/
          settings/
          components/
          theme/
      res/values/strings.xml
      res/values-zh-rCN/strings.xml
    src/test/
    src/androidTest/
```

依赖方向：UI → ViewModel/Controller → service/repository → 持久化。播放器与 AB 引擎由 Service 持有；Activity、Compose 页面不得另建 ExoPlayer 或自行维护另一份 AB 真值，不得把循环计时器放在界面中。使用应用作用域仓库，Service 和 UI 同进程；AB 写命令通过授权后的会话自定义命令/统一控制器路由到 Service。所有播放器 API 和循环引擎状态更新在同一 application looper 串行执行，数据库、哈希、扫描在 IO 调度器执行。

## 3. 页面、交互与视觉

### 3.1 全局导航

- 首启进入音乐库。顶部显示“AB Music”、搜索、排序；主体页签“歌曲 / 文件夹”。设置入口可用底部导航或顶部图标，建议底部“音乐库 / 设置”。
- 已有当前歌曲时显示可点击迷你播放器（标题、歌手、播放/暂停、AB 状态）；点击展开“正在播放”，返回不停止播放。无歌曲时不占用迷你播放器区域。
- 系统返回键逐层返回，回到桌面不主动暂停。适配系统字体大小、深浅色、手势导航安全区域；交互热区至少建议 48dp。
- 区分普通循环和 AB 循环，不能用颜色作为唯一状态指示。屏幕阅读器应能读出 A/B 时间、开启状态和按钮语义。

### 3.2 音乐库

```text
AB Music                         [搜索] [排序]
歌曲             文件夹
───────────────────────────────────────
封面  歌曲名称                       AB
      歌手 · 时长
封面  歌曲名称
      歌手 · 时长
...
───────────────────────────────────────
迷你播放器：当前歌曲 / 歌手   AB    [播放/暂停]
音乐库                                设置
```

- 歌曲列表默认按歌曲名升序（中文使用系统 locale 的排序规则，使用确定性次级键）；当前歌曲标记。已保存完整 AB 范围的曲目显示“AB”，启用的记录可用实心/高亮样式、关闭的用描边样式并提供无障碍文案。部分 A 点仅在播放器显示；列表不误标完整区间。
- 点击某首建立当前浏览结果的播放队列（例如搜索结果或当前文件夹），从该首开始；点击正在播放的同一首仅打开播放页，不重新开始或改写 AB 记录。
- 搜索随输入更新本地列表，忽略大小写，支持文件名兜底；搜索为空恢复完整列表，不改变已有队列。
- 文件夹页按逻辑目录分组；点击某目录进入其歌曲列表。区分同名不同路径文件夹。提供“添加文件夹”“重新扫描”“管理目录”，显示状态和歌曲数。媒体库没有授权但已有 SAF 目录时允许继续使用。
- 排序项：歌曲名、歌手、添加时间，升/降序；记忆上次排序方式；排序与搜索条件不自动改动已存在播放队列。
- 封面优先本地内嵌封面，失败则 Material 图标占位。异步加载、缓存并限制尺寸；不联网搜索封面。

### 3.3 正在播放（核心页）

```text
[返回]         正在播放             [队列]
             ┌──────────────┐
             │    本地封面    │
             └──────────────┘
                 歌曲名称
                  歌手
  01:10   ━━━━━ A ═══ ● ═══ B ━━━   04:03
          [顺序/循环] [上一首] [播放/暂停] [下一首]
  ┌─────────────────────────────────────┐
  │ AB 循环                    [开启/关闭]│
  │ A: 01:12.3           B: 01:42.8      │
  │ [设为 A]             [设为 B] [清除] │
  │ 区间 00:30.5 · 已保存                │
  └─────────────────────────────────────┘
```

- 图为布局示意，各时间仅说明格式。未设置 A 或 B 时显示“未设置”，开关不可开启并给出明确原因；有完整有效区间后可切换。
- 进度条同时显示整曲范围、普通播放进度、A/B 位置和区间；标记旁使用 A / B 字样。启用状态高亮区间，关闭状态淡显。时间未知/歌曲不可 seek 时禁用 AB 与进度拖动，说明原因。
- 点击 A 或 B 的时间打开精调底部弹窗：当前值、时:分:秒输入（或分:秒.毫秒），±0.1 秒和 ±1 秒按钮，确认/取消。时间存储为毫秒长整型；界面显示到 0.1 秒（精调输入可保留 3 位毫秒）；仅确认时提交变更。
- “设为 A”“设为 B”取播放器收到命令时的实际位置，不读取可能过期的 UI 进度；设置成功提示不阻塞播放。
- AB 开启时优先于普通播放模式，关闭时恢复普通模式。普通模式显示原选择，并标注“AB 循环优先”。
- 队列弹窗显示当前项，可点选其他歌曲；首版支持查看/切换，不要求拖动重排。

### 3.4 设置

| 设置项 | 默认 | 行为 |
|---|---|---|
| 自动记忆 AB 区间 | 开 | 每次有效编辑、开关、清除立即更新持久化记录 |
| 恢复上次 AB 启用状态 | 开 | 加载某曲的历史记录时恢复其启用或关闭状态 |
| 开启 AB 时跳到 A 点 | 开 | 仅显式开启或新设 B 自动开启时生效；关闭则区内保留当前播放位置、区外仍回 A |
| 音乐列表显示 AB 标记 | 开 | 仅控制列表标识，不影响播放和存储 |
| 音乐来源 | 全盘扫描开；指定目录空 | 可开关媒体库扫描、添加/移除授权目录、手动扫描 |
| 关于 | — | 应用版本、开源许可/第三方许可、隐私说明 |

关闭自动记忆后：保留历史数据库记录，不读取/覆盖它们；当前曲的内存区间可继续调整，切歌后不再恢复临时区间，列表隐藏历史 AB 标记。设置页说明“不修改已保存区间，重新开启后可恢复”。再次打开自动记忆时重新按历史记录加载当前曲（未保存则为空）；如果用户刚创建临时区间，明确提示其不会自动覆盖旧记录。恢复上次启用状态开关关闭后，仍加载 A/B 时间，但本次进入该曲时不自动开启；此行为本身不覆盖历史启用状态，只有用户主动开启/关闭才更新。

## 4. AB 循环详细规则（必须按状态而非按钮实现）

### 4.1 状态、单位及校验

```text
EMPTY    : A=null, B=null, enabled=false
A_ONLY   : A!=null, B=null, enabled=false
READY    : A!=null, B!=null, enabled=false
ACTIVE   : A!=null, B!=null, enabled=true
```

时刻统一使用 Long 毫秒，避免浮点误差；最短区间 500ms；合法完整区间满足 0 ≤ A < B ≤ durationMs 且 B-A ≥ 500ms。A 允许位于 0；B 允许等于歌曲结束。A 必须至少给 B 留出 500ms。只有已知时长、可 seek 的媒体才能启用。区间结束点 B 为排他边界，正常播放到达或超过 B 后回到 A。

### 4.2 事件转换

| 操作 / 事件 | 规则 |
|---|---|
| 点击设为 A | 无合法 B 时进入 A_ONLY；已有 B 与新 A 仍合法则保留 B / 当前启用状态，否则清除 B 并关闭 AB。若新 A 越界，拒绝且保留旧状态 |
| 点击设为 B | 必须先有 A 且新 B 合法。成功保存 B、自动设为 ACTIVE，按“开启时跳 A”设置定位；失败提示具体原因，不改变旧状态 |
| 精调 A/B | 校验后原子更新；精调 A 时若会令完整区间非法，拒绝（不隐式删除 B）；精调 B 不改变已有启用状态。未设置 B 时首次精调 B 仍按“设为 B”规则 |
| 开启 AB | 仅 READY 可开启，写入 enabled=true；按设置定位，区外位置始终回 A；保持原有播放/暂停意图，暂停时不自动播放 |
| 关闭 AB | ACTIVE → READY，保留 A/B 和当前播放位置，保存 enabled=false，不影响普通播放 |
| 清除 | 删掉该曲 AB 记录，清除标记、关闭 AB，恢复普通模式，不暂停音乐；关闭记忆时仅清除临时区间 |
| 暂停 / 恢复音乐 | 不改变 AB enabled；真正播放时才检查循环，恢复播放前确保位置在区间内 |
| 用户拖动进度 | AB 开启时允许区间内定位；拖向区间外则夹到最近的有效位置（A 或小于 B 的最后可表示毫秒），提示“AB 已开启”；不因此关闭 AB。想听全曲须先关闭 AB |
| 切换歌曲（手动或自动） | 取消上曲循环回调，确保已提交修改持久化完成，然后读取新曲自己的 AB 记录，验证时长/身份后恢复。历史已启用时从 A 开始，关闭时普通从 0 开始 |
| 上一首 / 下一首 | 显式切歌必须有效，即使 AB 开启（上一首依据队列规则直接切上一项）；边界无项时禁用相应按钮或遵循普通列表循环 |
| 冷启动恢复歌曲 | 恢复队列、当前歌曲、暂停状态及最近存储进度。有效 ACTIVE 且保存进度在 [A,B) 内时恢复该进度，否则回 A；不得自动发声 |
| 到达 B | ACTIVE 且正在播放，回 seekTo(A)，持续重复；不会自动进入下一首 |
| 时长变更 / 损坏媒体 | 不盲目应用旧区间：验证文件身份及当前时长；失效时暂停 AB，提示重新设置，不用非法偏移播放 |
| 播放错误/授权失效 | 停止循环回调，提示不可访问或无法播放，允许重试/切歌；不误删 AB 数据 |

每次对 ACTIVE 区间进行有效修改后，立即重新校验当前播放位置并重建循环触发器；如果当前位置已不在新区间内，回 A，保留原有播放/暂停意图。

**关键区别**：用户暂停音乐、关闭 AB 循环、清除 AB 点是三件完全不同的操作。只有最后一项删除历史记录。AB 状态不随普通暂停/锁屏/返回页面改变。

### 4.3 Service 侧实现

- Service 唯一 ExoPlayer 与 MediaSession。AB 引擎订阅 Player.Listener（歌曲变化、timeline/时长、seek discontinuity、isPlaying、播放错误）。
- 在 Service 内优先使用位置触发的 Media3 PlayerMessage（明确 setLooper 至 application looper、设置当前 mediaItemIndex/B、允许重新触发）；或经实测选择由 playback position 驱动的短间隔协程（建议 30–50ms，仅实际播放且有效 ACTIVE 时）。不要用墙钟时间累计推算歌曲进度；不要在暂停/缓冲/无 AB 时持续轮询；不要使用空转循环。记录所采用方案及测试结果。
- 回调必须携带 trackId 和单调递增的 generation/token，切歌、更改区间、退出、关闭 AB 后取消旧回调；任何回调先核对当前曲、状态、token 和实际位置，再发出 seek。防止 rapid seek 产生重入；等待一次 seek/discontinuity 完成，再允许下一次跳转。若异步恢复记录，禁止迟到的数据库结果应用到另一首歌曲。
- AB 开启期间临时阻止自然推进到下一曲（例如有效 repeatMode ONE），记住并在关闭后恢复用户原选普通模式、随机状态和队列。注意不能拦截用户主动上一首/下一首。B 恰好是 duration 时用 EOF / 当前项重复过渡兜底，确保回到 A 而不是自动前进或一直停在 EOF；通过 near-EOF 真机测试验证，不把 B 偷改成较早的时间。
- 对用户 seek（UI/媒体控制器）统一约束目标位置；对内部 AB seek 不再次触发用户命令逻辑。需要适配所有可用控制入口；若无法可靠约束外部 seek，Service 监听 discontinuity，纠正越界并避免死循环。
- 首次选曲或恢复时先加载对应 AB 记录、校验，再允许该曲自动开始，避免先播放曲首再跳 A。可预加载小型索引/区间映射，使用串行状态机解决自然切歌竞态。
- 音频焦点与耳机断开交给 Media3 及系统机制，正常暂停后仍保留 AB。随应用退后台、锁屏只销毁 UI 资源，不销毁正在播放的 Service。明确停止播放或系统回收后释放 session/player/协程并保存快照。禁止无条件在开机后台启动播放。
- 首版是普通播放器 seek 循环，不承诺采样级、完全无缝或专业 DAW 精度。必须实际听测边界处是否明显溢出、断续；无设备实测不得宣称通过。

### 4.4 示例验收数据（时间仅用于测试）

歌曲 X 时长 04:00，设置 A=01:12.300，B=01:42.800；开启，区间 30.500 秒。歌曲 Y 无记录。

1. X 播放到 B 后回 A，保持 X；
2. 切 Y：显示 A/B 均未设置；播放正常；
3. 切 X：显示两时间并自动启用，从 A 播放；
4. 在 X 关闭 AB：仍保存两时间；切 Y 再切 X，仍关闭；
5. 再开启 X：选择跳 A 时定位到 01:12.300；
6. 退出进程，再启动：恢复 X 的 AB 已开启和合法进度，暂停等待用户播放；
7. 清除 X，切歌返回/重启：X 无区间；Y 和其他曲目记录不受影响。

## 5. 扫描、本地存储与身份识别

### 5.1 媒体读取与权限

- 通过 ContentResolver 查询 MediaStore.Audio.Media（Android 10+ 按可用卷；使用实际 volumeName + _ID 构造内容 URI），不假定绝对路径可直接访问。不以 IS_MUSIC=1 作为唯一过滤条件，以免漏掉用户的本地下载或音频练习文件。
- Android 13+ 请求 READ_MEDIA_AUDIO，Android 10–12L 使用 READ_EXTERNAL_STORAGE（maxSdkVersion=32）；按系统版本和实际权限检查。拒绝时展示说明、重试/到系统设置授权入口与“添加文件夹”替代方案，不反复弹窗。
- 用户点击“添加文件夹”时 ACTION_OPEN_DOCUMENT_TREE 且申请可持久化的只读 URI grant；保存 tree URI，通过 DocumentsContract 或 DocumentFile 遍历授权子目录。不要强制用户授予写权限。Android 11+ 根目录和 Download 根等存在系统选择限制，应提示用户选择可授权的子目录。SAF 只读取实际本地、可用文件，不接入云盘服务或主动请求网络地址。
- 首次成功授权后扫描；手动刷新、目录新增/移除、重新启动或权限变化后合理刷新。MediaStore ContentObserver 去抖，避免全局频繁重复扫描；SAF 在用户刷新/重新进入时检查变更。大列表使用懒加载/差量更新；IO 支持取消，显示扫描进度，扫描时仍可用已缓存歌曲。
- 音频格式目标：MP3、FLAC、M4A/AAC、WAV/PCM、OGG、OPUS（取决于容器、编码、设备与 Media3 能力；损坏/不兼容文件应给出错误）。不将扩展名视为可播放保证。读取元数据失败时回退文件名、“未知歌手”；不要隐藏可播放歌曲。
- 目录移除仅解除本 app 扫描范围/授权，不触碰原音乐文件；仍经其他来源可访问的歌曲保持；已保留的 AB 数据不删除。

### 5.2 曲目唯一身份

同名歌曲、不同目录/不同版本的文件独立记录。禁止以歌曲名、歌手或文件名作为唯一主键。

- Room 内 songId 采用本 app 生成 UUID，AB 以 songId 作唯一主键。
- 来源定位键：MediaStore 使用卷和 ID/URI；SAF 使用规范 document URI/authority 与 document ID。保存可获得的 size、lastModified、duration 及目录/文件标识；每次重扫与旧项匹配，在不发生实质变更时复用 songId。
- MediaStore/SAF 双来源优先使用可验证的同一物理文件对应关系（例如系统 document↔media URI 映射，如可用）；确认相同文件才合并为同一 songId 的两个来源。在不能确认时宁可保留两个来源条目，不误合并同名、不同路径歌曲；后续可以改进。
- 文件重命名/移动若来源标识不变或可可靠确认仍为原文件，则保留 AB；如果无法确认，保留旧记录为不可用，新文件按新曲处理。为稳健识别，首次保存 AB 时记录可用的来源元数据，并在首次设置或来源元数据发生变化时按需在 IO 计算内容指纹/全文件 SHA-256，避免重扫每次全盘哈希；字节相同但位于两个独立位置的副本不应在首版自动合并。不能证明原位置文件未被替换时不恢复旧 AB，提示重新确认或设置。不要为了命中数进行仅凭文件名近似匹配。
- 扫描失败、存储暂不可用、授权撤销不得清库；标记不可访问，恢复授权/来源后重新关联，未确认删除的条目保留记录。用户主动清除 AB 才删该条；重装/清除应用数据会丢失本地数据库，首版无跨重装备份功能。

## 6. 数据模型与持久化

下列字段为最低要求，可增加辅助字段/索引，但需保持产品语义。Room Schema v1，导出 schema 并建立迁移策略；禁用 destructiveMigration。所有时间/时长使用 Long。不要在每次循环 seek 写数据库。

### 6.1 Room 表

| 表 | 关键字段与约束 |
|---|---|
| songs | songId TEXT PK；title、artist、album、fileName、folderKey、durationMs、sizeBytes、addedAt、lastModified、fingerprint(nullable)、available |
| song_sources | sourceKey TEXT PK；songId FK；sourceType(MEDIA_STORE/SAF)、uri、volumeName/documentId(nullable)、folderId(nullable)、available；songId 索引；同曲可有多个已验证来源 |
| ab_loops | songId TEXT PK/FK；aMs Long nullable；bMs Long nullable；enabled Boolean；savedDurationMs；sourceFingerprint(nullable)；updatedAt；必须符合状态约束 |
| scan_folders | folderId TEXT PK；treeUri UNIQUE；displayName、enabled、available、lastScanAt |
| playback_snapshot | 单行 id=1；currentSongId nullable、positionMs、ordinaryRepeatMode、shuffleEnabled、updatedAt |
| playback_queue | queueIndex INT PK；songId FK；按实际队列顺序保存（随机时另存有效顺序/映射以便恢复） |

- 同曲 AB 写入使用事务性 upsert；清除在事务中删除。校验放在 domain 层且写入前再次保证 enabled 仅用于合法完整区间；保存可见的保存状态/错误。UI 不把异步写入未完成称作“已保存”。采用一个串行 mutation pipeline，确保最后一次用户修改胜出，拒绝旧曲/旧 revision 的迟到事件。
- 设置 A_ONLY 也保存（A 非空、B 空、disabled）；完整区间关闭时不删除。自动启用、显式开关与清除不能只存内存、onDestroy 或页面退出时才落盘。
- 快照：每次切歌、明确 seek、暂停、正常退出时保存，并在播放时节流（例如每 5 秒一次）；应用进程异常终止后允许恢复进度最多落后一个检查点及少量异步延迟，AB 已确认保存的字段不应因此丢失。到达 B 的内部 seek 不触发额外高频写入。使用事务更新队列与快照；恢复时跳过不可访问项并提示。
- 全局 DataStore 键：rememberAb=true、restoreEnabled=true、jumpToAWhenEnabling=true、showAbBadge=true、mediaStoreEnabled=true、sortField=TITLE、sortAscending=true、theme=SYSTEM（首版不提供主题切换）。
- 数据不上传云端。建议首版关闭 Android 自动备份或明确排除数据库及 URI grant/偏好，避免跨设备的无效 URI 复原；本地数据库更新仍须保留。

## 7. 后台播放、可用性及安全

- 声明 FOREGROUND_SERVICE、FOREGROUND_SERVICE_MEDIA_PLAYBACK，Service foregroundServiceType=mediaPlayback；申请 WAKE_LOCK 仅在播放器需要且使用对应设置时。按 Media3 标准会话显示媒体通知及锁屏控制，控制上一首、下一首、播放/暂停。
- Session 通过 onConnect 等回调限制自定义 AB/扫描/文件修改命令为本 app 可信控制器；系统媒体控制仍支持标准传输命令。不允许任意外部调用传入可联网 URI 或改变本地数据库。组件 exported 属性按实际接入必要性设置。
- 允许 Home、锁屏、切其他 app 时继续播；用户从最近任务移除是否仍播放以 “活动播放继续、已暂停可停止服务” 为期望，但澎湃 OS 强杀/节电行为需真机验证。系统强制停止不要求继续发声，也不尝试绕过限制；重新启动恢复已保存状态。
- 来电、其他 app 抢占焦点、耳机突然断开等正确暂停/处理。蓝牙耳机能够使用标准播放/暂停和切歌；首版不要求耳机端 AB 专用控制。
- 扫描、索引、数据库和封面解码不阻塞主线程；日志不包含整条文件绝对路径、授权 URI 或个人音乐信息（调试可使用匿名 trackId）。只在 DEBUG 打印 AB 状态变更/循环测量，发布版不含调试日志。
- 无音乐、无授权、损坏音频、目录不可用、文件时长未知、设备存储不够/数据库写入失败时显示可恢复的中文反馈，不闪退。

## 8. Codex 本地开发实施顺序

| 阶段 | 任务 | 阶段出口 |
|---|---|---|
| M0 初始化 | 检查机器 SDK/JDK/Gradle，创建 Git 项目、依赖、主题、Manifest、开发文档 | Gradle assembleDebug 成功，应用空壳可安装 |
| M1 本地音乐 | 权限、MediaStore/SAF、歌曲索引、搜索、排序、目录管理 | 至少一批本地音乐能正确发现，无权限不会崩溃 |
| M2 普通播放 | ExoPlayer + Service/Controller、播放队列、播放页、迷你播放器、媒体通知 | 真机能播放、切歌、拖动、后台/锁屏 |
| M3 AB 核心 | 状态机、校验、引擎、标记与精调、每曲事务记忆和恢复 | 所有 AB 核心逻辑测试通过，X/Y 切歌案例通过 |
| M4 持久化与异常 | 冷启动快照、重扫身份、权限撤销、系统焦点、旧回调防护、中文 UI 完善 | 重启、息屏、异常和覆盖安装验收 |
| M5 打包验收 | 跑 lint / unit / 真机测试，核对 Manifest、版本、日志；写 README 与测试报告 | 交付 APK、源代码、结果清单、已知问题 |

- 每一阶段先查看当前 repo 状态、读本规格、给出短计划，实施后执行可用测试；不要越过失败的核心功能继续堆 UI。
- 使用独立 Git 提交，提交前查看 diff；不要清空或覆盖已有项目的未提交文件。若目录已有 Android 项目，先理解并询问是否继续复用；不强制重建或 push。禁止编造执行结果；无 Java/SDK/网络时指出确切阻塞并停在可恢复状态。
- 默认只生成 debug APK 供本人测试。不要自动公开仓库、发布 Release、创建付费服务、操作手机上的其他应用。正式开源发布、签名和包名另确认。

### 8.1 本地构建（Windows PowerShell）

前提：Android Studio / SDK Platform、SDK Build Tools、Platform Tools 和匹配的 JDK 已安装。可用官方环境检查命令：

```powershell
java -version
adb version
# 在项目根目录；本地确认 SDK 路径，不把 local.properties 提交到 Git
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
# 连接已授权真机或模拟器后执行：
adb devices
.\gradlew.bat :app:connectedDebugAndroidTest
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

默认 APK 路径为 app/build/outputs/apk/debug/app-debug.apk（以构建输出实际路径为准）；归档名称建议 AB-Music-v0.1.0-debug.apk。保持测试安装签名与 applicationId 一致，以便验证覆盖升级数据保留。debug 签名不作为公开发行正式签名。

### 8.2 月光的远程开发与实机测试安排

1. 家中 ROG：远程登录后让 Codex 在家中本地项目目录写代码、编译、运行单元测试；Android Studio 可先用模拟器做冒烟测试，但最终以小米 15 为准。
2. 公司/手机：使用现有 Syncthing 同步**专门的 APK 输出目录**到小米 15，不同步整个 Gradle 缓存、签名文件、敏感配置。等待文件写入完成后手动安装新 APK。若手机提示安装来源授权，按系统提示为可信文件管理器授权，不关闭设备整体安全防护。
3. 可选：公司电脑获公司允许安装/使用 Android Platform Tools 后，用 USB 调试连接手机（在手机上确认设备授权）；可用 `adb install -r`、`adb logcat` 和截图复现问题。若使用标准无线调试，先配对并确认网络可达；不要在公共互联网开放 adb 端口或绕过公司网络策略。
4. 仅能远程家中电脑且手机不在家时，不假定家中 Codex 能直接操作手机或读取 logcat。用户手动验收并回传截图/脱敏日志/复现步骤；允许的 USB/无线 ADB 环境建立之后，再运行设备端自动化。
5. 缺陷报告建议包含：APK 版本、Android 版本、操作步骤、预期、实际、是否稳定复现、截图/脱敏日志。Codex 每轮修复更新版本标识/构建记录、执行回归、重新输出 APK。

## 9. 验收标准（测试矩阵）

状态：初始全部为 **待测试**。不得把测试计划当作已通过结果。P0 为首版交付阻断；真机适配需用户实测或实际连接设备。使用自制 WAV/测试音频或用户现有合法本地音频；可生成无旋律的短测试信号用于定位边界，不从外网抓取受保护歌曲。

| ID | 优先级 | 用例 | 预期结果 |
|---|---|---|---|
| T01 | P0 | 首次启动授予音频权限 | 音乐列表正确扫描、数量合理，显示标题/歌手/时长 |
| T02 | P0 | 拒绝权限，只添加本地授权文件夹 | 不崩溃；目录歌曲可播放，可稍后重新授权 |
| T03 | P0 | 扫描两首同名不同目录歌曲；双来源指向可确认同一文件 | 前者独立 songId；后者去重且共享 AB |
| T04 | P0 | 搜索歌名/文件名、按歌手/添加时间排序 | 结果正确，筛选状态不破坏现有队列 |
| T05 | P0 | 播放 MP3/FLAC/WAV/M4A 样本、切歌、拖动进度 | 支持的编码正常播放；不支持格式给出反馈 |
| T06 | P0 | X 设置 A、B，重复至少 20 次 | 持续回 A，不误进下一曲，不发生反复 seek 卡死 |
| T07 | P0 | B 未设置时开启、B<A、间隔小于 0.5s、超时长 | 拒绝非法状态且旧记录不被破坏 |
| T08 | P0 | A=0、B=duration、刚好 0.5s 的合法区间 | 能正确循环；B=EOF 不进入下一曲或停在 EOF |
| T09 | P0 | 精调 A/B 各 ±0.1s / ±1s、取消编辑 | 确认才生效；精调后合法，取消不修改记录 |
| T10 | P0 | X 开启 AB，切 Y，切回 X | Y 无历史点时为空；X 两点精确恢复且从 A 播放 |
| T11 | P0 | X、Y 分别设置不同范围与开关，快速交替切换 20 次 | 互不污染、无旧回调触发、状态与当前歌一致 |
| T12 | P0 | X 关闭 AB 再切回 | 两点仍在，AB 保持关闭；正常整曲播放 |
| T13 | P0 | X AB 开启时暂停音乐、再播放 | 按原状态继续循环，暂停期间不产生循环 seek |
| T14 | P0 | X 开启时跨区间拖动、关闭后任意拖动 | 开启时被约束；关闭后允许定位整曲 |
| T15 | P0 | 清除 X 区间、切歌及重启 | X 无点/禁用，Y 数据不变 |
| T16 | P0 | 关闭/开启记忆、恢复启用状态、跳 A、列表标记设置 | 分别按第 3.4 节规则，不隐式覆盖历史 |
| T17 | P0 | 确认保存后立即终止进程，重新启动 | AB 两点和开关准确持久化；恢复时暂停 |
| T18 | P0 | Home/锁屏 10min，通知/蓝牙播放控制 | 正常后台 AB 循环；标准传输控制有效 |
| T19 | P0 | 蓝牙/有线耳机断开、其他音频抢占、来电（方便时） | 按系统音频焦点策略暂停/恢复，AB 记忆仍在 |
| T20 | P0 | 重命名/移走文件、撤目录权限、恢复权限、重新扫描 | 不崩溃、不误套区间、不清空历史；确认相同文件时复用 |
| T21 | P0 | 损坏文件、不可访问、时长未知或替换成短曲 | 错误可见，不非法 seek，不误删记录 |
| T22 | P0 | 同包同签名覆盖安装后重新进入 | AB 记录与全局设置、可恢复队列不丢失 |
| T23 | P0 | 小米 15 重启后手动打开应用 | 数据仍在；不会开机自动播放，手动播放正常 |
| T24 | P0 | 开启飞行模式、关闭 Wi-Fi/移动数据 | 本地可访问音频、扫描、AB 和设置仍可使用 |
| T25 | P0 | 亮/暗主题、字体放大、旋转或配置变化 | UI 不裁切关键控制；Service 不重复创建，不中断循环 |
| T26 | P0 | 普通顺序/随机/单曲/列表循环，开启与关闭 AB | AB 优先但普通模式不丢失；手动切歌仍有效 |
| T27 | P0 | 正在保存时快速连续编辑/切歌 | 最后一次确认的同曲变更正确落盘，跨曲不串写 |
| T28 | P1 | 1000+ 曲库与递归大目录扫描 | 无 ANR，搜索可用，扫描可取消；记录耗时及设备 |
| T29 | P0 | Room schema、旧版本模拟记录覆盖升级；数据库写失败模拟 | 不破坏性迁移；失败不显示已保存，给出提示 |
| T30 | P0 | 释放播放 Service 或停止 AB 后观察日志 | 没有残留 AB 循环任务、重复播放器实例或无效 seek |

### 9.1 循环精度目标（非已测数据）

- 在小米 15 本地 MP3、FLAC、WAV 测试样本上，针对正常区间、最短区间、曲尾区间，每种至少测 20 次循环。记录目标 B、发出 seek 时 player.position、seek 后目标及实际位置、音频听感、是否有漏跳/重复跳。
- 工程目标：常规有效区间的绝大部分触发误差在 150ms 内（建议 P95 ≤ 150ms，按真实日志统计）。位置回调误差不等于听感或解码器输出误差；缓冲、特定编码及设备音频链可能产生间隙。不保证采样级无缝。若达不到目标，报告实际数据和原因，优化后再测，不以虚假数字通过验收。
- 必须实测锁屏/后台持续循环和临近 EOF；任何会自然切到下一曲、死循环、卡住或经常播出 AB 区外可闻片段的问题都属于核心缺陷。

### 9.2 自动化测试建议

- 纯逻辑：AB 状态机表驱动测试、边界毫秒校验、精调、用户 seek clamp、快照恢复、generation 过滤、普通播放模式恢复。
- Room：插入/更新/删除、每曲唯一约束、跨曲独立、A_ONLY 持久化、并发按顺序提交、migration（后续有新版本时）。
- 扫描：用模拟 resolver/测试 URI 验证不同来源键、误匹配风险、授权异常、取消与差量更新。
- Service：用可控 fake player 或仪器测试覆盖 B 到达、EOF fallback、暂停、切换、销毁；真机听测不可由 fake 替代。
- Compose：设置按钮启用条件、未设置/关闭/开启显示、精调弹窗、权限空态。测试不要依赖网络或用户真实歌曲。
- 报告分“已通过/失败/未执行/需真机确认”，逐条列原因及修复建议。覆盖升级涉及旧 APK 时保留旧包和测试数据，不使用卸载重新安装代替。

## 10. 首版交付物与完成定义

1. 清晰的 Android Git 源码项目，README 写明本地构建环境、安装方法、权限、AB 行为、已知限制与后续计划。
2. Gradle Wrapper、固定依赖配置、Room schema、完整中文 strings、项目内 docs/PRODUCT_SPEC.md。
3. AB-Music-v0.1.0-debug.apk（实际构建成功才交付），可选 SHA-256 校验值。
4. TEST_REPORT.md，包含设备/系统版本、已运行命令、测试结果、实际循环精度、未执行项、已知 bug。真实测试缺口必须披露。
5. 源代码提交记录及迭代说明，便于 Codex 后续接力。

定义完成：assembleDebug 成功且能在真机安装；P0 用例通过或明确由用户认可的非核心例外；尤其 T06、T08、T10–T13、T15、T17、T18、T22–T23 不得跳过或靠推断通过。首版可以先交付“待真机验收”构建供用户验证，但不能把它称为正式稳定版。

建议时间（估算，不是交付承诺）：SDK/JDK 已准备且工具链顺畅时，先争取 2–4 小时出核心可安装测试包；包含本文件夹双来源、后台播放、自动记忆、异常处理及完整回归，通常需要约 1–2 个工作日的迭代，真机远程反馈可能更长。以质量闸门优先，不为赶工跳过核心测试。

## 11. 直接提交给 Codex 的第一条指令

将本文放入拟开发项目根目录的 docs/PRODUCT_SPEC.md（或直接附给 Codex），在项目目录启动本地 Codex 并发送：

> 请阅读 docs/PRODUCT_SPEC.md，按其中确定的 AB Music V0.1.0 产品规格从零开发一款原创的 Android 本地音乐播放器。先检查当前仓库和实际 Windows Android 开发环境，给出分阶段实施计划，再开始 M0–M5。使用 Kotlin、Jetpack Compose Material 3、Media3、Room、DataStore，并同时支持 MediaStore 扫描及 SAF 指定文件夹。重点实现每首歌曲一组 AB 区间、自动独立保存两点和上次启用状态、切歌/重启恢复、后台息屏循环。严格执行状态机、权限和持久化约束；不用网络权限、广告、账号、Root/Shizuku。不要实现延期功能或更改已确认的产品需求。每阶段执行真实构建/测试，报告未通过或未执行项；最终输出 debug APK、源码、README 与测试报告。真机小米 15 由我安装验收，若当前未连接设备请提供清晰测试步骤，不要宣称已完成真机测试。若遇到包名/许可/环境等需要主人的决策，先提出问题及建议，不自动公开发布或推送。

## 12. 官方技术参考

以下链接用于实施时复核当前稳定 SDK 及 API 行为；不要将参考文档示例当作本项目已完成或已验证的功能。

- Android 媒体库访问：https://developer.android.com/training/data-storage/shared/media
- Android 13 细粒度媒体权限：https://developer.android.com/about/versions/13/behavior-changes-13#granular-media-permissions
- SAF 目录授权及存储限制：https://developer.android.com/training/data-storage/shared/documents-files
- Media3 后台播放：https://developer.android.com/media/media3/session/background-playback
- Media3 监听与位置事件：https://developer.android.com/media/media3/exoplayer/listening-to-player-events
- Media3 PlayerMessage API：https://developer.android.com/reference/androidx/media3/exoplayer/PlayerMessage

---

**本文不是已实现工程。** 应用名、扫描方式、每曲一组 AB、界面风格为用户已确认；包名、许可证、minSdk、具体版本分界、边界处理和工程阈值是用于减少开发歧义的建议默认值。若存在与用户实际工作流不符的行为（特别是 AB 外拖动、B 设置时自动启用、冷启动暂停），应在开发前说明并由用户决定是否修改，避免后期返工。
