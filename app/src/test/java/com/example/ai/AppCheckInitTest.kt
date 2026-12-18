package com.example.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.VoiceEnginePhase
import com.example.viewmodel.VoiceInputMode
import com.example.viewmodel.VoxaUiState
import com.example.voice.VoiceControllerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppCheckInitTest {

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
        val harnessIntent = android.content.Intent().putExtra(
            "FIREBASE_APPCHECK_DEBUG_TOKEN",
            "123a4567-b89c-12d3-e456-789012345678"
        )
        configureAppCheck(context, harnessIntent)
        val status = getAppCheckStatusInfo(context)
        assertTrue(status.isUsingDebugProvider)
        assertEquals("gen-lang-client-0327028539", status.projectId)
        assertTrue(status.deviceDebugToken.isNotBlank())
    }

    @Test
    fun `isAppCheckError detects direct and nested app check errors`() {
        assertTrue(isAppCheckError(RuntimeException("Firebase App Check token is invalid.")))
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
    fun `buildAppCheckDiagnosticMessage surfaces actionable guidance`() {
        val msg = buildAppCheckDiagnosticMessage(
            originalError = RuntimeException("Firebase App Check token is invalid."),
            tokenRefreshError = RuntimeException("Error returned from API. code: 403 body: App attestation failed.")
        )
        assertTrue(msg.contains("403") || msg.contains("App Check attestation was rejected"))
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
