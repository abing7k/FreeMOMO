# FreeMOMO

FreeMOMO 是一款开源、离线优先的 Android 背单词应用。它参考墨墨背单词的学习流程，用 Kotlin 实现公开的 SSP-MMC 与 DHP 研究方法。词书、选词和复习记录保存在本机。

## 安装与构建

- **Android 8.0 或更新版本。** 已发布的安装包可在 [GitHub Releases](https://github.com/abing7k/FreeMOMO/releases) 下载。
- 当前源码版本为 **v1.0.9**，Android 构建编号为 **109**。改动见 [更新日志](CHANGELOG.md)。
- 从源码构建需要 JDK 17、Android SDK 35 和 Python 3.9+。首次构建会校验并提取 Sherpa 官方安装包里的 Kokoro v1.1 INT8 模型。

```bash
cd Android
./gradlew assembleRelease
```

APK 输出到 `Android/app/build/outputs/apk/release/`。签名配置和测试命令见 [Android 构建说明](Android/README.md)。

## 怎么用

1. **选词**　点书名浏览目录，点单词看释义。从词书菜单选择「学此词书」，再用「新词待选」手动勾选或自动补足。已加入的词和学习历史跨词书保留。
2. **复习**　在「复习」开始练习，翻开答案后选择认识、模糊或忘记。「我的 → 记忆算法」可设置每日学习量和反馈规则。
3. **发音**　在「我的 → 发音设置」选择英音、美音、男女声和三档语速，单词与例句自动播放可独立开关。默认使用 Kokoro v1.1 和 Sherpa-ONNX 离线朗读。切到 Google 在线后，朗读文本会发送给 Google，音色由 Google 提供。
4. **备份**　在「我的 → 数据管理」导出 ZIP。词书、待学词、复习记录、统计和设置会写入备份。恢复前会先保存当前本机数据。

## 项目与许可

Android 工程在 `Android/`，记忆引擎在 `Android/algorithm/`，iOS 目录为预留。FreeMOMO 采用 [MIT License](LICENSE)，第三方模型、运行库和研究代码各自的许可见 [第三方声明](THIRD_PARTY_NOTICES.md)。

FreeMOMO 是独立项目。当前复习调度基于公开研究模型，应用内显示实际使用的算法。[记忆算法说明](docs/algorithm.md)

## 致谢

- 感谢 Hexgrad 和 Sherpa-ONNX 提供 Kokoro 模型与 Android 运行库。[Kokoro v1.1](https://huggingface.co/hexgrad/Kokoro-82M-v1.1-zh) · [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx)
- 感谢 **墨墨背单词（MaiMemo）**及论文作者开放记忆算法研究。[SSP-MMC](https://github.com/maimemo/SSP-MMC) · [后续研究 SSP-MMC-Plus](https://github.com/maimemo/SSP-MMC-Plus)
