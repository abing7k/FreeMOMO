# FreeMOMO Android

## 构建

要求 JDK 17、Android SDK 35 和 Python 3.9+。设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，在本目录运行：

```bash
./gradlew testDebugUnitTest :algorithm:test
./gradlew assembleRelease
```

当前源码版本为 v1.0.4，`versionCode` 为 `104`。Release APK 在 `app/build/outputs/apk/release/` 下。

首次构建中的 `:prepareKokoro` 会下载并校验固定版本的 Sherpa-ONNX Android 运行库和 Kokoro INT8 模型。准备产物存于 `.gradle/kokoro-bundle/`，APK 内包含运行所需文件。模型使用美音 `af_heart`、英音 `bf_emma`，首次播放需要初始化模型，之后会复用本地语音缓存。

## 签名

`signing/release.properties` 存在时使用本机 Release 密钥，否则输出未签名 APK。覆盖已安装的正式版需要原有证书。密钥与签名配置由 Git 忽略。
