package com.example.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
    fun `buildAppCheckDiagnosticMessage surfaces root cause cleanly`() {
        val msg = buildAppCheckDiagnosticMessage(
            originalError = RuntimeException("Firebase App Check token is invalid."),
            tokenRefreshError = RuntimeException("Error returned from API. code: 403 body: App attestation failed.")
        )
        assertTrue(msg.contains("App Check attestation was rejected"))
    }
}
