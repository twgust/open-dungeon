plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
}

// Keeping the stories in step with a copy in the player's own cloud account. The phone's storage stays the source
// of truth; the cloud holds each story as one backup-format record, so two phones meet through it.
dependencies {
    api(projects.domain.backup)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(testFixtures(projects.domain.story))
    testImplementation(testFixtures(projects.domain.ledger))
}
