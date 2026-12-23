package com.phoneuse.voiceonly

import com.phoneuse.app.AuthMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceOnlyContractParserTest {
    private val yaml = """
        version: 1
        profile:
          privacy_profile: "balanced"
        model:
          name: ""
          provider: "openai_compatible"
          endpoint: "https://api.example.com/v1"
          model_id: "agent-model"
          api_key: "secret-value"
        user:
          preferred_name: ""
        permissions:
          microphone: true
          overlay: true
          accessibility: true
          notifications: false
          contacts: false
          calendar: false
          sms: false
        privacy:
          store_memory: false
          screen_capture_for_llm: "on_active_task_only"
          redact_secrets: true
          allow_telemetry: false
        wake_word:
          engine: "hybrid_g2p_enroll"
          strict_name_only: true
          enrollment_samples: 3
          min_confidence: 0.75
          cooldown_ms: 1500
          follow_up_window_ms: 0
        confirmations:
          mode: "voice_first"
          require_for_high_risk: true
          timeout_sec: 15
          default_on_timeout: "cancel"
    """.trimIndent()

    @Test fun parsesReferenceYamlContract() {
        val parsed = VoiceOnlyContractParser.parse(yaml)
        assertEquals(1, parsed.version)
        assertEquals(AuthMode.COMPATIBLE, parsed.provider)
        assertEquals("agent-model", parsed.modelId)
        assertTrue(parsed.microphone)
        assertTrue(parsed.accessibility)
        assertFalse(parsed.notifications)
        assertEquals(3, parsed.enrollmentSamples)
        assertEquals(0.75, parsed.minConfidence, 0.0001)
    }

    @Test fun parsesJsonContract() {
        val parsed = VoiceOnlyContractParser.parse(
            """{"version":1,"model":{"provider":"openai","model_id":"gpt-model","api_key":"x"}}""",
        )
        assertEquals(AuthMode.API_KEY, parsed.provider)
        assertEquals("gpt-model", parsed.modelId)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownRootFields() {
        VoiceOnlyContractParser.parse("""{"version":1,"unexpected":true,"model":{"provider":"openai","model_id":"x","api_key":"k"}}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHighRiskConfirmationWithoutCancelDefault() {
        VoiceOnlyContractParser.parse(yaml.replace("default_on_timeout: \"cancel\"", "default_on_timeout: \"continue\""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDisablingSecretRedaction() {
        VoiceOnlyContractParser.parse(yaml.replace("redact_secrets: true", "redact_secrets: false"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateYamlKeys() {
        VoiceOnlyContractParser.parse(yaml.replace("version: 1", "version: 1\nversion: 1"))
    }
}
