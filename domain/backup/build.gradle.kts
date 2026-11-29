plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
}

// Backing every story up to one file the player keeps, and bringing stories back from one. The file's format and
// where it lives are the data layer's: this module only says what goes in and what comes back.
dependencies {
    api(projects.domain.story)
    api(projects.domain.ledger)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(testFixtures(projects.domain.story))
    testImplementation(testFixtures(projects.domain.ledger))
}
