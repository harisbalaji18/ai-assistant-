package com.example.ai

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.model.VoiceEnginePhase
import com.example.viewmodel.VoiceInputMode
import com.example.viewmodel.VoxaUiState
import com.example.voice.VoiceControllerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppCheckInitTest {

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearAppCheckCooldown(context)
        context.getSharedPreferences("voxa_appcheck_meta", Context.MODE_PRIVATE).edit().clear().commit()
        resetAppCheckStateForTests()
    }

    @Test
    fun `resolveRecaptchaSiteKey loads configured key`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val siteKey = resolveRecaptchaSiteKey(context)
        assertNotNull("Expected recaptcha_site_key resource to resolve", siteKey)
        assertTrue("Expected non-blank site key", !siteKey.isNullOrBlank())
    }

    @Test
    fun `ensureFirebaseInitialized succeeds with configured google services`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("Expected FirebaseApp to initialize with google-services resources", ensureFirebaseInitialized(context))
    }

    @Test
    fun `configureAppCheck defaults to reCAPTCHA on phones without harness or custom token`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        configureAppCheck(context, Intent())
        val status = getAppCheckStatusInfo(context)
        assertFalse("Expected reCAPTCHA default when no debug token is provided", status.isUsingDebugProvider)
        assertEquals("reCAPTCHA Enterprise", status.activeProviderLabel)
    }

    @Test
    fun `getOrCreateDeviceDebugToken returns stable UUID across calls`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = getOrCreateDeviceDebugToken(context)
        val second = getOrCreateDeviceDebugToken(context)
        assertTrue("Expected non-blank UUID debug token", first.isNotBlank())
        assertEquals(first, second)
    }

    @Test
    fun `configureAppCheck persists harness debug token synchronously`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val harnessIntent = Intent().putExtra(
            "FIREBASE_APPCHECK_DEBUG_TOKEN",
            "123a4567-b89c-12d3-e456-789012345678"
        )
        configureAppCheck(context, harnessIntent)
        val status = getAppCheckStatusInfo(context)
        assertTrue(status.isUsingDebugProvider)
        assertEquals("gen-lang-client-0327028539", status.projectId)
        assertEquals("123a4567-b89c-12d3-e456-789012345678", status.deviceDebugToken)
    }

    @Test
    fun `isAppCheckError detects direct nested and too many attempts errors`() {
        assertTrue(isAppCheckError(RuntimeException("Firebase App Check token is invalid.")))
        assertTrue(isAppCheckError(RuntimeException("Too many attempts.")))
        assertTrue(
            isAppCheckError(
                IllegalStateException(
                    "Wrapper",
                    RuntimeException("HTTP 403 App attestation failed")
                )
            )
        )
        assertFalse(isAppCheckError(RuntimeException("HTTP 429 Too Many Requests")))
        assertFalse(isAppCheckError(RuntimeException("Socket timeout")))
    }

    @Test
    fun `recordAppCheckFailure activates longer cooldown for too many attempts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        recordAppCheckFailure(context, RuntimeException("Too many attempts."))
        val remainingMs = getAppCheckCooldownRemainingMs(context)
        assertTrue("Expected rate-limit cooldown > 30s, was $remainingMs", remainingMs > 30_000L)

        val status = getAppCheckStatusInfo(context)
        assertTrue(status.isRateLimited)
        assertTrue(status.cooldownRemainingSeconds > 30)

        clearAppCheckCooldown(context)
        assertEquals(0L, getAppCheckCooldownRemainingMs(context))
    }

    @Test
    fun `configureAppCheck clears stale cooldown when upgrading schema version`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val metaPrefs = context.getSharedPreferences("voxa_appcheck_meta", Context.MODE_PRIVATE)
        val futureCooldown = System.currentTimeMillis() + 60_000L
        metaPrefs.edit()
            .putInt("app_check_schema_version", 1)
            .putLong("cooldown_until_ms", futureCooldown)
            .putString("last_error_msg", "Too many attempts.")
            .commit()

        configureAppCheck(context, Intent())

        assertEquals(0L, getAppCheckCooldownRemainingMs(context))
        assertEquals(4, metaPrefs.getInt("app_check_schema_version", 0))
        val status = getAppCheckStatusInfo(context)
        assertFalse(status.isRateLimited)
        assertEquals(0, status.cooldownRemainingSeconds)
    }

    @Test
    fun `recordAppCheckFailure skips cooldown for transient network errors`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        recordAppCheckFailure(context, RuntimeException("Unable to resolve host firebaseappcheck.googleapis.com"))
        assertEquals(0L, getAppCheckCooldownRemainingMs(context))
        assertFalse(getAppCheckStatusInfo(context).isRateLimited)
    }

    @Test
    fun `recordAppCheckFailure preserves real root error when Too many attempts fires later`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val realError = "Error returned from API. code: 403 body: App attestation failed."
        recordAppCheckFailure(context, RuntimeException(realError))
        recordAppCheckFailure(context, RuntimeException("Too many attempts."))

        val status = getAppCheckStatusInfo(context)
        assertEquals(realError, status.lastRootError)
        val diag = buildAppCheckDiagnosticMessage(
            originalError = RuntimeException("Too many attempts."),
            tokenRefreshError = null,
            isUsingDebugProvider = false
        )
        assertTrue("Expected diagnostic message to keep real error, was: $diag", diag.contains(realError))
        assertTrue("Expected force-stop guidance in diagnostic message, was: $diag", diag.contains("Force-stop"))
    }

    @Test
    fun `buildAppCheckDiagnosticMessage surfaces actionable guidance for 403 and backoff`() {
        val msg403 = buildAppCheckDiagnosticMessage(
            originalError = RuntimeException("Firebase App Check token is invalid."),
            tokenRefreshError = RuntimeException("Error returned from API. code: 403 body: App attestation failed."),
            isUsingDebugProvider = true
        )
        assertTrue(msg403.contains("403") || msg403.contains("reCAPTCHA"))

        val msgBackoff = buildAppCheckDiagnosticMessage(
            originalError = AppCheckBackoffException(45, "Too many attempts."),
            tokenRefreshError = null,
            isUsingDebugProvider = true
        )
        assertTrue(msgBackoff.contains("45s"))
        assertTrue(msgBackoff.contains("reCAPTCHA"))
    }

    @Test
    fun `uiState voicePhase prioritizes recording and supports fallback modes`() {
        val recordingState = VoxaUiState(
            voiceInputMode = VoiceInputMode.RECORD_AUDIO,
            voiceState = VoiceControllerState(isRecordingAudio = true, recordingDurationSec = 4)
        )
        assertEquals(VoiceEnginePhase.RECORDING, recordingState.voicePhase)

        val listeningState = VoxaUiState(
            voiceState = VoiceControllerState(isListening = true)
        )
        assertEquals(VoiceEnginePhase.LISTENING, listeningState.voicePhase)
    }
}
