plugins {
    kotlin("jvm") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}

kotlin { jvmToolchain(17) }

dependencies {
    // These classes are supplied by the desktop host, never by the plugin JAR.
    compileOnly("io.github.kajimi16.ohmyhita:desktop-api:2.0.0")
    compileOnly("org.jetbrains.compose.material:material:1.12.2")
    testImplementation("io.github.kajimi16.ohmyhita:desktop-api:2.0.0")
    testImplementation("androidx.compose.runtime:runtime:1.12.1")
    testImplementation("junit:junit:4.13.2")
}
