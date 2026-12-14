plugins {
    kotlin("jvm")
}

group = "dev.w2in"
version = "0.1.0-beta.1"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // Provided by the Android platform at runtime; supplied explicitly for JVM tests/tools.
    compileOnly("org.json:json:20240303")
    testImplementation("org.json:json:20240303")
    implementation("net.i2p.crypto:eddsa:0.3.0")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
