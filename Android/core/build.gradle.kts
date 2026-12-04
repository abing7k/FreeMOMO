plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val speechBundle = rootProject.layout.projectDirectory.dir(".gradle/sherpa-v202")
val speechRuntime = files(
    speechBundle.file("sherpa-onnx-2.0.2.aar"),
    speechBundle.file("piper-phonemize-1.5.9.aar")
).builtBy(":prepareKokoro")

android {
    namespace = "com.freemomo.core"
    compileSdk = 35
    sourceSets["main"].assets.srcDir(speechBundle.dir("assets"))

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

tasks.named("preBuild") {
    dependsOn(":prepareKokoro")
}

dependencies {
    compileOnly(speechRuntime)
    implementation(libs.androidx.core.ktx)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
}
