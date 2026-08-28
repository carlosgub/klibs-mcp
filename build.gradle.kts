plugins {
    kotlin("jvm") version "2.4.10"
    kotlin("plugin.serialization") version "2.4.10"
    id("com.gradleup.shadow") version "9.6.1"
    application
}

group = "io.carlosgub"
version = "0.1.0"

application {
    mainClass.set("io.carlosgub.klibsmcp.MainKt")
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform("io.ktor:ktor-bom:3.5.2"))
    implementation("io.modelcontextprotocol:kotlin-sdk-server:0.15.0")
    implementation("io.ktor:ktor-client-cio")
    implementation("io.ktor:ktor-client-content-negotiation")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm")
    implementation("org.slf4j:slf4j-simple:2.0.18")
    implementation("io.github.oshai:kotlin-logging-jvm:8.0.4")
}

kotlin {
    jvmToolchain(21)
}
