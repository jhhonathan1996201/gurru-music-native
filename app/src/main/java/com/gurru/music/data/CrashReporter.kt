package com.gurru.music.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.gurru.music.BuildConfig

/* Reportador seguro hacia Firebase Crashlytics.
   Si la app corre sin google-services.json (o en tests unitarios / Robolectric),
   ninguna llamada falla ni lanza excepciones. */
object CrashReporter {

    @Volatile
    private var appContext: Context? = null

    private fun instanceOrNull(): FirebaseCrashlytics? {
        val ctx = appContext ?: return null
        return runCatching {
            if (FirebaseApp.getApps(ctx).isNotEmpty()) {
                FirebaseCrashlytics.getInstance()
            } else {
                null
            }
        }.getOrNull()
    }

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        instanceOrNull()?.let { crashlytics ->
            runCatching {
                crashlytics.setCrashlyticsCollectionEnabled(true)
                crashlytics.setCustomKey("app_version", BuildConfig.VERSION_NAME)
                crashlytics.setCustomKey("version_code", BuildConfig.VERSION_CODE)
            }
        }
    }

    fun setUserId(uid: String?) {
        instanceOrNull()?.let { crashlytics ->
            runCatching { crashlytics.setUserId(uid.orEmpty()) }
        }
    }

    fun log(message: String) {
        if (message.isBlank()) return
        instanceOrNull()?.let { crashlytics ->
            runCatching { crashlytics.log(message) }
        }
    }

    fun recordNonFatal(throwable: Throwable, tag: String = "") {
        instanceOrNull()?.let { crashlytics ->
            runCatching {
                if (tag.isNotBlank()) {
                    crashlytics.log("non_fatal_tag=$tag")
                }
                crashlytics.recordException(throwable)
            }
        }
    }
}
