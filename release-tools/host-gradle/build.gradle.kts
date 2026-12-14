plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

val sourceDir = file(providers.gradleProperty("swingHostSource").getOrElse(rootProject.file("app/src/main").absolutePath))
val packageDir = file(providers.gradleProperty("swingHostPackage").getOrElse(rootProject.file("build/host-package").absolutePath))
providers.gradleProperty("swingHostOutput").orNull?.let { layout.buildDirectory.set(file(it)) }
// Defaults keep the released identity. A probe build can install beside it without
// touching the existing app, its data, or its signature lineage.
val hostApplicationId = providers.gradleProperty("swingHostApplicationId").getOrElse("dev.swingrdp.app")
val hostPermissionPrefix = providers.gradleProperty("swingHostPermissionPrefix").getOrElse("dev.swingrdp")
val hostLabel = providers.gradleProperty("swingHostLabel").getOrElse("SWingRDP")

android {
    namespace = "dev.swingrdp.app"
    compileSdk = 35
    defaultConfig {
        applicationId = hostApplicationId
        manifestPlaceholders["swingPermissionPrefix"] = hostPermissionPrefix
        manifestPlaceholders["swingAppLabel"] = hostLabel
        minSdk = 33
        targetSdk = 34
        versionCode = 11
        versionName = "0.3.1"
        ndk.abiFilters += "arm64-v8a"
    }
    sourceSets.named("main") {
        manifest.srcFile(sourceDir.resolve("AndroidManifest.xml"))
        java.srcDirs(sourceDir.resolve("java"), sourceDir.resolve("kotlin"))
        res.srcDir(sourceDir.resolve("res"))
        jniLibs.srcDir(packageDir.resolve("lib"))
        assets.srcDirs(packageDir.resolve("assets"), rootProject.file("third-party/w2in/sdk"))
    }
    sourceSets.named("test") {
        // JVM tests live next to the main source tree, not inside app/src/main.
        java.srcDir(sourceDir.resolveSibling("test-jvm"))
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
    // Substituted by the pinned W2IN snapshot in third-party/w2in.
    implementation("dev.w2in:runtime-core:0.1.0-beta.1")
    testImplementation("junit:junit:4.13.2")
    // Android provides org.json at runtime; JVM tests use the real implementation.
    testImplementation("org.json:json:20240303")
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        check(packageDir.resolve("assets/runtime-release.sha256").isFile) { "Run release-tools/Build-Apk.ps1 with the signed Runtime first." }
        check(packageDir.resolve("lib/arm64-v8a/libwingrdp.so").isFile) { "The packaged FreeRDP JNI library is missing." }
    }
}
