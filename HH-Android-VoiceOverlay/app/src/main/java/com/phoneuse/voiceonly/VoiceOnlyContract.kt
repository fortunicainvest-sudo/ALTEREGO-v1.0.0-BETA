package com.phoneuse.voiceonly

import com.phoneuse.app.AuthMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Strict, deliberately small configuration contract for the Voice & Overlay Only Android build. */
data class VoiceOnlyContract(
    val version: Int,
    val privacyProfile: String,
    val provider: AuthMode,
    val endpoint: String,
    val modelId: String,
    val apiKey: String,
    val assistantName: String,
    val preferredName: String,
    val microphone: Boolean,
    val overlay: Boolean,
    val accessibility: Boolean,
    val notifications: Boolean,
    val contacts: Boolean,
    val calendar: Boolean,
    val sms: Boolean,
    val storeMemory: Boolean,
    val screenCaptureForLlm: String,
    val redactSecrets: Boolean,
    val allowTelemetry: Boolean,
    val wakeWordEngine: String,
    val strictNameOnly: Boolean,
    val enrollmentSamples: Int,
    val minConfidence: Double,
    val cooldownMs: Long,
    val followUpWindowMs: Long,
    val confirmationMode: String,
    val requireForHighRisk: Boolean,
    val confirmationTimeoutSec: Int,
    val defaultOnTimeout: String,
)

object VoiceOnlyContractParser {
    private val json = Json { isLenient = false; ignoreUnknownKeys = false }

    fun parse(source: String): VoiceOnlyContract {
        require(source.isNotBlank()) { "Configuration vide." }
        val rootElement = if (source.trimStart().startsWith("{")) {
            json.parseToJsonElement(source)
        } else {
            RestrictedYaml.parse(source)
        }
        val root = rootElement as? JsonObject ?: error("La racine doit être un objet YAML/JSON.")
        root.only("version", "profile", "model", "user", "permissions", "privacy", "wake_word", "confirmations")
        val version = root.requiredInt("version")
        require(version == 1) { "Version de configuration non prise en charge : $version." }

        val profile = root.obj("profile")
        profile.only("privacy_profile")
        val privacyProfile = profile.string("privacy_profile", "balanced")
        require(privacyProfile in setOf("strict_local", "balanced", "full_assist")) { "profile.privacy_profile invalide." }

        val model = root.requiredObj("model")
        model.only("name", "provider", "endpoint", "model_id", "api_key")
        val providerName = model.requiredString("provider").lowercase()
        val provider = when (providerName) {
            "openai_compatible", "openai-compatible", "compatible" -> AuthMode.COMPATIBLE
            "openai", "openai_api", "api_key" -> AuthMode.API_KEY
            "claude", "anthropic" -> AuthMode.CLAUDE
            "grok", "xai" -> AuthMode.GROK
            "gemini", "google" -> AuthMode.GEMINI
            else -> error("model.provider non pris en charge : $providerName.")
        }
        val endpoint = model.string("endpoint", "").trim()
        if (provider == AuthMode.COMPATIBLE) require(endpoint.isNotBlank()) { "model.endpoint est obligatoire pour openai_compatible." }
        val modelId = model.requiredString("model_id").trim()
        require(modelId.isNotBlank()) { "model.model_id ne peut pas être vide." }
        val apiKey = model.requiredString("api_key").trim()
        require(apiKey.isNotBlank()) { "model.api_key ne peut pas être vide." }
        val assistantName = model.string("name", "").trim()

        val user = root.obj("user")
        user.only("preferred_name")
        val preferredName = user.string("preferred_name", "").trim()

        val permissions = root.obj("permissions")
        permissions.only("microphone", "overlay", "accessibility", "notifications", "contacts", "calendar", "sms")
        val microphone = permissions.bool("microphone", true)
        val overlay = permissions.bool("overlay", true)
        val accessibility = permissions.bool("accessibility", true)
        val notifications = permissions.bool("notifications", false)
        val contacts = permissions.bool("contacts", false)
        val calendar = permissions.bool("calendar", false)
        val sms = permissions.bool("sms", false)

        val privacy = root.obj("privacy")
        privacy.only("store_memory", "screen_capture_for_llm", "redact_secrets", "allow_telemetry")
        val storeMemory = privacy.bool("store_memory", false)
        val screenCapture = privacy.string("screen_capture_for_llm", "on_active_task_only")
        require(screenCapture in setOf("never", "on_active_task_only", "always")) { "privacy.screen_capture_for_llm invalide." }
        val redactSecrets = privacy.bool("redact_secrets", true)
        require(redactSecrets) { "privacy.redact_secrets doit rester activé : HH ne permet pas de désactiver cette protection." }
        val allowTelemetry = privacy.bool("allow_telemetry", false)

        val wake = root.obj("wake_word")
        wake.only("engine", "strict_name_only", "enrollment_samples", "min_confidence", "cooldown_ms", "follow_up_window_ms")
        val wakeEngine = wake.string("engine", "hybrid_g2p_enroll")
        require(wakeEngine in setOf("hybrid_g2p_enroll", "g2p_strict", "kws_native")) { "wake_word.engine invalide." }
        val strictNameOnly = wake.bool("strict_name_only", true)
        val samples = wake.int("enrollment_samples", 3)
        require(samples in 1..3) { "wake_word.enrollment_samples doit être compris entre 1 et 3." }
        val confidence = wake.double("min_confidence", 0.75)
        require(confidence in 0.0..1.0) { "wake_word.min_confidence doit être compris entre 0 et 1." }
        val cooldownMs = wake.long("cooldown_ms", 1500)
        val followUpMs = wake.long("follow_up_window_ms", 0)
        require(cooldownMs in 0..60_000 && followUpMs in 0..120_000) { "Paramètres de temporisation Wake Word invalides." }

        val confirmations = root.obj("confirmations")
        confirmations.only("mode", "require_for_high_risk", "timeout_sec", "default_on_timeout")
        val confirmationMode = confirmations.string("mode", "voice_first")
        require(confirmationMode in setOf("voice_first", "overlay_tap_fallback")) { "confirmations.mode invalide." }
        val requireHighRisk = confirmations.bool("require_for_high_risk", true)
        val timeout = confirmations.int("timeout_sec", 15)
        require(timeout in 5..120) { "confirmations.timeout_sec doit être compris entre 5 et 120." }
        val defaultTimeout = confirmations.string("default_on_timeout", "cancel")
        require(defaultTimeout == "cancel") { "Les actions sensibles doivent être annulées à expiration." }

        return VoiceOnlyContract(
            version, privacyProfile, provider, endpoint, modelId, apiKey, assistantName,
            preferredName, microphone, overlay, accessibility, notifications, contacts, calendar, sms,
            storeMemory, screenCapture, redactSecrets, allowTelemetry, wakeEngine, strictNameOnly,
            samples, confidence, cooldownMs, followUpMs, confirmationMode, requireHighRisk, timeout, defaultTimeout,
        )
    }

    private fun JsonObject.obj(name: String): JsonObject = when (val value = this[name]) {
        null -> JsonObject(emptyMap())
        is JsonObject -> value
        else -> error("$name doit être un objet.")
    }
    private fun JsonObject.requiredObj(name: String): JsonObject = this[name] as? JsonObject ?: error("$name doit être un objet.")
    private fun JsonObject.only(vararg allowed: String) {
        val unknown = keys - allowed.toSet()
        require(unknown.isEmpty()) { "Champ(s) inconnu(s) : ${unknown.joinToString()}" }
    }
    private fun JsonObject.string(name: String, default: String): String {
        val value = this[name] ?: return default
        val primitive = value as? JsonPrimitive ?: error("$name doit être une valeur simple.")
        require(primitive.isString) { "$name doit être du texte." }
        return primitive.content
    }
    private fun JsonObject.requiredString(name: String): String {
        val primitive = this[name] as? JsonPrimitive ?: error("$name est obligatoire et doit être du texte.")
        require(primitive.isString) { "$name doit être du texte." }
        return primitive.content
    }
    private fun JsonObject.bool(name: String, default: Boolean): Boolean {
        val value = this[name] ?: return default
        return (value as? JsonPrimitive)?.booleanOrNull ?: error("$name doit être booléen.")
    }
    private fun JsonObject.int(name: String, default: Int): Int {
        val value = this[name] ?: return default
        return (value as? JsonPrimitive)?.intOrNull ?: error("$name doit être un entier.")
    }
    private fun JsonObject.double(name: String, default: Double): Double {
        val value = this[name] ?: return default
        return (value as? JsonPrimitive)?.doubleOrNull ?: error("$name doit être numérique.")
    }
    private fun JsonObject.long(name: String, default: Long): Long {
        val value = this[name] ?: return default
        return (value as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: error("$name doit être un entier.")
    }
    private fun JsonObject.requiredInt(name: String): Int = (this[name] as? JsonPrimitive)?.intOrNull ?: error("$name doit être un entier.")
}

/** A restricted YAML mapping parser: nested mappings/scalars only; rejects lists, tags, anchors and duplicate keys. */
private object RestrictedYaml {
    fun parse(source: String): JsonObject {
        val root = linkedMapOf<String, Any?>()
        data class Frame(val indent: Int, val map: LinkedHashMap<String, Any?>)
        val stack = mutableListOf(Frame(-1, root))
        source.lines().forEachIndexed { index, raw ->
            if ('\t' in raw) error("YAML ligne ${index + 1} : les tabulations ne sont pas autorisées.")
            val withoutComment = stripComment(raw)
            if (withoutComment.isBlank()) return@forEachIndexed
            val indent = withoutComment.takeWhile { it == ' ' }.length
            require(indent % 2 == 0) { "YAML ligne ${index + 1} : indentation de deux espaces attendue." }
            val line = withoutComment.trim()
            require(!line.startsWith("-") && !line.startsWith("!")) {
                "YAML ligne ${index + 1} : listes et tags ne sont pas autorisés."
            }
            val separator = line.indexOf(':')
            require(separator > 0) { "YAML ligne ${index + 1} : paire clé/valeur attendue." }
            val key = line.substring(0, separator).trim()
            require(KEY.matches(key)) { "YAML ligne ${index + 1} : nom de clé invalide." }
            while (stack.last().indent >= indent) stack.removeAt(stack.lastIndex)
            val expectedIndent = if (stack.last().indent < 0) 0 else stack.last().indent + 2
            require(indent == expectedIndent) { "YAML ligne ${index + 1} : indentation invalide (deux espaces par niveau)." }
            val parent = stack.last().map
            require(key !in parent) { "YAML ligne ${index + 1} : clé dupliquée '$key'." }
            val value = line.substring(separator + 1).trim()
            if (value.isEmpty()) {
                val child = linkedMapOf<String, Any?>()
                parent[key] = child
                stack += Frame(indent, child)
            } else {
                parent[key] = scalar(value, index + 1)
            }
        }
        return toJson(root) as? JsonObject ?: error("Configuration YAML invalide.")
    }

    private fun stripComment(line: String): String {
        var quote: Char? = null
        var escaped = false
        line.forEachIndexed { i, c ->
            if (escaped) { escaped = false; return@forEachIndexed }
            if (c == '\\' && quote == '"') { escaped = true; return@forEachIndexed }
            if (quote != null) { if (c == quote) quote = null; return@forEachIndexed }
            if (c == '"' || c == '\'') quote = c
            else if (c == '#' && (i == 0 || line[i - 1].isWhitespace())) return line.substring(0, i)
        }
        return line
    }

    private fun scalar(raw: String, line: Int): Any? {
        if (raw.startsWith('"')) return runCatching { Json.parseToJsonElement(raw).jsonPrimitive.content }.getOrElse { error("YAML ligne $line : chaîne entre guillemets invalide.") }
        if (raw.startsWith('\'')) {
            require(raw.length >= 2 && raw.endsWith('\'')) { "YAML ligne $line : chaîne invalide." }
            return raw.substring(1, raw.length - 1).replace("''", "'")
        }
        require(!raw.startsWith('&') && !raw.startsWith('*') && !raw.startsWith('!')) {
            "YAML ligne $line : tags, ancres et alias ne sont pas autorisés."
        }
        return when (raw.lowercase()) {
            "true" -> true
            "false" -> false
            "null", "~" -> null
            else -> raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: raw
        }
    }

    private fun toJson(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k as String to toJson(v) })
        is List<*> -> JsonArray(value.map(::toJson))
        else -> error("Type YAML non pris en charge.")
    }

    private val KEY = Regex("[A-Za-z_][A-Za-z0-9_-]*")
}
