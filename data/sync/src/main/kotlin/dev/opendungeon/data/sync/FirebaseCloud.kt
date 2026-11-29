package dev.opendungeon.data.sync

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * The Firebase project the stories sync with, set up in code from what local.properties gave the build rather than
 * from a google-services.json, so the repository holds no project of anyone's. `null` [app] means the build has none.
 */
@Inject
@SingleIn(AppScope::class)
public class FirebaseCloud(private val context: Context) {

    public val configured: Boolean =
        listOf(BuildConfig.FIREBASE_PROJECT_ID, BuildConfig.FIREBASE_APPLICATION_ID, BuildConfig.FIREBASE_API_KEY)
            .all(String::isNotBlank)

    /** The app, set up the first time it is asked for. */
    public val app: FirebaseApp? by lazy {
        if (!configured) return@lazy null
        FirebaseApp.getApps(context).firstOrNull { it.name == NAME } ?: FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setApplicationId(BuildConfig.FIREBASE_APPLICATION_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .build(),
            NAME,
        )
    }

    private companion object {
        /** An app of its own, so nothing else in the process that sets up Firebase can meet this one. */
        const val NAME = "open-dungeon"
    }
}
