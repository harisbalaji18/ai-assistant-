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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
private const val KEY_COOLDOWN_UNTIL_MS = "cooldown_until_ms"
private const val KEY_LAST_ERROR_MSG = "last_error_msg"
private const val KEY_LAST_ROOT_ERROR_MSG = "last_root_error_msg"
private const val KEY_APP_CHECK_SCHEMA_VERSION = "app_check_schema_version"
private const val CURRENT_SCHEMA_VERSION = 4

private const val PROVIDER_DEBUG = "debug"
private const val PROVIDER_RECAPTCHA = "recaptcha"

private const val RATE_LIMIT_COOLDOWN_MS = 60_000L
private const val FAILURE_COOLDOWN_MS = 15_000L

private val tokenFetchMutex = Mutex()

@Volatile
private var installedProviderMode: String? = null

@Volatile
private var inMemoryCooldownUntilMs: Long = 0L

@Volatile
var lastAppCheckErrorMessage: String? = null
    private set

@Volatile
var lastAppCheckRootErrorMessage: String? = null
    private set

class AppCheckBackoffException(
    val remainingSeconds: Int,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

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
    val lastError: String?,
    val lastRootError: String? = null,
    val cooldownRemainingSeconds: Int = 0
) {
    val isRateLimited: Boolean
        get() = cooldownRemainingSeconds > 0
}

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

        // One-time cleanup when upgrading from older builds so stale backoff timers or
        // auto-generated debug secrets never linger across updates.
        val savedSchema = metaPrefs.getInt(KEY_APP_CHECK_SCHEMA_VERSION, 0)
        if (savedSchema < CURRENT_SCHEMA_VERSION) {
            clearAppCheckCooldown(appContext)
            tokenPrefs.edit().clear().commit()
            metaPrefs.edit().putInt(KEY_APP_CHECK_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION).commit()
        } else {
            val storedError = metaPrefs.getString(KEY_LAST_ERROR_MSG, null)
            if (!storedError.isNullOrBlank() && lastAppCheckErrorMessage.isNullOrBlank()) {
                lastAppCheckErrorMessage = storedError
            }
            val storedRootError = metaPrefs.getString(KEY_LAST_ROOT_ERROR_MSG, null)
            if (!storedRootError.isNullOrBlank() && lastAppCheckRootErrorMessage.isNullOrBlank()) {
                lastAppCheckRootErrorMessage = storedRootError
            }
            val storedCooldown = metaPrefs.getLong(KEY_COOLDOWN_UNTIL_MS, 0L)
            if (storedCooldown > inMemoryCooldownUntilMs) {
                inMemoryCooldownUntilMs = storedCooldown
            }
        }

        if (BuildConfig.DEBUG) {
            val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
            val persistedDebugSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()
            val userDebugToken = metaPrefs.getString(KEY_USER_DEBUG_TOKEN, null)?.trim()
            val hasHarnessToken = metaPrefs.getBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
            val storedMode = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null)

            when {
                !intentDebugToken.isNullOrEmpty() -> {
                    // 2a. Emulator / harness launch: persist registered debug token synchronously.
                    // CRITICAL: Must use commit() instead of apply() so the secret is written
                    // synchronously before DebugAppCheckProviderFactory reads it.
                    val tokenChanged = storedMode != PROVIDER_DEBUG || persistedDebugSecret != intentDebugToken
                    debugPrefs.edit()
                        .putString(DEBUG_SECRET_KEY, intentDebugToken)
                        .commit()
                    if (tokenChanged) {
                        tokenPrefs.edit().clear().commit()
                        clearAppCheckCooldown(appContext)
                    }
                    metaPrefs.edit()
                        .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, true)
                        .putString(KEY_ACTIVE_PROVIDER, PROVIDER_DEBUG)
                        .commit()

                    // Disable SDK background auto-refresh loop to prevent silent retry storms.
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance(),
                        false
                    )
                    installedProviderMode = PROVIDER_DEBUG
                    lastAppCheckErrorMessage = null
                    Log.d(TAG, "DebugAppCheckProviderFactory installed with harness debug token.")
                }

                hasHarnessToken && !persistedDebugSecret.isNullOrEmpty() -> {
                    // 2b. Subsequent cold launch inside emulator where harness token was already stored
                    if (installedProviderMode != PROVIDER_DEBUG) {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance(),
                            false
                        )
                        installedProviderMode = PROVIDER_DEBUG
                    }
                    Log.d(TAG, "DebugAppCheckProviderFactory installed with persisted harness token.")
                }

                !userDebugToken.isNullOrEmpty() -> {
                    // 2c. User explicitly entered and saved a custom Firebase Console debug token
                    val switchedOrChanged = storedMode != PROVIDER_DEBUG || persistedDebugSecret != userDebugToken
                    debugPrefs.edit()
                        .putString(DEBUG_SECRET_KEY, userDebugToken)
                        .commit()
                    if (switchedOrChanged) {
                        tokenPrefs.edit().clear().commit()
                        clearAppCheckCooldown(appContext)
                    }
                    metaPrefs.edit()
                        .putString(KEY_ACTIVE_PROVIDER, PROVIDER_DEBUG)
                        .commit()

                    if (switchedOrChanged || installedProviderMode != PROVIDER_DEBUG) {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance(),
                            false
                        )
                        installedProviderMode = PROVIDER_DEBUG
                    }
                    Log.d(TAG, "DebugAppCheckProviderFactory installed with user-configured debug token.")
                }

                else -> {
                    // 2d. Default on physical phones: use reCAPTCHA Enterprise so uninstalling or
                    // clearing app data never generates a fresh unregistered debug UUID.
                    val migratedFromAutoDebug = storedMode != PROVIDER_RECAPTCHA
                    if (migratedFromAutoDebug) {
                        debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
                        tokenPrefs.edit().clear().commit()
                        metaPrefs.edit()
                            .remove(KEY_DEVICE_DEBUG_UUID)
                            .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
                            .putString(KEY_ACTIVE_PROVIDER, PROVIDER_RECAPTCHA)
                            .commit()
                        clearAppCheckCooldown(appContext)
                    }
                    if (!installRecaptchaProvider(appContext, forceReinstall = migratedFromAutoDebug)) {
                        Log.w(TAG, "reCAPTCHA site key missing; falling back to DebugAppCheckProviderFactory.")
                        installFallbackDebugProvider(debugPrefs, tokenPrefs, metaPrefs)
                    }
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
                clearAppCheckCooldown(appContext)
            }
            installRecaptchaProvider(appContext, forceReinstall = switchedProvider)
        }
    } catch (e: Exception) {
        lastAppCheckErrorMessage = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

private fun installFallbackDebugProvider(
    debugPrefs: android.content.SharedPreferences,
    tokenPrefs: android.content.SharedPreferences,
    metaPrefs: android.content.SharedPreferences
) {
    val existingSdkSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()
    val existingMetaUuid = metaPrefs.getString(KEY_DEVICE_DEBUG_UUID, null)?.trim()
    val deviceSecret = existingSdkSecret?.takeIf { it.isNotEmpty() }
        ?: existingMetaUuid?.takeIf { it.isNotEmpty() }
        ?: UUID.randomUUID().toString()

    if (existingSdkSecret != deviceSecret) {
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
            false
        )
        installedProviderMode = PROVIDER_DEBUG
    }
    Log.d(TAG, "Fallback DebugAppCheckProviderFactory installed. Debug secret: $deviceSecret")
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
        // Explicit isTokenAutoRefreshEnabled = false prevents TokenRefreshManager from firing
        // runaway background retries that trigger "Too many attempts." lockouts.
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(siteKey),
            false
        )
        installedProviderMode = PROVIDER_RECAPTCHA
        Log.d(TAG, "RecaptchaAppCheckProviderFactory installed (forceReinstall=$forceReinstall, autoRefresh=false).")
    }
    return true
}

internal fun getAppCheckCooldownRemainingMs(context: Context): Long {
    val appContext = context.applicationContext ?: context
    val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
    val persistedUntil = metaPrefs.getLong(KEY_COOLDOWN_UNTIL_MS, 0L)
    val effectiveUntil = maxOf(inMemoryCooldownUntilMs, persistedUntil)
    return (effectiveUntil - System.currentTimeMillis()).coerceAtLeast(0L)
}

internal fun isTransientNetworkError(error: Throwable): Boolean {
    val combined = generateSequence(error) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" | ")
        .lowercase()
    return "unable to resolve host" in combined ||
        "unknownhostexception" in combined ||
        "failed to connect" in combined ||
        "socket timeout" in combined ||
        "sockettimeoutexception" in combined ||
        "network is unreachable" in combined ||
        "no address associated" in combined
}

internal fun recordAppCheckFailure(context: Context, error: Throwable) {
    val appContext = context.applicationContext ?: context
    val detail = (error.localizedMessage ?: error.message ?: error.javaClass.simpleName).trim()
    val isLocalRateLimit = isAppCheckRateLimitError(error)
    val isNetworkDrop = !isLocalRateLimit && isTransientNetworkError(error)
    lastAppCheckErrorMessage = detail
    if (isNetworkDrop) {
        // Don't lock out App Check for transient offline/DNS blips.
        Log.w(TAG, "Skipping App Check cooldown for transient network error: $detail")
        return
    }
    val cooldownMs = if (isLocalRateLimit) {
        RATE_LIMIT_COOLDOWN_MS
    } else {
        // Preserve the real underlying HTTP / reCAPTCHA error so Firebase's local
        // RetryManager "Too many attempts." error never masks what actually failed.
        lastAppCheckRootErrorMessage = detail
        FAILURE_COOLDOWN_MS
    }
    val untilMs = System.currentTimeMillis() + cooldownMs
    inMemoryCooldownUntilMs = maxOf(inMemoryCooldownUntilMs, untilMs)
    val editor = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putLong(KEY_COOLDOWN_UNTIL_MS, inMemoryCooldownUntilMs)
        .putString(KEY_LAST_ERROR_MSG, detail)
    if (!isLocalRateLimit) {
        editor.putString(KEY_LAST_ROOT_ERROR_MSG, detail)
    }
    editor.commit()
    Log.w(TAG, "App Check cooldown active for ${cooldownMs / 1000}s after failure (isRateLimit=$isLocalRateLimit): $detail")
}

internal fun clearAppCheckCooldown(context: Context) {
    val appContext = context.applicationContext ?: context
    inMemoryCooldownUntilMs = 0L
    lastAppCheckErrorMessage = null
    lastAppCheckRootErrorMessage = null
    appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
        .edit()
        .remove(KEY_COOLDOWN_UNTIL_MS)
        .remove(KEY_LAST_ERROR_MSG)
        .remove(KEY_LAST_ROOT_ERROR_MSG)
        .commit()
}

internal fun resetAppCheckStateForTests() {
    installedProviderMode = null
    inMemoryCooldownUntilMs = 0L
    lastAppCheckErrorMessage = null
    lastAppCheckRootErrorMessage = null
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
    return generated
}

fun getAppCheckStatusInfo(context: Context): AppCheckStatusInfo {
    val appContext = context.applicationContext ?: context
    val initialized = ensureFirebaseInitialized(appContext)
    val options = if (initialized) FirebaseApp.getInstance().options else null
    val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
    val activeMode = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null) ?: installedProviderMode ?: PROVIDER_RECAPTCHA
    val hasCustomUser = !metaPrefs.getString(KEY_USER_DEBUG_TOKEN, null).isNullOrBlank()
    val hasHarness = metaPrefs.getBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
    val isDebug = BuildConfig.DEBUG && (activeMode == PROVIDER_DEBUG || hasCustomUser || hasHarness)
    val (sha1, sha256) = readAppSigningFingerprints(appContext)
    val remainingMs = getAppCheckCooldownRemainingMs(appContext)
    val remainingSeconds = if (remainingMs > 0L) ((remainingMs + 999L) / 1000L).toInt() else 0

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
        lastError = lastAppCheckErrorMessage,
        lastRootError = lastAppCheckRootErrorMessage,
        cooldownRemainingSeconds = remainingSeconds
    )
}

suspend fun applyCustomAppCheckDebugToken(context: Context, rawToken: String): Result<String> {
    return tokenFetchMutex.withLock {
        try {
            val cleaned = rawToken.trim()
            if (cleaned.isEmpty()) {
                return@withLock Result.failure(IllegalArgumentException("Enter a valid App Check debug token UUID."))
            }
            if (!BuildConfig.DEBUG) {
                return@withLock Result.failure(IllegalStateException("Debug tokens are only supported in debug APK builds."))
            }
            val appContext = context.applicationContext ?: context
            if (!ensureFirebaseInitialized(appContext)) {
                return@withLock Result.failure(IllegalStateException("Firebase is not initialized in this APK build."))
            }

            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val debugPrefs = appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            val tokenPrefs = appContext.getSharedPreferences("$TOKEN_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)

            val previousToken = metaPrefs.getString(KEY_USER_DEBUG_TOKEN, null)?.trim()
            val previousMode = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null)
            val tokenOrProviderChanged = previousMode != PROVIDER_DEBUG || previousToken != cleaned

            // Prevent hammering the same failing token while Firebase is rate-limiting it.
            val cooldownMs = getAppCheckCooldownRemainingMs(appContext)
            if (!tokenOrProviderChanged && cooldownMs > 0L) {
                val secs = ((cooldownMs + 999L) / 1000L).toInt()
                return@withLock Result.failure(
                    AppCheckBackoffException(
                        remainingSeconds = secs,
                        message = "Firebase App Check is cooling down after too many attempts. Wait ${secs}s or switch to reCAPTCHA Enterprise."
                    )
                )
            }

            debugPrefs.edit().putString(DEBUG_SECRET_KEY, cleaned).commit()
            if (tokenOrProviderChanged) {
                tokenPrefs.edit().clear().commit()
                clearAppCheckCooldown(appContext)
            }
            metaPrefs.edit()
                .putString(KEY_USER_DEBUG_TOKEN, cleaned)
                .putString(KEY_DEVICE_DEBUG_UUID, cleaned)
                .putString(KEY_ACTIVE_PROVIDER, PROVIDER_DEBUG)
                .putInt(KEY_APP_CHECK_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
                .commit()

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance(),
                false
            )
            installedProviderMode = PROVIDER_DEBUG

            val token = FirebaseAppCheck.getInstance().getAppCheckToken(tokenOrProviderChanged).await()
            if (token.token.isBlank()) {
                val err = IllegalStateException("Firebase App Check returned an empty token.")
                recordAppCheckFailure(appContext, err)
                Result.failure(err)
            } else {
                clearAppCheckCooldown(appContext)
                Log.d(TAG, "Custom App Check debug token verified successfully.")
                Result.success(token.token)
            }
        } catch (e: Exception) {
            recordAppCheckFailure(context, e)
            Log.e(TAG, "applyCustomAppCheckDebugToken failed", e)
            val msg = lastAppCheckErrorMessage.orEmpty()
            val lower = msg.lowercase()
            val rootHint = lastAppCheckRootErrorMessage?.takeIf { it.isNotBlank() }
                ?.let { " Real cause: $it." }.orEmpty()
            val helpful = when {
                isAppCheckRateLimitError(e) ->
                    "Firebase locked out App Check locally (Too many attempts).$rootHint Force-stop Voxa to reset Firebase's retry timer, register this UUID in Firebase Console first, or switch to reCAPTCHA Enterprise."
                "403" in lower || "attestation" in lower ->
                    "Token not yet allowed by Firebase. In Firebase Console go to Security → App Check → Apps → com.aistudio.voxaassistant.qwkzmp → ⋮ → Manage debug tokens → Add debug token, paste this UUID and Save, then tap Verify Debug Token."
                else ->
                    msg.ifBlank { "Debug token verification failed." }
            }
            Result.failure(IllegalStateException(helpful, e))
        }
    }
}

suspend fun switchToRecaptchaAppCheck(context: Context): Result<String> {
    return tokenFetchMutex.withLock {
        try {
            val appContext = context.applicationContext ?: context
            if (!ensureFirebaseInitialized(appContext)) {
                return@withLock Result.failure(IllegalStateException("Firebase is not initialized in this APK build."))
            }
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val debugPrefs = appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            val tokenPrefs = appContext.getSharedPreferences("$TOKEN_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)

            val previousMode = metaPrefs.getString(KEY_ACTIVE_PROVIDER, null)
            val switchingFromOtherProvider = previousMode != PROVIDER_RECAPTCHA

            if (!switchingFromOtherProvider) {
                val cooldownMs = getAppCheckCooldownRemainingMs(appContext)
                if (cooldownMs > 0L) {
                    val secs = ((cooldownMs + 999L) / 1000L).toInt()
                    return@withLock Result.failure(
                        AppCheckBackoffException(
                            remainingSeconds = secs,
                            message = "reCAPTCHA App Check is cooling down. Wait ${secs}s before verifying again."
                        )
                    )
                }
            }

            debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
            if (switchingFromOtherProvider) {
                tokenPrefs.edit().clear().commit()
                clearAppCheckCooldown(appContext)
            }
            metaPrefs.edit()
                .remove(KEY_USER_DEBUG_TOKEN)
                .remove(KEY_DEVICE_DEBUG_UUID)
                .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false)
                .putString(KEY_ACTIVE_PROVIDER, PROVIDER_RECAPTCHA)
                .putInt(KEY_APP_CHECK_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
                .commit()

            if (!installRecaptchaProvider(appContext, forceReinstall = true)) {
                return@withLock Result.failure(
                    IllegalStateException("reCAPTCHA Enterprise site key is missing from this APK build.")
                )
            }

            val token = FirebaseAppCheck.getInstance().getAppCheckToken(false).await()
            if (token.token.isBlank()) {
                val err = IllegalStateException("reCAPTCHA returned an empty App Check token.")
                recordAppCheckFailure(appContext, err)
                Result.failure(err)
            } else {
                clearAppCheckCooldown(appContext)
                Result.success(token.token)
            }
        } catch (e: Exception) {
            recordAppCheckFailure(context, e)
            Log.e(TAG, "switchToRecaptchaAppCheck failed", e)
            val rawDetail = e.localizedMessage ?: e.javaClass.simpleName
            val rootHint = lastAppCheckRootErrorMessage?.takeIf { it.isNotBlank() }
                ?.let { " Real cause: $it." }.orEmpty()
            val msg = if (isAppCheckRateLimitError(e)) {
                "Firebase locked out App Check locally (Too many attempts).$rootHint Force-stop Voxa to reset Firebase's in-memory retry timer, then try again."
            } else {
                rawDetail
            }
            Result.failure(IllegalStateException(msg, e))
        }
    }
}

/**
 * Ensures Firebase App Check has a valid token before or during a single recovery attempt.
 * Serialized with [tokenFetchMutex] and gated by a client-side cooldown so repeated failures
 * never hammer Firebase into a "Too many attempts." backoff lockout.
 */
suspend fun ensureAppCheckTokenReady(context: Context, forceRefresh: Boolean): Result<String> {
    return tokenFetchMutex.withLock {
        try {
            val appContext = context.applicationContext ?: context
            if (!ensureFirebaseInitialized(appContext)) {
                return@withLock Result.failure(
                    IllegalStateException(
                        "Firebase is not configured in this APK build (missing google-services.json resources). Reinstall the official Voxa APK or add GOOGLE_SERVICES_JSON in CI Secrets."
                    )
                )
            }
            if (installedProviderMode == null) {
                configureAppCheck(appContext, null)
            }

            val cooldownMs = getAppCheckCooldownRemainingMs(appContext)
            if (cooldownMs > 0L) {
                val secs = ((cooldownMs + 999L) / 1000L).toInt()
                return@withLock Result.failure(
                    AppCheckBackoffException(
                        remainingSeconds = secs,
                        message = "Too many attempts. Waiting ${secs}s before retrying App Check."
                    )
                )
            }

            val appCheckToken = FirebaseAppCheck.getInstance().getAppCheckToken(forceRefresh).await()
            val tokenValue = appCheckToken.token
            if (tokenValue.isBlank()) {
                val emptyErr = IllegalStateException("Firebase App Check returned an empty token.")
                recordAppCheckFailure(appContext, emptyErr)
                Result.failure(emptyErr)
            } else {
                clearAppCheckCooldown(appContext)
                Result.success(tokenValue)
            }
        } catch (e: Exception) {
            recordAppCheckFailure(context, e)
            Log.e(TAG, "ensureAppCheckTokenReady(forceRefresh=$forceRefresh) failed: ${e.message}", e)
            Result.failure(e)
        }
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

internal fun isAppCheckRateLimitError(error: Throwable): Boolean {
    val combined = generateSequence(error) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" | ")
        .lowercase()
    return error is AppCheckBackoffException ||
        "too many attempts" in combined ||
        "rate limit" in combined ||
        ("app check" in combined && "429" in combined) ||
        ("appcheck" in combined && "429" in combined)
}

internal fun isAppCheckError(error: Throwable): Boolean {
    if (error is AppCheckBackoffException) return true
    val combinedMessage = generateSequence(error) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" | ")
        .lowercase()
    return "app check" in combinedMessage ||
        "appcheck" in combinedMessage ||
        "too many attempts" in combinedMessage ||
        ("403" in combinedMessage && ("attestation" in combinedMessage || "token" in combinedMessage || "recaptcha" in combinedMessage))
}

internal fun buildAppCheckDiagnosticMessage(
    originalError: Throwable,
    tokenRefreshError: Throwable?,
    isUsingDebugProvider: Boolean = false
): String {
    val primary = tokenRefreshError ?: originalError
    val rootCause = lastAppCheckRootErrorMessage?.trim().orEmpty()
    if (primary is AppCheckBackoffException) {
        val causeSuffix = if (rootCause.isNotEmpty()) " Real cause: $rootCause." else ""
        return if (isUsingDebugProvider) {
            "App Check is paused (${primary.remainingSeconds}s left) after too many attempts.$causeSuffix Tap \"Fix App Check\" and switch to reCAPTCHA Enterprise, or register this device's debug UUID first."
        } else {
            "App Check is paused (${primary.remainingSeconds}s left) after too many attempts.$causeSuffix Force-stop Voxa to clear Firebase's in-memory lockout, then retry."
        }
    }
    val rootDetail = (tokenRefreshError?.localizedMessage ?: lastAppCheckErrorMessage ?: originalError.localizedMessage)
        ?.trim()
        .orEmpty()
    val effectiveCause = rootCause.ifBlank { rootDetail }
    val lower = effectiveCause.lowercase()
    return when {
        isAppCheckRateLimitError(primary) || "too many attempts" in rootDetail.lowercase() ->
            if (rootCause.isNotEmpty()) {
                "Firebase App Check locked out (Too many attempts). Real cause: $rootCause. Force-stop Voxa to reset Firebase's retry timer, or tap \"Fix App Check\"."
            } else if (isUsingDebugProvider) {
                "Firebase App Check locked out locally (Too many attempts) after an earlier failure. Force-stop Voxa to reset, or tap \"Fix App Check\" to switch to reCAPTCHA Enterprise."
            } else {
                "Firebase App Check locked out locally (Too many attempts) after an earlier failure. Force-stop Voxa to reset Firebase's in-memory lockout and reveal the exact error."
            }
        "network" in lower || "timeout" in lower || "unable to resolve host" in lower ->
            "Could not verify App Check over your network. Check your internet connection and tap Retry."
        "play services" in lower || "google play" in lower ->
            "App Check verification requires up-to-date Google Play Services on this device. ($rootDetail)"
        "app attestation failed" in lower || "403" in lower ->
            if (isUsingDebugProvider && BuildConfig.DEBUG) {
                "Debug App Check token isn't registered in Firebase Console yet (HTTP 403). Tap \"Fix App Check\" to switch to reCAPTCHA Enterprise or register this device's UUID token."
            } else {
                "App Check attestation was rejected by Firebase. Please ensure Google Play Services is updated or tap \"Fix App Check\" for options. ($rootDetail)"
            }
        rootDetail.isNotEmpty() ->
            "Firebase App Check verification failed: $rootDetail"
        else ->
            "Firebase App Check token verification failed. Please check your internet connection and try again."
    }
}
