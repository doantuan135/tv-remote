plugins { id("org.jetbrains.kotlin.jvm") }

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api("com.squareup.okhttp3:okhttp:5.5.1")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    // Tao chung chi cua dien thoai de ghep doi Android TV.
    implementation("com.squareup.okhttp3:okhttp-tls:5.5.1")
    testImplementation(kotlin("test"))
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
    // Test voi tivi that chi chay khi dat bien moi truong LG_HOST.
    environment("LG_HOST", System.getenv("LG_HOST") ?: "")
    environment("LG_KEY_FILE", System.getenv("LG_KEY_FILE") ?: "")
    // Test voi Android TV that hoac may ao chi chay khi dat ATV_HOST.
    environment("ATV_HOST", System.getenv("ATV_HOST") ?: "")
    environment("ATV_DIR", System.getenv("ATV_DIR") ?: "")
    outputs.upToDateWhen { false }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
}
