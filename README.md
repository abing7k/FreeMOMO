# FreeMOMO v1.0.3

**FreeMOMO 是一款以墨墨背单词的学习体验为参考、基于墨墨公开 SSP-MMC/DHP 研究算法独立实现的本地化开源背词软件。** 核心复习调度使用同一公开研究模型的 Kotlin/JVM 实现，学习数据存储在设备本地。

FreeMOMO 与墨墨背单词及 MaiMemo, Inc. 无隶属、合作或官方授权关系。项目使用的是公开发布的研究模型与算法参考代码，未复用商业客户端私有实现、加密数据库、在线服务或商业词库。公开的 SSP-MMC 资料不等于墨墨当前商业客户端全部内部参数，因此本项目不宣称复刻其未公开的线上配置。

## 项目目录

- `Android/` — 可独立构建的 Kotlin、Jetpack Compose、Room Android 工程，包含纯 Kotlin/JVM 记忆引擎。
- `iOS/` — iOS 占位目录。
- `releases/` — Android 发布记录及 APK 校验信息。
- `LICENSE` — FreeMOMO 项目许可证。
- `THIRD_PARTY_NOTICES.md` — SSP-MMC 算法来源、论文引用和上游 MIT 许可文本。

## 记忆算法

`Android/algorithm/` 独立实现公开研究中的 **DHP 半衰期模型**和 **SSP-MMC 最优复习间隔策略**。DHP 的初始半衰期、回忆转移和遗忘转移依据公开公式实现。SSP-MMC 求解器使用几何半衰期网格及 Bellman 期望成本最小化。

FreeMOMO 的产品适配层增加了三档反馈中的“模糊”、日内重现、个人记忆因子和用户偏好。这些是 FreeMOMO 的扩展，不属于上游公开算法公式。算法来源、实现边界和致谢见 [第三方与算法致谢](THIRD_PARTY_NOTICES.md) 及 [算法说明](docs/algorithm.md)。

我们特别感谢 MaiMemo, Inc. 将 SSP-MMC 研究代码以 MIT 许可公开，并感谢论文作者 Junyao Ye、Jingyong Su、Yilong Cao 的研究工作。

## Android v1.0.3

- 应用版本 `1.0.3`，Android `versionCode` `103`
- 应用 ID `org.freemomo.app`
- 最低系统版本 Android 8.0（API 26）
- 构建要求 JDK 17 和 Android SDK 35

在本目录执行：

```bash
cd Android
./gradlew testDebugUnitTest :algorithm:test
./gradlew assembleRelease
```

Release APK 输出到 `Android/app/build/outputs/apk/release/app-release.apk`。安装包可从 [GitHub Release](https://github.com/abing7k/FreeMOMO/releases/tag/v1.0.3) 下载。在 Assets 中选择 `FreeMOMO-Android-v1.0.3.apk`。改动见 [更新日志](CHANGELOG.md)。

本机 Release 签名密钥和 `Android/signing/release.properties` 不纳入源码仓库。请妥善保管私钥，后续 Android 更新必须使用同一密钥签名。

## 选词与本机数据

在「选词」点词书可浏览章节和词汇，点单词可查看释义。用词书菜单「学此词书」切换当前词书后，再通过「新词待选」为当前词书手动勾选或自动选词。自动方式支持顺序和随机，手动勾选在提交后才写入记忆计划。词汇和学习记录跨词书共享，换书只影响接下来从哪本词书选新词。词书完成预估以尚未首次学习的词数为基础。合并每日定额时，按近期新词学习速度或当日复习占用后的容量估算。

「我的 → 记忆算法」显示 FreeMOMO 实际运行的 SSP-MMC + DHP。墨墨还公开了后续研究 [SSP-MMC-Plus](https://github.com/maimemo/SSP-MMC-Plus)。墨墨商业客户端的 MM-6.0 1.8.0 尚未找到与之对应的可验证公开实现或参数。

「我的 → 发音设置」可切换口音、速度和答案前后自动发音次数。内置词书的单词与例句自带离线音频，自定义词条需要本地音频或系统已安装的离线英文语音。

在「我的 → 数据管理」可导出 ZIP 到应用外。备份包含选词、词书、学习记录、统计和设置，恢复前会先保留当前本机数据的 ZIP 快照。待新学的选词通过 ZIP 迁移。应用内备份随本机初始化一起清除，导出的文件和服务器上的 WebDAV 数据仍然保留。

## 许可

FreeMOMO 项目采用 MIT License。第三方研究算法许可和论文引用要求见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。种子词书元数据将其内容标记为 FreeMOMO MIT 示例词条。
