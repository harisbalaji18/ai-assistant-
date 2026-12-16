package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.tasks.await

private const val TAG = "AppCheckInit"

// App Check contract keys defined by the Firebase SDK and runtime harness.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val TOKEN_STORE_PREFIX = "com.google.firebase.appcheck.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

// Tracks whether this device actually received a registered debug token from the test/emulator harness.
// Standalone physical phones installing the debug APK directly will NOT have this flag and will use
// RecaptchaAppCheckProviderFactory instead of minting an unregistered random debug UUID.
private const val APPCHECK_META_PREFS = "voxa_appcheck_meta"
private const val KEY_HAS_HARNESS_DEBUG_TOKEN = "has_harness_debug_token"
private const val KEY_ACTIVE_PROVIDER = "active_provider"
private const val PROVIDER_DEBUG = "debug"
private const val PROVIDER_RECAPTCHA = "recaptcha"

@Volatile
private var installedProviderMode: String? = null

@Volatile
var lastAppCheckErrorMessage: String? = null
    private set

/**
 * Ensures the default [FirebaseApp] is initialized before any Auth, Firestore, App Check,
 * or Firebase AI Logic call runs.
 *
 * Returns `false` if this APK was compiled without Firebase configuration resources
 * (for example, a CI build missing `app/google-services.json`).
 */
fun ensureFirebaseInitialized(context: Context): Boolean {
    return try {
        val appContext = context.applicationContext ?: context
        if (FirebaseApp.getApps(appContext).isNotEmpty()) {
            return true
        }
        val initialized = FirebaseApp.initializeApp(appContext)
        if (initialized != null || FirebaseApp.getApps(appContext).isNotEmpty()) {
            return true
        }
        val resourceOptions = FirebaseOptions.fromResource(appContext)
        if (resourceOptions == null) {
            lastAppCheckErrorMessage =
                "Firebase configuration resources (google_app_id / google_api_key) are missing from this APK build."
            Log.e(TAG, lastAppCheckErrorMessage!!)
            return false
        }
        FirebaseApp.initializeApp(appContext, resourceOptions)
        FirebaseApp.getApps(appContext).isNotEmpty()
    } catch (e: Exception) {
        lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "Failed to initialize default FirebaseApp", e)
        false
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val appContext = context.applicationContext ?: context
        // 1. Ensure FirebaseApp is initialized before App Check configuration
        if (!ensureFirebaseInitialized(appContext)) {
            Log.e(TAG, "Skipping App Check setup because FirebaseApp could not be initialized.")
            return
        }
        val firebaseApp = FirebaseApp.getInstance()
        val persistenceKey = firebaseApp.persistenceKey
        val debugPrefs = appContext.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val tokenPrefs = appContext.getSharedPreferences(
            "$TOKEN_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val metaPrefs = appContext.getSharedPreferences(
            APPCHECK_META_PREFS,
            Context.MODE_PRIVATE
        )

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
            val persistedDebugSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()

            if (!debugToken.isNullOrEmpty()) {
                // 2a. Emulator / harness launch: persist registered debug token synchronously.
                // CRITICAL: Must use commit() instead of apply() so the secret is written
                // synchronously before DebugAppCheckProviderFactory reads it.
                val previousToken = persistedDebugSecret
                debugPrefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                if (metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) != PROVIDER_DEBUG || previousToken != debugToken) {
                    tokenPrefs.edit().clear().commit()
                }
                metaPrefs.edit()
                    .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, true)
                    .putString(KEY_ACTIVE_PROVIDER, PROVIDER_DEBUG)
                    .commit()

                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance(),
                    true
                )
                installedProviderMode = PROVIDER_DEBUG
                lastAppCheckErrorMessage = null
                Log.d(TAG, "DebugAppCheckProviderFactory installed with harness debug token.")
            } else if (metaPrefs.getBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false) && !persistedDebugSecret.isNullOrEmpty()) {
                // 2b. Subsequent cold launch inside emulator where harness token was already stored
                if (installedProviderMode != PROVIDER_DEBUG) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance(),
                        true
                    )
                    installedProviderMode = PROVIDER_DEBUG
                }
                Log.d(TAG, "DebugAppCheckProviderFactory installed with persisted harness token.")
            } else {
                // 2c. Standalone Android phone running the debug APK directly (no harness token):
                // Clear any stale unregistered random UUID AND any cached token from older debug builds,
                // then attest via reCAPTCHA Enterprise.
                debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
                val switchedProvider = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) != PROVIDER_RECAPTCHA
                if (switchedProvider) {
                    tokenPrefs.edit().clear().commit()
                }
                metaPrefs.edit()
                    .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
                    .putString(KEY_ACTIVE_PROVIDER, PROVIDER_RECAPTCHA)
                    .commit()

                if (installRecaptchaProvider(appContext, forceReinstall = switchedProvider)) {
                    prewarmAppCheckToken(forceRefresh = switchedProvider)
                } else {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance(),
                        true
                    )
                    installedProviderMode = PROVIDER_DEBUG
                    Log.w(TAG, "No debug token or recaptcha_site_key found; fell back to DebugAppCheckProviderFactory.")
                }
            }
        } else {
            // 3. Release: Always attest via reCAPTCHA Enterprise
            val switchedProvider = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) != PROVIDER_RECAPTCHA
            if (switchedProvider) {
                tokenPrefs.edit().clear().commit()
                metaPrefs.edit()
                    .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
                    .putString(KEY_ACTIVE_PROVIDER, PROVIDER_RECAPTCHA)
                    .commit()
            }
            if (installRecaptchaProvider(appContext, forceReinstall = switchedProvider)) {
                prewarmAppCheckToken(forceRefresh = switchedProvider)
            }
        }
    } catch (e: Exception) {
        lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

internal fun resolveRecaptchaSiteKey(context: Context): String? {
    val primaryResId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    val resId = if (primaryResId != 0) {
        primaryResId
    } else {
        context.resources.getIdentifier(
            RECAPTCHA_SITE_KEY_RES,
            "string",
            "com.example"
        )
    }
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package ${context.packageName}.")
        return null
    }
    val siteKey = context.getString(resId).trim()
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return null
    }
    return siteKey
}

private fun installRecaptchaProvider(context: Context, forceReinstall: Boolean = false): Boolean {
    val siteKey = resolveRecaptchaSiteKey(context) ?: return false
    if (forceReinstall || installedProviderMode != PROVIDER_RECAPTCHA) {
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(siteKey),
            true
        )
        installedProviderMode = PROVIDER_RECAPTCHA
        Log.d(TAG, "RecaptchaAppCheckProviderFactory installed (forceReinstall=$forceReinstall).")
    }
    return true
}

private fun prewarmAppCheckToken(forceRefresh: Boolean) {
    try {
        FirebaseAppCheck.getInstance()
            .getAppCheckToken(forceRefresh)
            .addOnSuccessListener { token ->
                lastAppCheckErrorMessage = null
                Log.d(TAG, "App Check token warmed up (expires=${token.expireTimeMillis}).")
            }
            .addOnFailureListener { e ->
                lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
                Log.w(TAG, "App Check warm-up failed (will retry on AI request): ${e.message}", e)
            }
    } catch (e: Exception) {
        lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
        Log.w(TAG, "App Check warm-up threw synchronously", e)
    }
}

/**
 * Ensures Firebase App Check has a valid, freshly attested token before or during retry of an AI call.
 * When [forceRefresh] is true on a standalone physical phone, clears any stale cached App Check token
 * from SharedPreferences and forces a fresh reCAPTCHA Enterprise attestation exchange.
 */
suspend fun ensureAppCheckTokenReady(context: Context, forceRefresh: Boolean): Result<String> {
    return try {
        val appContext = context.applicationContext ?: context
        if (!ensureFirebaseInitialized(appContext)) {
            return Result.failure(
                IllegalStateException(
                    "Firebase is not configured in this APK build (missing google-services.json resources). Reinstall the official Voxa APK or add GOOGLE_SERVICES_JSON in CI Secrets."
                )
            )
        }
        if (installedProviderMode == null) {
            configureAppCheck(appContext, null)
        }

        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
        val usingHarnessDebug = BuildConfig.DEBUG && metaPrefs.getBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)

        if (forceRefresh && !usingHarnessDebug) {
            val debugPrefs = appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            val tokenPrefs = appContext.getSharedPreferences("$TOKEN_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
            tokenPrefs.edit().clear().commit()
            installRecaptchaProvider(appContext, forceReinstall = true)
        }

        val appCheckToken = FirebaseAppCheck.getInstance().getAppCheckToken(forceRefresh).await()
        val tokenValue = appCheckToken.token
        if (tokenValue.isBlank()) {
            val emptyErr = IllegalStateException("Firebase App Check returned an empty token.")
            lastAppCheckErrorMessage = emptyErr.message
            Result.failure(emptyErr)
        } else {
            lastAppCheckErrorMessage = null
            Result.success(tokenValue)
        }
    } catch (e: Exception) {
        lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "ensureAppCheckTokenReady(forceRefresh=$forceRefresh) failed: ${e.message}", e)
        Result.failure(e)
    }
}

internal fun isAppCheckError(error: Throwable): Boolean {
    val combinedMessage = generateSequence(error) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" | ")
        .lowercase()
    return "app check" in combinedMessage ||
        "appcheck" in combinedMessage ||
        ("403" in combinedMessage && ("attestation" in combinedMessage || "token" in combinedMessage || "recaptcha" in combinedMessage))
}

internal fun buildAppCheckDiagnosticMessage(
    originalError: Throwable,
    tokenRefreshError: Throwable?
): String {
    val rootDetail = (tokenRefreshError?.localizedMessage ?: lastAppCheckErrorMessage ?: originalError.localizedMessage)
        ?.trim()
        .orEmpty()
    val lower = rootDetail.lowercase()
    return when {
        "network" in lower || "timeout" in lower || "unable to resolve host" in lower ->
            "Could not verify App Check over your network. Check your internet connection and tap Retry."
        "play services" in lower || "google play" in lower ->
            "App Check verification requires up-to-date Google Play Services on this device. ($rootDetail)"
        "app attestation failed" in lower || "403" in lower ->
            "App Check attestation was rejected by Firebase. Please install the latest official Voxa APK signed with the registered keystore, or ensure Google Play Services is updated. ($rootDetail)"
        rootDetail.isNotEmpty() ->
            "Firebase App Check verification failed: $rootDetail"
        else ->
            "Firebase App Check token verification failed. Please check your internet connection and try again."
    }
}
