import java.util.Properties

plugins {
    alias(libs.plugins.opendungeon.android.library)
    alias(libs.plugins.opendungeon.metro)
}

// The cloud the stories sync with: Firebase Auth for the player's own Google account, as core:auth's picker gives it,
// Firestore for one record per story, and the marks of what was last in step, in the app's database. The Firebase
// project comes from local.properties (firebase.projectId, firebase.applicationId, firebase.apiKey), never from the
// repository; a build without them has no cloud, and the library says sync is not set up.
val firebase = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}

fun firebaseValue(key: String): String = "\"${firebase.getProperty("firebase.$key").orEmpty().trim()}\""

android {
    buildFeatures.buildConfig = true
    defaultConfig {
        buildConfigField("String", "FIREBASE_PROJECT_ID", firebaseValue("projectId"))
        buildConfigField("String", "FIREBASE_APPLICATION_ID", firebaseValue("applicationId"))
        buildConfigField("String", "FIREBASE_API_KEY", firebaseValue("apiKey"))
    }
}

dependencies {
    api(projects.domain.sync)
    implementation(projects.core.auth)
    implementation(projects.core.database)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.kotlinx.coroutines.test)
}
