# AB Music 开发进度

更新日期：2026-12-31

当前状态：V0.2.3 修复版已归档。两处歌词页面的显示、逐字高亮和覆盖升级均在模拟器上验证通过。源码和预览版分别见 [GitHub 仓库](https://github.com/hspthinking/AB-Music) 和 [GitHub Releases](https://github.com/hspthinking/AB-Music/releases)。

## V0.2.3 开发记录

- 根据截图用合成方括号逐字歌词复现，V0.2.2 会将行内字词时间当成正文。两项新增断言在修复前失败。
- LrcParser 现在从正文剥离方括号时间戳，以行首确定首字起点，以后续边界确定字词结束时间。EmbeddedLyrics 也处理同步帧文本中的这类标记。已有逐行、尖括号逐字和字幕偏移沿用。
- 关键文件为 LrcParser、EmbeddedLyrics、LrcParserTest、LyricsDeviceTest 和 FullscreenRegressionTest。构建、29 项单测、Lint 和 8 项模拟器回归均通过。覆盖升级后 AB、收藏、歌词偏好和设置比对一致。原反馈歌曲待小米 15 复验。 [预览版 APK](https://github.com/hspthinking/AB-Music/releases/download/v0.2.3/AB-Music-v0.2.3-debug.apk) · [测试报告](TEST_REPORT_V0.2.3.md)

历史状态：V0.2.2 已完成并归档。模拟器覆盖升级、单屏布局和歌词回归通过，小米 15 真机待验收。

## V0.2.2 开发记录

- 收藏已移至音乐库右侧的底部一级导航。收藏排序、搜索、队列及上次页面恢复沿用现有状态。
- 歌曲详情已采用单屏排布，横屏缩短时分栏。全屏歌词与详情共用播放图标行，顺序为播放模式、上一首、播放或暂停、下一首、队列。收藏使用红色，AB 启用时优先提示位于标题和开关之间。
- 两处歌词界面移除了来源标题及菜单入口，保留导入和偏移。新增 Enhanced LRC 字词时间戳解析，以及带换行边界的毫秒型 ID3 SYLT 自动分行。逐字显示使用原播放器位置。Room 和 DataStore 格式沿用 V0.2.1。
- 关键改动为 LibraryScreen、PlayerScreen、PlayerTransport、FullscreenLyrics、AbControls、LyricsPanel、LrcParser、EmbeddedLyrics、LyricsRepository 和 PlaybackController。APK、27 项单测、Lint 和测试 APK 已构建成功。首台模拟器从 V0.2.1 直接覆盖后，34 条 AB、两条收藏、歌词偏好、手动歌词副本、队列、目录及设置逐项一致。
- Android 设备回归 18 项通过，另有 1 项可选专项跳过。最终归档包通过 7 项重点复验，以及 360 dp 短屏、字体缩放 1.30、深色横屏和完整 A/B 时间验证。后续待小米 15 验收真实逐字歌词与界面。 [V0.2.2 APK](dist/AB-Music-v0.2.2-debug.apk) · [测试报告](TEST_REPORT_V0.2.2.md)

历史状态：V0.2.1 的 M0–M5 已完成。最终调试 APK 已归档，覆盖升级和离线回归已通过，等待小米 15 真机验收。

## V0.2.1 阶段计划与执行

基线为 `74afee3`。规格见 [V0.2.1 增量规格](docs/PRODUCT_SPEC_V0.2.1.md)。保留包名、签名、AB 引擎与用户数据。

| 阶段 | 状态 | 工作与验收 |
| --- | --- | --- |
| M0 | 完成 · `915499b` | 确认 JBR、Android SDK、Gradle、模拟器和旧包签名。离线 APK/测试 APK 构建、既有 22 单测和 Lint 任务通过。使用真 V0.2.0 APK 跑通过基线诊断。关键文件为规格、进度与 `MediaDiagnosticTest.kt` |
| M1 | 完成 · `c0f01e2` | EmbeddedLyrics、ContainerLyricTags、LyricsRepository、LyricsSession、LyricsPanel 和 Room schema 3 接入标签、播放时准备、来源选择及偏移保留。离线 APK/测试 APK、22 单测、Lint 和 6 项设备测试通过。MP3、FLAC、M4A、Ogg、Opus 各有同步与静态真实容器样本通过，覆盖 MediaStore、SAF 自动优先级、手动导入、偏移与首选失效回退 |
| M2 | 完成 · `6d47150` | PlayerScreen、FullscreenLyrics、LyricsPanel 增加保留详情的独立路由，共用歌词时间轴与控制器。APK/测试 APK、22 单测、Lint、5 项歌词设备用例及 2 项原 AB 设备用例通过。已验证点跳和进度定位区外钳制、偏移同步、页面重建、切歌与返回 |
| M3 | 完成 · `bf54acf` | WaveformRms、WaveformGenerator、WaveformCache、WaveformRepository 和 DetailSeek 改为 1024 分箱、跨声道 RMS、整曲 P95 参考及柱能量平均。缓存隔离旧版，以 CRC 校验、原子落盘及 64 MiB 控制。构建、24 单测、Lint、3 项设备用例通过，含 WAV、MP3、FLAC、M4A、Ogg、Opus 实解码 |
| M4 | 完成 · `225b03b` | WaveformScheduler、WaveformRepository、DetailSeek 与设置接入应用级单解码调度及优先预取。保留固定轨道和静默线性回退，加入后台预算、低电/温控检查、失败退避与统计。构建、25 单测、Lint、6 项设备用例通过，含详情前预取、全库续做、AB 双样式、迷你播放器及真实解码 |
| M5 | 完成 | 归档 APK、变更与报告。真包覆盖、重启及单独清除波形后重建通过，保留 AB、歌词、收藏、设置、来源和队列。25 项单测、Lint、最终飞行模式 18 项实际设备回归、低电/恢复及深色大字号和旋转测试通过。关键文件为 UpgradeV021Test、FullscreenRegressionTest、WaveformDeviceTest、PlaybackDeviceTest 和 TEST_REPORT_V0.2.1.md |

- 已复现 MP3 TXXX、FLAC Vorbis Comment、M4A `©lyr` 三个含时间文本样本均漏读。旧读取器只检查开头 ID3 的 USLT/SYLT，且仓库曾将读取异常与无歌词合并。
- 旧 `DetailSeek.kt` 在展开 WAVEFORM 详情才查询/生成，冷缓存显示等待文字。旧算法在每个 bin 及绘制柱里均取最大值。PCM16 双声道夹带相同瞬态的强弱样本有 512/512 分箱满格，交替静音为 256/512，恒定及恒定反相各为 512/512。所测 PCM16 数据的时间分箱符合预期，用户原音频格式及真实动态待小米 15 验证。
- V0.2.0 旧包 SHA-256 为 `aaa42d878a8b5a00ba9afb50a92bd97b8a31fd581e7012e9bae8b95e30a1e0ff`，调试证书 SHA-256 为 `7ab54f3aad49aef57c55e3d71a75143cd77441e457c84ad9a3cefb8e769e754a`。现有 v1/v2 Room schema 与 DataStore 键继续保留。

- 同一合成强弱瞬态样本在旧版 512/512 满格。新版 RMS 为 0.0610–0.4907，映射高度 0.218–0.880，满格 0/1024。交替静音保持零能量，恒定与恒定反相皆为真实等高。

- 最终 APK 为 [AB-Music-v0.2.1-debug.apk](dist/AB-Music-v0.2.1-debug.apk)，版本号 3，SHA-256 为 `9746b4e5912db727e64adb0178895b861cd329e70201a7163b66225321a4f6ff`。旧包及原签名保留。
- 息屏 602.824 秒记录 178 次 AB 回跳，触发超出 B 的 P95 为 15 ms，系统媒体暂停有效。后台生成 3 首 220 秒合成音频的真实波形。最终覆盖证据、旧新统计和测试截图见 [V0.2.1 测试报告](TEST_REPORT_V0.2.1.md)。
- 后续验收为小米 15 覆盖安装、HyperOS 息屏、蓝牙控制及原反馈歌曲。真实低存储、权限撤销恢复和千首以上曲库耗时尚未实测。后续会话可先读 V0.2.1 规格、本文件和测试报告，再根据现有提交续测。

历史状态：V0.2.0 的 M0–M5 已完成，调试 APK 已归档，等待小米 15 真机验收。

## V0.2.0 当前状态与阶段计划

规格见 [V0.2.0 增量规格](AB-Music-Codex-Spec-v0.2.0.md)。基线是 `main` 上的 `e515cad`。旧包、v1 schema、DataStore 文件名及键、包名和调试签名沿用。

| 阶段 | 状态 | 工作及验证出口 |
| --- | --- | --- |
| M0 | 完成 · `84a39cd` | 旧 APK 的 SHA-256 和签名已核对。基线编译、既有 12 项单测、Lint 和两项旧包设备测试通过。新增可显式运行的 `UpgradeFixtureTest.kt`，保留真旧包、原 v1 schema 和覆盖测试脚本 |
| M1 | 完成 · `bf57449` | 五标签、独立排序、歌手/专辑及收藏已实现。关键文件为 `LibraryBrowser.kt`、`LibraryGroups.kt`、`FavoriteRepository.kt`、`MusicDatabase.kt`、`SettingsRepository.kt` 和 Room `2.json`。编译、15 项单测和 Lint 通过。第二台模拟器的旧包覆盖比对、收藏两入口、标签重建恢复及收藏变更不改播放队列均通过 |
| M2 | 完成 · `2fe037a` | `MiniPlayer.kt`、`PlaybackSeekBar.kt`、`MainActivity.kt` 和 `LibraryScreen.kt` 增加双层迷你播放器。沿用带 songId 的 Controller 定位，显示实际时间、预览时间、AB、播放和下一首。编译、15 项单测、Lint 和设备测试通过。设备验证区外定位夹到 B−1、取消拖动不提交、暂停与展开互不干扰、手动下一曲和队尾禁用 |
| M3 | 完成 · `ab1439e` | `WaveformGenerator.kt`、`WaveformPeaks.kt`、`WaveformCache.kt`、`WaveformRepository.kt` 和 `DetailSeek.kt` 接入默认真实波形及普通模式。512 分箱，16 MiB 原子缓存。已修复 AAC 负时间戳误判为结束。构建、18 项单测、Lint 和 4 项设备测试通过。WAV 强弱/静音、MP3、FLAC、M4A、Ogg/Vorbis、Opus 和原 AB 设备回归均通过 |
| M4 | 完成 · `d455804` | `LrcParser.kt`、`LyricsRepository.kt`、`EmbeddedLyrics.kt`、`LyricsPanel.kt` 和 `PlayerScreen.kt` 新增本地歌词、同步、按曲偏移及封面切换。构建、22 项单测、Lint 和 3 项设备测试通过。验证同目录/同名不同目录、手动导入优先级、恢复自动匹配、ID3 USLT/SYLT，以及歌词点跳受 AB 限制 |
| M5 | 完成 | 最终 APK 包名和签名与旧版一致。主模拟器直接覆盖后，原 AB、设置、索引、目录、队列和暂停进度逐项通过。构建、22 项单测、Lint 和 11 项设备组合回归通过，另有独立覆盖测试通过。播放中生成波形，随后息屏 601.857 秒记录 174 次连续回跳，系统媒体暂停有效。关键文件为 `PlayerV020Test.kt`、`CHANGELOG.md`、`TEST_REPORT_V0.2.0.md` |

- 本轮已完成歌曲/歌手/专辑/文件夹/收藏五标签、独立排序、收藏、迷你进度、真实波形、LRC 同步与按曲偏移。新功能复用现有播放与 AB 控制层。
- 进行中与待完成项为小米 15 真机验收。优先核对覆盖安装、真实息屏/蓝牙控制、来电和音频焦点、曲尾听感，以及长音频的波形耗时。完整结果和待测项见 [V0.2.0 测试报告](TEST_REPORT_V0.2.0.md)。
- APK 为 `dist/AB-Music-v0.2.0-debug.apk`，版本号 2，SHA-256 为 `aaa42d878a8b5a00ba9afb50a92bd97b8a31fd581e7012e9bae8b95e30a1e0ff`。保留 `dist/AB-Music-v0.1.0-debug.apk` 作为旧包。 [变更说明](CHANGELOG.md)

新会话先读增量规格、原规格和本文件，再按最新 Git 与测试状态接续。

## V0.1.0 历史基线

## 当前状态

- **已完成**　MediaStore 和 SAF 本地曲库、授权目录管理、搜索排序、内嵌封面、Media3 后台播放和队列、中文 Material 3 界面、AB 循环和精调、每曲独立记忆与开关、冷启动暂停恢复、设置与离线备份限制。
- **进行中**　等待小米 15 真机验收。M0–M5 的代码、模拟器验证和 APK 归档已完成，尚无正在实现的功能模块。
- **待完成**　小米 15 安装、息屏与蓝牙控制、音频焦点、实机曲尾与循环听感、真机重启和覆盖安装。剩余用例以 [TEST_REPORT.md](TEST_REPORT.md) 为准。正式包名、原始代码许可证和正式签名在公开发布前确认。
- **APK**　项目根目录 `dist/AB-Music-v0.1.0-debug.apk`。SHA-256 为 `79c2e306c915ae0ce0364f8753e9da2f52e5855e01376371720c9f0e48477425`。校验文件与 APK 同目录。构建产物由 Git 忽略，源代码和报告由 Git 管理。

## 阶段记录

| 阶段与本地提交 | 完成的工作 | 关键文件 | 编译和测试 |
| --- | --- | --- | --- |
| M0 · `3a989af` | 检查 Windows 工具链，建立单模块 Compose 项目、Wrapper、主题、Manifest 和产品规格副本 | `settings.gradle.kts`、`gradle/libs.versions.toml`、`app/build.gradle.kts`、`docs/PRODUCT_SPEC.md` | 空壳 `assembleDebug` 成功，单测任务为 `NO-SOURCE` |
| M1 · `afeaeab` | 建立 Room 索引、授权目录、去重基础、搜索与排序 | `data/media/AudioSources.kt`、`data/repository/LibraryRepository.kt`、`data/local/MusicDatabase.kt`、`ui/library/`、`app/schemas/` | 构建成功，3 项单测通过，模拟器扫描两段 WAV |
| M2 · `413a3d2` | 建立唯一 Media3 播放服务、队列、进度、迷你播放器及系统媒体控制 | `playback/PlaybackService.kt`、`playback/PlaybackCoordinator.kt`、`playback/PlaybackController.kt`、`ui/player/PlayerScreen.kt` | 构建成功，累计 5 项单测通过，后台下一首和暂停生效 |
| M3 · `a8b5dcc` | 毫秒 AB 状态机、位置触发及曲尾回跳、精调、序列化事务和每曲记忆 | `domain/abloop/AbRange.kt`、`playback/AbLoopEngine.kt`、`playback/PlaybackRepository.kt`、`ui/player/AbControls.kt`、`PlaybackDeviceTest.kt` | 构建成功，累计 12 项单测与 1 项设备测试通过。常规 WAV 20 次，触发位置误差 P95 10 ms |
| M4 · `b7b3187` | 稳健文件身份、封面、队列和进度检查点、冷启动暂停恢复、设置和错误提示 | `playback/SnapshotStore.kt`、`data/media/ArtworkRepository.kt`、`data/repository/LibraryRepository.kt`、`playback/PlaybackCoordinator.kt`、`README.md` | 构建成功，12 项单测和 2 项设备测试通过。模拟器强制停止重开、覆盖安装、重启后恢复验证通过 |
| M5 · `M5: Verify and document the V0.1.0 test build` | 核对包名、版本、签名及合并权限，补齐 SAF 同文件映射，归档 APK、测试报告和本进度页 | `AndroidManifest.xml`、`res/xml/data_extraction_rules.xml`、`AudioSources.kt`、`PlaybackDeviceTest.kt`、`TEST_REPORT.md`、本文件 | 构建成功，12 项单测与最终 APK 的 2 项设备测试通过。Lint 0 错误、4 警告、1 提示。模拟器息屏 620.5 秒记录 269 次连续 AB 回跳，系统媒体会话暂停成功。双来源去重、SAF 重新授权、损坏 WAV 和飞行模式播放已验证 |

表中 Kotlin 源码路径位于 `app/src/main/java/io/github/hspthinking/abmusic/`。设备测试位于 `app/src/androidTest/`，单测位于 `app/src/test/`。

## 已知问题与下一步

1. 在小米 15 安装调试包，记录系统版本，优先验证 [真机验收步骤](TEST_REPORT.md#小米-15-优先验收)。真机测试缺口涉及锁屏系统策略、蓝牙及耳机断开、音频焦点和曲尾听感。
2. 使用合法本地 MP3、FLAC、WAV 样本，分别记录常规、短区间和曲尾循环各至少 20 次。播放器位置误差和实际听感分开记录。
3. 补充物理文件移走、替换成短曲、长文件首次指纹计算期间的快速编辑，以及 Room 写入失败测试。Room 当前为 v1，后续 schema 变更需要迁移和旧数据验证。
4. 按测试报告的未完成项更新结果。P1 功能保留在原规格的延期范围内。

## 新会话接手

1. 先读 [V0.2.0 增量规格](AB-Music-Codex-Spec-v0.2.0.md)、[原开发规格](AB-Music-Codex-Spec-v0.1.0.md) 和本文件，再查看对应版本的测试报告。
2. 在项目根目录运行 `git status --short` 和 `git log --oneline -6`，核对工作区是否有尚未提交的改动。按阶段表定位已有实现，从最后一个未完成验证或缺陷继续。
3. 使用 [README](README.md) 的构建命令。JDK 可使用 Android Studio 随附的 JBR，SDK 路径可从 `local.properties` 或 `ANDROID_HOME` 获取。依赖已缓存时可用 `--offline`。设备命令先核对 `adb devices -l` 的序列号。
4. 每完成一个模块或重要步骤，在本文件及时记录已完成项、在做项及进度、未完成项、关键文件、编译测试结果、已知问题与下一步。每个稳定阶段验证后先检查 diff，再做本地 Git 提交。
5. 如果会话中断，保留当前代码、测试输出与未验证项。接手时以当前 Git 和实际运行结果为准，已完成的模块仅在受本次改动影响时补做回归。
