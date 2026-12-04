# FreeMOMO Android

## 构建

要求 JDK 17、Android SDK 35 和 Python 3.9+。设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，在本目录运行：

```bash
./gradlew testDebugUnitTest :algorithm:test
./gradlew assembleRelease
```

当前源码版本为 v1.0.9，`versionCode` 为 `109`。Release APK 在 `app/build/outputs/apk/release/` 下。

首次构建中的 `:prepareKokoro` 校验 Sherpa-ONNX 2.0.2 官方 Android TTS 引擎 APK，并解包其中的 Kokoro v1.1 INT8 模型、音色和音素表。FreeMOMO 内置 Sherpa-ONNX 和 Piper Phonemize，可离线运行。模型提供 Maple 美音女声和 Vale 英音女声。男声试用同包中的 zm_010 音色，并按设置使用英式或美式音素规则。合成音频缓存上限为 32 MiB，清理超过 14 天的缓存。

## 签名

`signing/release.properties` 存在时使用本机 Release 密钥，否则输出未签名 APK。覆盖已安装的正式版需要原有证书。密钥与签名配置由 Git 忽略。
