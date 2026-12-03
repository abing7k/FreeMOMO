plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val kokoroBundle = rootProject.layout.projectDirectory.dir(".gradle/kokoro-bundle")
val kokoroRuntime = files(kokoroBundle.file("sherpa-onnx-2.0.3.aar")).builtBy(":prepareKokoro")

android {
    namespace = "com.freemomo.core"
    compileSdk = 35
    sourceSets["main"].assets.srcDir(kokoroBundle.dir("assets"))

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
    compileOnly(kokoroRuntime)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
}
