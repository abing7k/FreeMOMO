# FreeMOMO Android

## 构建

要求 JDK 17、Android SDK 35 和 Python 3.9+。设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，在本目录运行：

```bash
./gradlew testDebugUnitTest :algorithm:test
./gradlew assembleRelease
```

当前源码版本为 v1.0.4，`versionCode` 为 `104`。Release APK 在 `app/build/outputs/apk/release/` 下。

首次构建中的 `:preparePhonon` 会下载并校验 Hugging Face `litert-community/phonon-31m-en` 的 INT8 LiteRT-LM 模型。模型采用 Apache-2.0 许可，准备产物存于 `.gradle/phonon-bundle/`，APK 内包含模型文件。单词和例句均由 MediaPipe Text-to-Speech 在设备本地合成。模型目前仅支持美式英语。首次播放时会将模型安装到应用私有目录，后续复用模型运行缓存和生成的音频缓存。模型约 87 MB，合成音频缓存上限为 32 MiB，并清理 14 天前的缓存。

## 签名

`signing/release.properties` 存在时使用本机 Release 密钥，否则输出未签名 APK。覆盖已安装的正式版需要原有证书。密钥与签名配置由 Git 忽略。
