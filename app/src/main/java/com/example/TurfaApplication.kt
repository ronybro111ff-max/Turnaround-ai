package com.example

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp

/**
 * Ensures FirebaseApp is initialized once at process startup before any Activity or Service runs.
 * IMPORTANT: Do NOT initialize Firebase App Check here! App Check MUST be configured inside
 * MainActivity.onCreate(savedInstanceState) with the launch Intent so FIREBASE_APPCHECK_DEBUG_TOKEN
 * is extracted and persisted synchronously before any Firebase AI Logic / Firestore call.
 */
class TurfaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val app = FirebaseApp.initializeApp(this)
                if (app == null) {
                    Log.w(
                        TAG,
                        "FirebaseApp.initializeApp returned null. Verify app/google-services.json is included in the APK build."
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Safe Firebase startup initialization failed", e)
        }
    }

    private companion object {
        private const val TAG = "TurfaApplication"
    }
}
