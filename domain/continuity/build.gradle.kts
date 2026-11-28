plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
    alias(libs.plugins.kotlin.serialization)
}

// Keeping a story's ledger as it is played: a model reads each beat once it is written and says what it
// changed, and the ledger log follows the story's beats as they are written, rewritten and taken back.
dependencies {
    api(projects.domain.ledger)
    api(projects.domain.drafting)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(testFixtures(projects.domain.story))
    testImplementation(testFixtures(projects.domain.ledger))
    testImplementation(testFixtures(projects.domain.openrouter))
}
