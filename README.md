# AB Music

AB Music 是面向 Android 的简体中文离线本地音乐播放器。它扫描系统媒体库和授权文件夹，并为每首歌独立保存 AB 起止点和上次启用状态。播放器支持逐字歌词、独立收藏入口、真实波形和单屏播放详情。 [变更说明](CHANGELOG.md) · [V0.2.3 测试报告](TEST_REPORT_V0.2.3.md) · [开发进度](PROGRESS.md)

## 安装与使用

从 [GitHub Releases](https://github.com/hspthinking/AB-Music/releases) 下载 V0.2.3 的测试 APK，在 Android 10 或更新版本的手机上打开安装。调试包沿用 `io.github.hspthinking.abmusic` 和原签名，版本为 0.2.3（5）。原签名安装的 V0.2.2 可以覆盖升级。首次安装可授予读取音频权限，也可单独授权文件夹。

1. 在歌曲、文件夹或搜索结果中点歌，从对应的浏览列表建立播放队列。迷你播放器可重新打开歌曲详情。
2. 播放或暂停后定位到片段起点，点「设为 A」，再在片段终点点「设为 B」。紧凑布局用「A+」和「B+」。精确输入或调整时可点 A/B 的时间。最短区间为 0.5 秒。
3. 设置合法 B 后自动开启循环。默认跳回 A，区间外拖动会定位至最近的有效边界。关闭 AB 会保留两点与该曲的关闭状态。暂停音乐保留 AB 状态，清除会删除该曲记录。切换歌曲时恢复各自的 AB，冷启动恢复歌曲和进度后保持暂停。
4. 媒体控制支持后台播放、系统暂停和切歌。可在设置中调整自动记忆、启用状态恢复、跳转行为和列表标记。
5. 左右滑动音乐库可切换分类，底部导航直接打开收藏。详情页爱心或歌曲更多菜单可收藏。播放详情默认显示真实 RMS 波形，曲库在后台补齐缓存，也可在设置中切为普通进度条。
6. 在详情页切换歌词，点展开图标进入全屏。方括号和尖括号逐字 LRC 的时间标记用于同步高亮，正文显示歌词文字。歌词菜单可导入本地 LRC、清除手动关联或调整偏移，手动歌词副本随应用数据保留。

## Windows 构建

开发使用 Android SDK 37.0、Build Tools 36.0.0、Gradle 9.6.0、AGP 9.5.2 和 Android Studio 自带 JDK 25。最低 Android 10（API 29），编译与目标 API 37，基于本机已安装的稳定 SDK。依赖版本固定在 `gradle/libs.versions.toml`，Google 的 Android 下载端点仅作为 Google Maven 下载后备。 [Android 构建工具兼容表](https://developer.android.com/build/releases/about-agp)

将 `JAVA_HOME` 指向兼容的 JDK。设置 `ANDROID_HOME`，或在项目的 `local.properties` 配置 `sdk.dir`。

```powershell
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb devices -l
.\gradlew.bat :app:connectedDebugAndroidTest
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

如果本地 Gradle 代理不可用而官方仓库可直连，可在这次构建追加 `'-Dhttp.proxyHost=' '-Dhttps.proxyHost='`。依赖准备好后可用 `--offline`。Room v1、v2、v3 schema 保存在 [app/schemas](app/schemas)。验证升级需使用同包名同签名执行覆盖安装并保留应用数据。

## 权限与数据

- Android 13 及以上申请 `READ_MEDIA_AUDIO`，Android 10–12L 使用 `READ_EXTERNAL_STORAGE`。SAF 只保存用户所选本地文件夹的只读授权，移除目录不会改动原始文件。
- 媒体播放前台服务与本地唤醒锁用于持续播放。曲库索引、AB 记录、上次播放队列及偏好保留在本机，Android 自动备份已关闭。清除应用数据或卸载会丢失这些记录。
- AB 使用 Media3 位置触发和曲尾事件回跳。回跳精度受编码器、解码器及设备音频链影响。歌词修复结果见 [V0.2.3 测试报告](TEST_REPORT_V0.2.3.md)。

应用内「关于」提供第三方许可。
