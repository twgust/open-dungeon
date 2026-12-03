plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
}

// The people of a story and its lore cards, as the player wrote them, and the player's edits to them.
// No Android in reach: the UI module can only call what CastBook exposes.
dependencies {
    api(projects.domain.story)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(testFixtures(projects.domain.story))
}
