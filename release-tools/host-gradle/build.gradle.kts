plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

val sourceDir = file(providers.gradleProperty("swingHostSource").get())
val packageDir = file(providers.gradleProperty("swingHostPackage").get())

android {
    namespace = "dev.swingrdp.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.swingrdp.app"
        minSdk = 33
        targetSdk = 34
        versionCode = 11
        versionName = "0.3.1"
        ndk.abiFilters += "arm64-v8a"
    }
    sourceSets.named("main") {
        manifest.srcFile("AndroidManifest.xml")
        java.srcDirs(sourceDir.resolve("java"), sourceDir.resolve("kotlin"))
        res.srcDir(sourceDir.resolve("res"))
        jniLibs.srcDir(packageDir.resolve("lib"))
        assets.srcDir(packageDir.resolve("assets"))
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs.useLegacyPackaging = true
        resources.pickFirsts += setOf("META-INF/LICENSE.md", "META-INF/LICENSE-notice.md")
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("androidx.window:window:1.3.0")
}
