plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

subprojects {
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        systemProperty(
            "robolectric.dependency.repo.url",
            System.getProperty("robolectric.dependency.repo.url", "https://maven.aliyun.com/repository/public")
        )
        systemProperty("robolectric.dependency.repo.id", "aliyun")
        testLogging {
            events("passed", "skipped", "failed")
            showStandardStreams = false
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

tasks.register<Exec>("prepareKokoro") {
    description = "Prepare Kokoro v1.1 INT8 from the official Sherpa-ONNX Android engine"
    val script = layout.projectDirectory.file("tools/prepare_kokoro.py")
    val bundle = layout.projectDirectory.dir(".gradle/sherpa-v202")
    inputs.file(script)
    outputs.dir(bundle.dir("assets"))
    outputs.files(bundle.file("sherpa-onnx-2.0.2.aar"), bundle.file("piper-phonemize-1.5.9.aar"))
    commandLine("python3", script.asFile.absolutePath)
}
