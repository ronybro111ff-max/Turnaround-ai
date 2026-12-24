package com.example

import android.app.Application
import android.util.Log
import com.example.core.configureAppCheck
import com.google.firebase.FirebaseApp

/**
 * Ensures FirebaseApp (and App Check fallback) is initialized once at process startup,
 * before any Activity, Service, or BroadcastReceiver accesses Firebase.
 */
class TurfaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            val existing = FirebaseApp.getApps(this)
            if (existing.isEmpty()) {
                val app = FirebaseApp.initializeApp(this)
                if (app == null) {
                    Log.w(
                        TAG,
                        "FirebaseApp.initializeApp returned null. Verify app/google-services.json is included in the APK build."
                    )
                }
            }
            if (FirebaseApp.getApps(this).isNotEmpty()) {
                configureAppCheck(this, null)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Safe Firebase startup initialization failed", e)
        }
    }

    private companion object {
        private const val TAG = "TurfaApplication"
    }
}
