# FreeMOMO Android v1.0.3

这是可独立构建的 Android 工程。记忆算法位于 `algorithm/`，Android 应用与功能模块位于工程根目录下。

## 构建与测试

要求 JDK 17 和 Android SDK 35。设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 后，在本目录运行：

```bash
./gradlew testDebugUnitTest :algorithm:test
./gradlew assembleDebug
./gradlew assembleRelease
```

APK 默认输出到 `app/build/outputs/apk/`。项目版本为 `1.0.3`，`versionCode` 为 `103`。

## Release 签名

Release 使用本机 `signing/release.properties` 指向的密钥。签名配置和密钥被 `.gitignore` 排除。没有本地签名配置时，Gradle 仍可构建未签名 Release APK。发布更新时必须保留并继续使用同一密钥。


内置发音已随工程提供。词书内容更新后可使用 eSpeak NG 和 FFmpeg 本地重新生成发音素材。

```bash
python3 tools/generate_seed_audio.py
```
