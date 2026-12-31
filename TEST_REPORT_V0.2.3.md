# AB Music V0.2.3 测试报告

## 修复

截图显示的是行内方括号逐字时间标记。旧版本会读掉行首时间，把每个字之后的方括号时间留在正文。用相同标记形式的合成文本重现，新增的两项断言在修复前失败。

新版读取行首作为首字的开始时间，读取后续标记作为逐字边界。详情和全屏从同一解析结果取得干净文本与时间范围。错序、超范围或混用的标记会从正文移除，相关行退回按行同步。已有尖括号逐字、普通 LRC、手动偏移和点击定位纳入复验。 [方括号逐字格式参考](https://amll.dev/en/guides/lyric/formats)

## 验证

- 构建、29 项 JVM 单测、Lint、测试 APK 构建均通过。
- Android 16 模拟器上 8 项设备回归通过。合成方括号歌词在详情和全屏只出现正文，定位至字词时触发对应高亮。20 次 AB 回跳、全屏切换、手动导入、USLT/SYLT、MediaStore 及 SAF 用例通过。独立导入的合成 FLAC 内嵌歌词也在两页正确显示。 [全屏效果截图](https://github.com/hspthinking/AB-Music/releases/download/v0.2.3/AB-Music-v0.2.3-lyrics.png)
- 真包从 V0.2.2 覆盖安装到 V0.2.3。比对了 47 条 AB 记录、3 条收藏、歌词偏好、手动歌词副本、队列、授权目录和 DataStore 设置，结果一致。
- 验证使用了截图所示时间标记语法的合成歌词。原歌曲文件及小米 15 实际效果待真机复验。

## 安装包

版本为 0.2.3（5），包名为 `io.github.hspthinking.abmusic`，调试签名沿用 V0.2.2。

[AB-Music-v0.2.3-debug.apk](https://github.com/hspthinking/AB-Music/releases/download/v0.2.3/AB-Music-v0.2.3-debug.apk) · [SHA-256](https://github.com/hspthinking/AB-Music/releases/download/v0.2.3/AB-Music-v0.2.3-debug.apk.sha256)
