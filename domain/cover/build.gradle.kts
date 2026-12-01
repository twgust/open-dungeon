plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
    `java-test-fixtures`
}

// Each story's cover: painted once from what the story is, kept on the phone, and kept in step with the player's
// cloud account. Which model paints, how a painting is asked for and where covers live are the data layer's.
dependencies {
    api(projects.domain.story)
    api(projects.domain.sync)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(testFixtures(projects.domain.story))
}
