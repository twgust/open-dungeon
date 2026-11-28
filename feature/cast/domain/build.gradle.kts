plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
}

// The people of a story: what is true of each, since when, who knows what, and the player's edits to it all.
// No Android in reach: the UI module can only call what CastBook exposes.
dependencies {
    api(projects.domain.ledger)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(testFixtures(projects.domain.story))
    testImplementation(testFixtures(projects.domain.ledger))
}
