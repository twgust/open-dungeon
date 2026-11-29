plugins {
    alias(libs.plugins.opendungeon.android.library)
    alias(libs.plugins.opendungeon.metro)
    alias(libs.plugins.kotlin.serialization)
}

// The backup file: its JSON format, and reading and writing it where the player chose through the system's
// document picker. Ledger ops are carried in the same JSON their rows hold, so the two formats never drift.
dependencies {
    api(projects.domain.backup)
    implementation(projects.data.ledger)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.kotlinx.coroutines.test)
}
