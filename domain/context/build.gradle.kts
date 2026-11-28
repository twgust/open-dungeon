plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
}

// The context engine: what each model call that writes the story is given. A short window of recent beats,
// and everything older carried by the ledger as dated facts, so a long story never becomes one giant prompt.
dependencies {
    api(projects.domain.story)
    api(projects.domain.ledger)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(testFixtures(projects.domain.story))
    testImplementation(testFixtures(projects.domain.ledger))
}
