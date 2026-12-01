plugins {
    alias(libs.plugins.opendungeon.jvm.library)
    alias(libs.plugins.opendungeon.metro)
}

// The library's rules, with no Android in reach: the UI module can only call what Library exposes.
dependencies {
    api(projects.domain.drafting)
    api(projects.domain.backup)
    api(projects.domain.sync)
    api(projects.domain.cover)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(testFixtures(projects.domain.story))
    testImplementation(testFixtures(projects.domain.cover))
}
