plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    jvmToolchain(17)
    sourceSets.getByName("main").kotlin.srcDir("../protocol/src/commonMain/kotlin")
}

application {
    mainClass.set("app.namiar.server.MainKt")
    applicationDefaultJvmArgs = listOf("-Xmx192m", "-XX:+UseSerialGC", "-XX:MaxMetaspaceSize=96m")
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.postgres)
    implementation(libs.hikari)
    implementation(libs.logback)
}
