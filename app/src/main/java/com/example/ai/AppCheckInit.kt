package com.example.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.tasks.await

private const val TAG = "AppCheckInit"

// App Check contract keys defined by the Firebase SDK and runtime harness.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val TOKEN_STORE_PREFIX = "com.google.firebase.appcheck.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private const val APPCHECK_META_PREFS = "voxa_appcheck_meta"
private const val KEY_HAS_HARNESS_DEBUG_TOKEN = "has_harness_debug_token"
private const val KEY_USER_DEBUG_TOKEN = "user_debug_token"
private const val KEY_DEVICE_DEBUG_UUID = "device_debug_uuid"
private const val KEY_ACTIVE_PROVIDER = "active_provider"
private const val PROVIDER_DEBUG = "debug"
private const val PROVIDER_RECAPTCHA = "recaptcha"

@Volatile
private var installedProviderMode: String? = null

@Volatile
var lastAppCheckErrorMessage: String? = null
    private set

data class AppCheckStatusInfo(
    val activeProviderLabel: String,
    val isUsingDebugProvider: Boolean,
    val packageName: String,
    val projectId: String,
    val firebaseAppId: String,
    val apkSigningSha1: String,
    val apkSigningSha256: String,
    val deviceDebugToken: String,
    val hasCustomUserDebugToken: Boolean,
    val lastError: String?
)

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
            val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
            val persistedDebugSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()
            val userDebugToken = metaPrefs.getString(KEY_USER_DEBUG_TOKEN, null)?.trim()
            val storedMode = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null)

            when {
                !intentDebugToken.isNullOrEmpty() -> {
                    // 2a. Emulator / harness launch: persist registered debug token synchronously.
                    // CRITICAL: Must use commit() instead of apply() so the secret is written
                    // synchronously before DebugAppCheckProviderFactory reads it.
                    debugPrefs.edit()
                        .putString(DEBUG_SECRET_KEY, intentDebugToken)
                        .commit()
                    if (storedMode != PROVIDER_DEBUG || persistedDebugSecret != intentDebugToken) {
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
                }

                metaPrefs.getBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false) && !persistedDebugSecret.isNullOrEmpty() -> {
                    // 2b. Subsequent cold launch inside emulator where harness token was already stored
                    if (installedProviderMode != PROVIDER_DEBUG) {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance(),
                            true
                        )
                        installedProviderMode = PROVIDER_DEBUG
                    }
                    Log.d(TAG, "DebugAppCheckProviderFactory installed with persisted harness token.")
                }

                storedMode == PROVIDER_RECAPTCHA && userDebugToken.isNullOrEmpty() -> {
                    // 2c. User explicitly switched to reCAPTCHA Enterprise in diagnostics
                    if (installRecaptchaProvider(appContext, forceReinstall = false)) {
                        prewarmAppCheckToken(forceRefresh = false)
                    } else {
                        installDefaultDebugProvider(appContext, debugPrefs, tokenPrefs, metaPrefs)
                    }
                }

                !userDebugToken.isNullOrEmpty() -> {
                    // 2d. User-entered Firebase Console App Check debug token
                    val switchedOrChanged = storedMode != PROVIDER_DEBUG || persistedDebugSecret != userDebugToken
                    debugPrefs.edit()
                        .putString(DEBUG_SECRET_KEY, userDebugToken)
                        .commit()
                    if (switchedOrChanged) {
                        tokenPrefs.edit().clear().commit()
                    }
                    metaPrefs.edit()
                        .putString(KEY_ACTIVE_PROVIDER, PROVIDER_DEBUG)
                        .commit()

                    if (switchedOrChanged || installedProviderMode != PROVIDER_DEBUG) {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance(),
                            true
                        )
                        installedProviderMode = PROVIDER_DEBUG
                    }
                    prewarmAppCheckToken(forceRefresh = switchedOrChanged)
                    Log.d(TAG, "DebugAppCheckProviderFactory installed with user-configured debug token.")
                }

                else -> {
                    // 2e. Default debug build on device/emulator: install DebugAppCheckProviderFactory
                    // with a single deterministic persistent UUID synced across DebugAppCheckProvider and UI.
                    installDefaultDebugProvider(appContext, debugPrefs, tokenPrefs, metaPrefs)
                }
            }
        } else {
            // 3. Release: Always attest via reCAPTCHA Enterprise (never install debug provider in release)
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

private fun installDefaultDebugProvider(
    appContext: Context,
    debugPrefs: android.content.SharedPreferences,
    tokenPrefs: android.content.SharedPreferences,
    metaPrefs: android.content.SharedPreferences
) {
    val existingSdkSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()
    val existingMetaUuid = metaPrefs.getString(KEY_DEVICE_DEBUG_UUID, null)?.trim()
    val deviceSecret = existingSdkSecret?.takeIf { it.isNotEmpty() }
        ?: existingMetaUuid?.takeIf { it.isNotEmpty() }
        ?: UUID.randomUUID().toString()

    val needsSecretWrite = existingSdkSecret != deviceSecret
    if (needsSecretWrite) {
        debugPrefs.edit().putString(DEBUG_SECRET_KEY, deviceSecret).commit()
    }
    if (existingMetaUuid != deviceSecret || metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) != PROVIDER_DEBUG) {
        if (metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) != PROVIDER_DEBUG) {
            tokenPrefs.edit().clear().commit()
        }
        metaPrefs.edit()
            .putString(KEY_DEVICE_DEBUG_UUID, deviceSecret)
            .putString(KEY_ACTIVE_PROVIDER, PROVIDER_DEBUG)
            .commit()
    }

    if (installedProviderMode != PROVIDER_DEBUG) {
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance(),
            true
        )
        installedProviderMode = PROVIDER_DEBUG
    }
    Log.d(
        TAG,
        "DebugAppCheckProviderFactory installed. Enter this debug secret into Firebase Console App Check allowlist: $deviceSecret"
    )
    prewarmAppCheckToken(forceRefresh = false)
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

fun getOrCreateDeviceDebugToken(context: Context): String {
    val appContext = context.applicationContext ?: context
    val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
    val savedUserToken = metaPrefs.getString(KEY_USER_DEBUG_TOKEN, null)?.trim()
    if (!savedUserToken.isNullOrEmpty()) return savedUserToken

    if (ensureFirebaseInitialized(appContext)) {
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val debugPrefs = appContext.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val sdkSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()
        if (!sdkSecret.isNullOrEmpty()) {
            if (metaPrefs.getString(KEY_DEVICE_DEBUG_UUID, null) != sdkSecret) {
                metaPrefs.edit().putString(KEY_DEVICE_DEBUG_UUID, sdkSecret).commit()
            }
            return sdkSecret
        }
    }

    val existingUuid = metaPrefs.getString(KEY_DEVICE_DEBUG_UUID, null)?.trim()
    if (!existingUuid.isNullOrEmpty()) return existingUuid

    val generated = UUID.randomUUID().toString()
    metaPrefs.edit().putString(KEY_DEVICE_DEBUG_UUID, generated).commit()
    if (ensureFirebaseInitialized(appContext)) {
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            .edit()
            .putString(DEBUG_SECRET_KEY, generated)
            .commit()
    }
    return generated
}

fun getAppCheckStatusInfo(context: Context): AppCheckStatusInfo {
    val appContext = context.applicationContext ?: context
    val initialized = ensureFirebaseInitialized(appContext)
    val options = if (initialized) FirebaseApp.getInstance().options else null
    val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
    val activeMode = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) ?: installedProviderMode ?: PROVIDER_DEBUG
    val hasCustomUser = !metaPrefs.getString(KEY_USER_DEBUG_TOKEN, null).isNullOrBlank()
    val hasHarness = metaPrefs.getBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
    val isDebug = BuildConfig.DEBUG && (activeMode == PROVIDER_DEBUG || hasCustomUser || hasHarness)
    val (sha1, sha256) = readAppSigningFingerprints(appContext)

    return AppCheckStatusInfo(
        activeProviderLabel = if (isDebug) "DebugAppCheckProviderFactory" else "reCAPTCHA Enterprise",
        isUsingDebugProvider = isDebug,
        packageName = appContext.packageName,
        projectId = options?.projectId ?: "Unavailable",
        firebaseAppId = options?.applicationId ?: "Unavailable",
        apkSigningSha1 = sha1,
        apkSigningSha256 = sha256,
        deviceDebugToken = getOrCreateDeviceDebugToken(appContext),
        hasCustomUserDebugToken = hasCustomUser,
        lastError = lastAppCheckErrorMessage
    )
}

suspend fun applyCustomAppCheckDebugToken(context: Context, rawToken: String): Result<String> {
    return try {
        val cleaned = rawToken.trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a valid App Check debug token UUID."))
        }
        if (!BuildConfig.DEBUG) {
            return Result.failure(IllegalStateException("Debug tokens are only supported in debug APK builds."))
        }
        val appContext = context.applicationContext ?: context
        if (!ensureFirebaseInitialized(appContext)) {
            return Result.failure(IllegalStateException("Firebase is not initialized in this APK build."))
        }

        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val debugPrefs = appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        val tokenPrefs = appContext.getSharedPreferences("$TOKEN_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)

        debugPrefs.edit().putString(DEBUG_SECRET_KEY, cleaned).commit()
        tokenPrefs.edit().clear().commit()
        metaPrefs.edit()
            .putString(KEY_USER_DEBUG_TOKEN, cleaned)
            .putString(KEY_DEVICE_DEBUG_UUID, cleaned)
            .putString(KEY_ACTIVE_PROVIDER, PROVIDER_DEBUG)
            .commit()

        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance(),
            true
        )
        installedProviderMode = PROVIDER_DEBUG

        val token = FirebaseAppCheck.getInstance().getAppCheckToken(true).await()
        if (token.token.isBlank()) {
            val err = IllegalStateException("Firebase App Check returned an empty token.")
            lastAppCheckErrorMessage = err.message
            Result.failure(err)
        } else {
            lastAppCheckErrorMessage = null
            Log.d(TAG, "Custom App Check debug token verified successfully.")
            Result.success(token.token)
        }
    } catch (e: Exception) {
        lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "applyCustomAppCheckDebugToken failed", e)
        val msg = lastAppCheckErrorMessage.orEmpty()
        val helpful = if ("403" in msg || "attestation" in msg.lowercase()) {
            "Token not yet allowed by Firebase. In Firebase Console go to Security → App Check → Apps → com.aistudio.voxaassistant.qwkzmp → ⋮ → Manage debug tokens → Add debug token, paste this UUID and Save, then tap Verify & Activate."
        } else {
            msg.ifBlank { "Debug token verification failed." }
        }
        Result.failure(IllegalStateException(helpful, e))
    }
}

suspend fun switchToRecaptchaAppCheck(context: Context): Result<String> {
    return try {
        val appContext = context.applicationContext ?: context
        if (!ensureFirebaseInitialized(appContext)) {
            return Result.failure(IllegalStateException("Firebase is not initialized in this APK build."))
        }
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val debugPrefs = appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        val tokenPrefs = appContext.getSharedPreferences("$TOKEN_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)

        debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
        tokenPrefs.edit().clear().commit()
        metaPrefs.edit()
            .remove(KEY_USER_DEBUG_TOKEN)
            .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
            .putString(KEY_ACTIVE_PROVIDER, PROVIDER_RECAPTCHA)
            .commit()

        if (!installRecaptchaProvider(appContext, forceReinstall = true)) {
            return Result.failure(IllegalStateException("reCAPTCHA Enterprise site key is missing from this APK build."))
        }

        val token = FirebaseAppCheck.getInstance().getAppCheckToken(true).await()
        if (token.token.isBlank()) {
            val err = IllegalStateException("reCAPTCHA returned an empty App Check token.")
            lastAppCheckErrorMessage = err.message
            Result.failure(err)
        } else {
            lastAppCheckErrorMessage = null
            Result.success(token.token)
        }
    } catch (e: Exception) {
        lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "switchToRecaptchaAppCheck failed", e)
        Result.failure(e)
    }
}

/**
 * Ensures Firebase App Check has a valid, freshly attested token before or during retry of an AI call.
 * When [forceRefresh] is true, clears cached App Check tokens and forces a fresh attestation exchange
 * using whichever provider is currently active (DebugAppCheckProviderFactory or reCAPTCHA Enterprise).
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
        val debugPrefs = appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        val tokenPrefs = appContext.getSharedPreferences("$TOKEN_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)

        val activeMode = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) ?: PROVIDER_DEBUG
        val usingRecaptcha = !BuildConfig.DEBUG || activeMode == PROVIDER_RECAPTCHA

        if (forceRefresh) {
            tokenPrefs.edit().clear().commit()
            if (usingRecaptcha) {
                debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
                installRecaptchaProvider(appContext, forceReinstall = true)
            } else {
                val activeSecret = getOrCreateDeviceDebugToken(appContext)
                debugPrefs.edit().putString(DEBUG_SECRET_KEY, activeSecret).commit()
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance(),
                    true
                )
                installedProviderMode = PROVIDER_DEBUG
            }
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

@Suppress("DEPRECATION")
private fun readAppSigningFingerprints(context: Context): Pair<String, String> {
    return try {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners ?: info.signingInfo?.signingCertificateHistory
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return "Unavailable" to "Unavailable"
        fun digestHex(alg: String): String =
            MessageDigest.getInstance(alg).digest(certBytes).joinToString(":") { "%02X".format(it) }
        digestHex("SHA-1") to digestHex("SHA-256")
    } catch (_: Exception) {
        "Unavailable" to "Unavailable"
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
            if (BuildConfig.DEBUG) {
                "Debug App Check token isn't registered in Firebase Console yet (HTTP 403). Tap \"Fix App Check\" to copy this device's UUID token, add it under Security → App Check → Apps → com.aistudio.voxaassistant.qwkzmp → Manage debug tokens, then tap Verify & Activate."
            } else {
                "App Check attestation was rejected by Firebase. Please install the official Voxa APK signed with the registered keystore, or ensure Google Play Services is updated. ($rootDetail)"
            }
        rootDetail.isNotEmpty() ->
            "Firebase App Check verification failed: $rootDetail"
        else ->
            "Firebase App Check token verification failed. Please check your internet connection and try again."
    }
}
