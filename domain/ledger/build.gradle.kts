plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
    `java-test-fixtures`
}

// What is true in a story, since when, and who knows it: facts and perceptions folded from an append-only log
// of ops. Pure Kotlin, so the app and the continuity harness read the same ledger.
dependencies {
    api(projects.domain.story)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(testFixtures(projects.domain.story))
}
