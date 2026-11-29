plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    application
}

// A developer tool, never shipped: the weekly schema-drift job runs it against OpenRouter's live catalog, through the
// app's own DTOs, and fails when the catalog no longer reads the way the app reads it. See README.md in this module.
application {
    mainClass = "dev.opendungeon.tools.drift.MainKt"
    applicationName = "drift"
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.network)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    // Ktor's OkHttp engine logs through SLF4J; without a binding it warns on every run, and the check has nothing to log.
    runtimeOnly(libs.slf4j.nop)
}
