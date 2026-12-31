# AB Music V0.2.2 测试报告

2026-12-31 使用 Android 16 模拟器测试。调试包沿用原应用 ID 和签名，版本号为 0.2.2（4），minSdk 为 29。最终 APK 的 SHA-256 为 `4a79c2006131a3deff8b9a305fd8f094b4d5228cb2d0dda97afadce949064a35`。 [安装包](dist/AB-Music-v0.2.2-debug.apk) · [SHA-256 文件](dist/AB-Music-v0.2.2-debug.apk.sha256)

## 覆盖安装

两台保有 V0.2.1 项目测试数据的模拟器均用 V0.2.2 候选包执行了 `adb install -r`。检查覆盖前后的 AB、收藏、歌词偏好、手动歌词副本、队列、授权目录和原始 DataStore 设置，比较结果一致。第二台覆盖后正常启动。随后收紧了短屏布局，迁移和播放控制代码沿用已验证的实现。

| 模拟器 | AB 记录 | 收藏 | 歌词偏好 | 手动歌词副本 | 队列条目 | 授权目录 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 5562 | 34 | 2 | 3 | 1 | 1 | 1 |
| 5560 | 6 | 2 | 2 | 1 | 4 | 1 |

Room schema 沿用 v3。本版增加了只读的播放器位置采样，AB 循环、定位约束和快照逻辑沿用 V0.2.1。既有歌词首选保留，用户新导入的歌词通过原自动优先级显示。

## 功能验证

- 收藏位于底部一级导航，在音乐库右侧。收藏状态、页面重建恢复、取消收藏后队列不变均纳入设备测试。
- 歌曲详情在同一屏显示控制。全屏歌词与详情使用同一排播放模式、上一首、播放或暂停、下一首及播放队列图标。详情保留 AB 点、开关和精调，并将优先提示放在标题与开关之间。
- 实测默认竖屏、360 dp 宽短屏下字体缩放 1.30、及深色横屏。短屏校验了歌词入口、时间、队列和 AB 操作均可见，并确认竖向滑动不移动详情页。 [歌曲详情](dist/AB-Music-v0.2.2-player.png) · [短屏大字体](dist/AB-Music-v0.2.2-compact.png) · [深色横屏](dist/AB-Music-v0.2.2-landscape.png) · [全屏歌词](dist/AB-Music-v0.2.2-lyrics.png)
- Enhanced LRC 读取行内尖括号时间戳。带明确换行边界的毫秒型 ID3 SYLT 可按片段逐字显示。普通同步歌词仍按行高亮。静态文本保持可浏览。 [Enhanced LRC 时间标记](https://amll.dev/en/guides/lyric/formats) · [Media3 播放位置](https://developer.android.com/reference/androidx/media3/session/MediaController#getCurrentPosition())
- 合成词段检查了双偏移、重复行、错序标记、跳转后逐字色阶和跳回起点。设备上验证全屏拖动与歌词点跳仍受原 AB 边界约束。全屏与详情切换期间累计 20 次回跳。

## 构建

`assembleDebug testDebugUnitTest lintDebug assembleDebugAndroidTest --offline` 通过。27 项 JVM 单测通过。Android 设备回归注册 19 项，其中 18 项实际通过，1 项可选低电专项按条件跳过。归档 APK 另通过 7 项收藏、逐字歌词和播放器冒烟测试，并复验大字体下两个 AB 时间的完整显示。小米 15 真机显示、真实歌词文件和 HyperOS 底部安全区仍待验收。
