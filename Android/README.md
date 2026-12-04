# FreeMOMO Android

## 构建

要求 JDK 17、Android SDK 35 和 Python 3.9+。设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，在本目录运行：

```bash
./gradlew testDebugUnitTest :algorithm:test
./gradlew assembleRelease
```

当前源码版本为 v1.0.5，`versionCode` 为 `105`。Release APK 在 `app/build/outputs/apk/release/` 下。

首次构建中的 `:preparePhonon` 会下载并校验 LiteRT Community 的 Phonon 31M（美音）和 Kokoro-82M（英音，CPU 版本）。两款模型使用 Apache-2.0 许可，随 APK 打包。每种口音提供男声与女声，播放速度可独立调整。首次使用一种口音时会将相应模型安装到私有目录。合成音频缓存上限为 32 MiB，并清理超过 14 天的缓存。

## 签名

`signing/release.properties` 存在时使用本机 Release 密钥，否则输出未签名 APK。覆盖已安装的正式版需要原有证书。密钥与签名配置由 Git 忽略。
