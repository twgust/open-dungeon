import java.util.Properties

plugins {
    alias(libs.plugins.opendungeon.android.library)
    alias(libs.plugins.opendungeon.metro)
}

// Asking the system for the player's account, for a credential to sign in to the cloud with: AccountPicker, whose
// implementation asks Credential Manager for a Google ID token. A screen calls it, since the system's account picker
// needs the screen's activity. The web client ID comes from local.properties (firebase.webClientId); a build without
// it cannot ask.
val firebase = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}

android {
    buildFeatures.buildConfig = true
    defaultConfig {
        buildConfigField(
            "String",
            "GOOGLE_WEB_CLIENT_ID",
            "\"${firebase.getProperty("firebase.webClientId").orEmpty().trim()}\"",
        )
    }
}

dependencies {
    api(projects.core.model)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
}
