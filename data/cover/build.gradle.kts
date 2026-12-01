plugins {
    alias(libs.plugins.opendungeon.android.library)
    alias(libs.plugins.opendungeon.metro)
}

// Covers on the phone as image files, painted by OpenRouter's Images API, the cover model as a preference, and covers
// in the player's Firestore next to the stories, through the same Firebase project as data:sync.
dependencies {
    api(projects.domain.cover)
    implementation(projects.core.credentials)
    implementation(projects.core.network)
    implementation(projects.data.sync)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.kotlinx.coroutines.test)
}
