plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
}

// The story assistant: a model with tools over the story's cards, setup and beats that proposes changes, each
// shown as a diff the player approves before anything is written.
dependencies {
    api(projects.domain.ledger)
    api(projects.domain.drafting)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(testFixtures(projects.domain.story))
    testImplementation(testFixtures(projects.domain.ledger))
    testImplementation(testFixtures(projects.domain.openrouter))
}
