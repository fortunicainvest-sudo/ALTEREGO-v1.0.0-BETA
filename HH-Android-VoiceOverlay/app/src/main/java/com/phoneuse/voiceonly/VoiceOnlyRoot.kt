package com.phoneuse.voiceonly

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.phoneuse.app.AppGraph
import com.phoneuse.app.ChatCard
import com.phoneuse.app.ChatUserGate
import com.phoneuse.app.AuthMode
import com.phoneuse.app.ModelProviders
import com.phoneuse.app.ScreenContent
import com.phoneuse.app.Source
import com.phoneuse.app.CompatibleEndpoints
import com.phoneuse.voice.VoiceRecognizer
import com.phoneuse.voice.VoicePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class VoiceOnlyPage { CONTRACT, PERMISSIONS, IDENTITY, ACTIVE }

@Composable
fun VoiceOnlyRoot() {
    val context = LocalContext.current
    val store = remember { VoiceOnlyStore(context) }
    var page by remember {
        mutableStateOf(
            when {
                !store.isConfigured -> VoiceOnlyPage.CONTRACT
                !store.permissionsComplete -> VoiceOnlyPage.PERMISSIONS
                store.assistantName.isBlank() || store.preferredName.isBlank() -> VoiceOnlyPage.IDENTITY
                else -> VoiceOnlyPage.ACTIVE
            },
        )
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (page) {
            VoiceOnlyPage.CONTRACT -> ContractImportScreen(store) { page = VoiceOnlyPage.PERMISSIONS }
            VoiceOnlyPage.PERMISSIONS -> FirstRunPermissionsScreen(store) { page = VoiceOnlyPage.IDENTITY }
            VoiceOnlyPage.IDENTITY -> IdentityScreen(store) { page = VoiceOnlyPage.ACTIVE }
            VoiceOnlyPage.ACTIVE -> VoiceOnlyHome(store)
        }
    }
}

@Composable
private fun ContractImportScreen(store: VoiceOnlyStore, onConfigured: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by rememberSaveable { mutableStateOf(REFERENCE_CONTRACT) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Colle le contrat YAML ou JSON fourni pour configurer le modèle.") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Configuration initiale", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("HH Voice & Overlay", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text("Importe le contrat de configuration. La clé API sera chiffrée avec Android Keystore et ne sera pas conservée dans le fichier de configuration local.")
        OutlinedTextField(
            value = source,
            onValueChange = { source = it },
            modifier = Modifier.fillMaxWidth().height(360.dp),
            label = { Text("Contrat YAML / JSON") },
            minLines = 14,
            maxLines = 20,
        )
        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                if (busy) return@Button
                busy = true
                status = "Validation du contrat et test de connexion au fournisseur…"
                scope.launch {
                    try {
                        val contract = withContext(Dispatchers.Default) { VoiceOnlyContractParser.parse(source) }
                        val baseUrl = if (contract.provider == AuthMode.COMPATIBLE) {
                            when (val parsed = CompatibleEndpoints.parse(contract.endpoint)) {
                                is CompatibleEndpoints.Parsed.Ok -> parsed.baseUrl
                                CompatibleEndpoints.Parsed.NeedsHttps -> error("L'endpoint doit utiliser HTTPS (sauf serveur local autorisé).")
                                CompatibleEndpoints.Parsed.Invalid -> error("model.endpoint n'est pas une URL valide.")
                            }
                        } else ""
                        val models = withContext(Dispatchers.IO) {
                            ModelProviders.listModels(contract.provider, contract.apiKey, AppGraph.http, baseUrl)
                        }
                        require(models.isNotEmpty()) { "Le fournisseur n'a retourné aucun modèle utilisable." }
                        require(contract.modelId in models) {
                            "Le modèle '${contract.modelId}' n'apparaît pas dans la liste renvoyée par le fournisseur."
                        }
                        AppGraph.settings.setAuthMode(contract.provider)
                        if (contract.provider == AuthMode.COMPATIBLE) AppGraph.settings.setCompatibleBaseUrl(baseUrl)
                        AppGraph.settings.setProviderKey(contract.provider, contract.apiKey)
                        AppGraph.settings.setModel(contract.modelId)
                        AppGraph.settings.setMemoryEnabled(contract.storeMemory)
                        // Notification analysis belongs to the disabled-by-default understand module.
                        AppGraph.settings.setUnderstandNotifications(false)
                        AppGraph.settings.setScreenContent(
                            if (contract.screenCaptureForLlm == "never") ScreenContent.TEXT_ONLY else ScreenContent.ALL,
                        )
                        // Secret redaction remains a mandatory safety control in HH; the contract cannot switch it off.
                        store.saveContract(contract)
                        source = "" // Clear the pasted contract from the Compose field; api_key is already in Keystore-backed storage.
                        status = "Configuration validée. Les autorisations seront présentées une seule fois maintenant."
                        onConfigured()
                    } catch (e: Exception) {
                        status = e.message?.take(240) ?: "La configuration n'a pas pu être validée."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text("Valider et continuer")
        }
        Text(
            "La vérification réseau est obligatoire. Pour un serveur local, utilise son adresse réseau accessible depuis le téléphone, pas localhost.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun FirstRunPermissionsScreen(store: VoiceOnlyStore, onComplete: () -> Unit) {
    val context = LocalContext.current
    var phase by remember { mutableStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Les accès déclarés seront présentés pendant cette configuration initiale. HH ne les redemandera pas automatiquement ensuite.") }

    val runtimeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        phase = 2
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        phase = when (phase) {
            3 -> 4
            5 -> 6
            7 -> 8
            else -> phase
        }
    }

    LaunchedEffect(phase) {
        when (phase) {
            2 -> {
                if (store.wantsOverlay() && !store.overlayPermissionAttempted && !VoiceOnlyPermissions.overlayGranted(context)) {
                    store.markOverlayPermissionAttempted()
                    phase = 3
                    runCatching {
                        settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }.onFailure { phase = 4 }
                } else phase = 4
            }
            4 -> {
                if (store.wantsAccessibility() && !store.accessibilityPermissionAttempted && !VoiceOnlyPermissions.accessibilityGranted(context)) {
                    store.markAccessibilityPermissionAttempted()
                    phase = 5
                    runCatching { settingsLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        .onFailure { phase = 6 }
                } else phase = 6
            }
            6 -> {
                if (store.wantsNotifications() && !store.notificationAccessPermissionAttempted &&
                    !VoiceOnlyPermissions.notificationAccessGranted(context)) {
                    // Persist before leaving the app: returning from system settings must never trigger another prompt.
                    store.markNotificationAccessPermissionAttempted()
                    phase = 7
                    runCatching { settingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                        .onFailure { phase = 8 }
                } else phase = 8
            }
            8 -> {
                store.markPermissionsComplete()
                status = "Configuration des autorisations terminée. Les accès refusés resteront désactivés."
                onComplete()
            }
        }
    }

    fun begin() {
        if (started) return
        started = true
        val requested = VoiceOnlyPermissions.runtimePermissions(context, store)
        VoiceOnlyPermissions.markRuntimeAttempts(store)
        if (requested.isNotEmpty()) {
            status = "Validation des autorisations Android…"
            phase = 1
            runtimeLauncher.launch(requested.toTypedArray())
        } else {
            phase = 2
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Confidentialité et autorisations", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Cette étape regroupe les demandes autorisées par le contrat. Android ouvre parfois ses propres pages système pour l'accessibilité et l'affichage par-dessus les autres applications.")
        PermissionLine("Microphone", store.wantsMicrophone(), "Reconnaissance vocale et activation de l'assistant.")
        PermissionLine("Fenêtre flottante", store.wantsOverlay(), "Affichage de l'overlay au-dessus des applications.")
        PermissionLine("Accessibilité", store.wantsAccessibility(), "Lecture de l'écran et interaction avec les applications.")
        PermissionLine("Notifications", store.wantsNotifications(), "Autorisation de notifications et, si activé, accès système à leur lecture.")
        PermissionLine("Calendrier", store.wantsCalendar(), "Accès aux événements si cette fonction est activée.")
        if (store.wantsContacts() || store.wantsSms()) {
            Text(
                "Contacts et SMS : HH conserve l'approche par interaction avec les applications Android. Ce paquet ne déclare pas de permission directe READ_CONTACTS ou SEND_SMS.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Button(onClick = { begin() }, enabled = !started, modifier = Modifier.fillMaxWidth()) {
            Text(if (started) "Autorisations en cours…" else "Présenter les autorisations une seule fois")
        }
        TextButton(onClick = {
            // The user may decline the entire permission sequence; the app records this and will not auto-prompt again.
            store.markRuntimePermissionAttempted()
            store.markNotificationPermissionAttempted()
            store.markNotificationAccessPermissionAttempted()
            store.markCalendarPermissionAttempted()
            store.markOverlayPermissionAttempted()
            store.markAccessibilityPermissionAttempted()
            store.markPermissionsComplete()
            onComplete()
        }, enabled = !started, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Continuer sans certains accès") }
        Text("Une permission révoquée ensuite dans Android devra être réactivée manuellement dans les paramètres du téléphone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PermissionLine(title: String, required: Boolean, detail: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(8.dp).background(if (required) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (required) "Déclaré" else "Optionnel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun IdentityScreen(store: VoiceOnlyStore, onComplete: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var assistantName by rememberSaveable { mutableStateOf(store.assistantName) }
    var preferredName by rememberSaveable { mutableStateOf(store.preferredName) }
    var status by remember { mutableStateOf("Choisis le nom unique qui servira à appeler l'assistant, puis indique comment il doit t'appeler.") }
    var identityTtsReady by remember { mutableStateOf(false) }
    val identityTts = remember(context) { TextToSpeech(context) { identityTtsReady = it == TextToSpeech.SUCCESS } }
    val recognizer = remember {
        VoiceRecognizer(
            context = context,
            onText = { preferredName = it.trim().take(40) },
            onPartial = {},
            onInterrupted = {},
            onAudioActivity = {},
        )
    }
    val voice by recognizer.state.collectAsState()
    DisposableEffect(recognizer, identityTts) {
        onDispose { recognizer.destroy(); runCatching { identityTts.stop(); identityTts.shutdown() } }
    }
    LaunchedEffect(identityTtsReady) {
        if (identityTtsReady) {
            identityTts.language = Locale.getDefault()
            identityTts.speak("Comment veux-tu que je t'appelle ?", TextToSpeech.QUEUE_FLUSH, null, "hh-name-question")
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Identité vocale", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Le nom de l'assistant sera le mot d'appel configuré. L'enrôlement acoustique complet sera activé avec le moteur Wake Word local.")
        OutlinedTextField(
            value = assistantName,
            onValueChange = { assistantName = it.take(40) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Nom de l'assistant / Wake Word") },
            singleLine = true,
        )
        OutlinedTextField(
            value = preferredName,
            onValueChange = { preferredName = it.take(40) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Comment l'assistant doit-il t'appeler ?") },
            singleLine = true,
        )
        OutlinedButton(
            onClick = {
                if (store.wantsMicrophone() && VoiceOnlyPermissions.granted(context, Manifest.permission.RECORD_AUDIO)) {
                    recognizer.start(Locale.getDefault().toLanguageTag(), waitSeconds = 5, pauseSeconds = 3)
                    status = "Dis ton prénom ou le nom que l'assistant doit utiliser."
                } else status = "Le microphone n'a pas été autorisé. Tu peux saisir ton nom manuellement."
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (voice.phase == VoicePhase.LISTENING) "Écoute en cours…" else "Dire mon nom") }
        if (voice.partial.isNotBlank()) Text(voice.partial, color = MaterialTheme.colorScheme.primary)
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            onClick = {
                val assistant = assistantName.trim()
                val user = preferredName.trim()
                if (assistant.isBlank() || user.isBlank()) {
                    status = "Les deux noms sont obligatoires."
                } else {
                    scope.launch {
                        store.saveIdentity(assistant, user)
                        val current = AppGraph.settings.personalization.first()
                        AppGraph.settings.setPersonalization(current.copy(callName = user))
                        onComplete()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Terminer la configuration") }
    }
}

@Composable
private fun VoiceOnlyHome(store: VoiceOnlyStore) {
    val context = LocalContext.current
    val runner = AppGraph.runner
    val running by runner.running.collectAsState()
    val streamedText by runner.streamingText.collectAsState()
    var finalAnswer by remember { mutableStateOf("") }
    var replyTtsReady by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Assistant prêt. Appuie sur le bouton pour parler.") }
    var activeConfirmationId by remember { mutableStateOf<Long?>(null) }
    var activeAskId by remember { mutableStateOf<Long?>(null) }
    var announcedHandOffId by remember { mutableStateOf<Long?>(null) }
    val pendingCard by runner.chatGate.card.collectAsState()
    val recognizer = remember {
        VoiceRecognizer(
            context = context,
            onText = { text ->
                val confirmationId = activeConfirmationId
                if (confirmationId != null) {
                    val normalized = text.trim().lowercase(Locale.ROOT)
                        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
                        .replace(Regex("\\s+"), " ")
                    val approved = normalized in setOf("confirmer", "confirmé", "oui", "yes", "confirm", "approve", "je confirme", "oui je confirme")
                    val denied = normalized in setOf("annuler", "annulé", "non", "no", "cancel", "deny", "je refuse", "non annule")
                    if (approved) {
                        runner.chatGate.answer(confirmationId, ChatUserGate.CONFIRM_YES)
                        status = "Confirmation vocale reçue."
                    } else {
                        // Anything other than a clear approval is treated as a refusal.
                        runner.chatGate.answer(confirmationId, ChatUserGate.CONFIRM_NO)
                        status = if (denied) "Action annulée." else "Réponse non reconnue : action annulée par sécurité."
                    }
                    activeConfirmationId = null
                } else {
                    when (val card = runner.chatGate.card.value) {
                        is ChatCard.Ask -> {
                            runner.chatGate.answer(card.id, text)
                            activeAskId = null
                            status = "Réponse transmise à l'assistant."
                        }
                        is ChatCard.HandOff -> {
                            val normalized = text.trim().lowercase(Locale.ROOT)
                                .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
                                .replace(Regex("\\s+"), " ")
                            if (normalized in setOf("terminé", "termine", "c est fait", "j ai terminé", "j ai termine", "j ai fini", "done", "continue")) {
                                runner.chatGate.answer(card.id, ChatUserGate.HAND_OFF_DONE)
                                announcedHandOffId = null
                                status = "L'assistant reprend la tâche."
                            } else {
                                status = "Termine l'action demandée, puis dis : terminé."
                            }
                        }
                        else -> {
                            status = "Demande transmise à l'assistant."
                            if (!runner.send(null, text, Source.APP)) status = "Une tâche est déjà en cours ou l'agent n'est pas disponible."
                        }
                    }
                }
            },
            onPartial = { status = it },
            onInterrupted = { text -> if (text.isNotBlank()) status = "Écoute interrompue : $text" },
            onAudioActivity = {},
        )
    }
    val voice by recognizer.state.collectAsState()
    val tts = remember(context) { TextToSpeech(context) { replyTtsReady = it == TextToSpeech.SUCCESS } }
    DisposableEffect(recognizer, tts) {
        onDispose {
            recognizer.destroy()
            runCatching { tts.stop(); tts.shutdown() }
        }
    }
    LaunchedEffect(pendingCard?.id, replyTtsReady) {
        val card = pendingCard
        if (card == null) {
            activeConfirmationId = null
            activeAskId = null
            announcedHandOffId = null
            recognizer.cancel()
            return@LaunchedEffect
        }
        if (!replyTtsReady) return@LaunchedEffect
        tts.language = Locale.getDefault()
        when (card) {
            is ChatCard.Confirm -> {
                if (store.confirmationMode != "voice_first" || activeConfirmationId == card.id) return@LaunchedEffect
                activeConfirmationId = card.id
                val timeoutMs = store.confirmationTimeoutSec.coerceIn(5, 120) * 1_000L
                tts.speak(
                    "Action à confirmer. ${card.summary.take(260)}. Dis confirmer pour autoriser, ou annuler pour refuser.",
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "hh-confirm-${card.id}",
                )
                delay((1_200L + card.summary.length * 35L).coerceAtMost(7_000L))
                if (store.wantsMicrophone() && VoiceOnlyPermissions.granted(context, Manifest.permission.RECORD_AUDIO)) {
                    recognizer.start(Locale.getDefault().toLanguageTag(), waitSeconds = store.confirmationTimeoutSec.coerceIn(5, 120), pauseSeconds = 2)
                } else {
                    status = "Microphone indisponible : utilise les boutons de confirmation."
                }
                withTimeoutOrNull(timeoutMs) {
                    while (activeConfirmationId == card.id) delay(100)
                }
                if (activeConfirmationId == card.id) {
                    activeConfirmationId = null
                    recognizer.cancel()
                    runner.chatGate.answer(card.id, ChatUserGate.CONFIRM_NO)
                    status = "Délai dépassé : action annulée."
                }
            }
            is ChatCard.Ask -> {
                if (activeAskId == card.id) return@LaunchedEffect
                activeAskId = card.id
                val options = card.options.take(5).joinToString(". ")
                val prompt = buildString {
                    append(card.question.take(400))
                    if (options.isNotBlank()) append(". Choix possibles : ").append(options)
                    append(". Tu peux répondre à voix haute.")
                }
                tts.speak(prompt, TextToSpeech.QUEUE_FLUSH, null, "hh-ask-${card.id}")
                delay((1_000L + prompt.length * 25L).coerceAtMost(6_000L))
                if (store.wantsMicrophone() && VoiceOnlyPermissions.granted(context, Manifest.permission.RECORD_AUDIO)) {
                    recognizer.start(Locale.getDefault().toLanguageTag(), waitSeconds = 12, pauseSeconds = 3)
                } else {
                    status = "Question en attente : choisis une option ou active le microphone dans les paramètres Android."
                }
            }
            is ChatCard.HandOff -> {
                if (announcedHandOffId == card.id) return@LaunchedEffect
                announcedHandOffId = card.id
                tts.speak(card.reason.take(500), TextToSpeech.QUEUE_FLUSH, null, "hh-handoff-${card.id}")
            }
        }
    }

    LaunchedEffect(streamedText, running, replyTtsReady) {
        if (streamedText.isNotBlank()) finalAnswer = streamedText
        if (!running && finalAnswer.isNotBlank() && replyTtsReady) {
            val answer = finalAnswer
            finalAnswer = ""
            tts.language = Locale.getDefault()
            tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "hh-voice-answer")
        }
    }

    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("HH", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier.size(176.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (running) "…" else if (voice.listening) "🎙" else "◉",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(store.assistantName, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Je t'écoute, ${store.preferredName}.", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(18.dp))
        Text(status, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (voice.error != null) Text(voice.error!!.message, color = MaterialTheme.colorScheme.error)
        (pendingCard as? ChatCard.Ask)?.let { card ->
            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Question", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(card.question, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    card.options.forEach { option ->
                        OutlinedButton(
                            onClick = {
                                recognizer.cancel()
                                activeAskId = null
                                runner.chatGate.answer(card.id, option)
                                status = "Réponse transmise à l'assistant."
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(option) }
                    }
                    Button(
                        onClick = {
                            if (store.wantsMicrophone() && VoiceOnlyPermissions.granted(context, Manifest.permission.RECORD_AUDIO)) {
                                recognizer.start(Locale.getDefault().toLanguageTag(), waitSeconds = 12, pauseSeconds = 3)
                                status = "Réponds à voix haute."
                            } else status = "Le microphone n'est pas disponible."
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Répondre à voix haute") }
                }
            }
        }
        (pendingCard as? ChatCard.HandOff)?.let { card ->
            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Action à effectuer", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(card.reason, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(
                        onClick = {
                            if (store.wantsMicrophone() && VoiceOnlyPermissions.granted(context, Manifest.permission.RECORD_AUDIO)) {
                                recognizer.start(Locale.getDefault().toLanguageTag(), waitSeconds = 8, pauseSeconds = 2)
                                status = "Dis : terminé, lorsque tu as fini."
                            } else status = "Le microphone n'est pas disponible."
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Dire que j'ai terminé") }
                    Button(
                        onClick = {
                            runner.chatGate.answer(card.id, ChatUserGate.HAND_OFF_DONE)
                            announcedHandOffId = null
                            status = "L'assistant reprend la tâche."
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("J'ai terminé") }
                }
            }
        }
        (pendingCard as? ChatCard.Confirm)?.let { card ->
            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Confirmation requise", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(card.summary, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                activeConfirmationId = null
                                recognizer.cancel()
                                runner.chatGate.answer(card.id, ChatUserGate.CONFIRM_NO)
                                status = "Action annulée."
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Annuler") }
                        Button(
                            onClick = {
                                activeConfirmationId = null
                                recognizer.cancel()
                                runner.chatGate.answer(card.id, ChatUserGate.CONFIRM_YES)
                                status = "Action confirmée."
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Confirmer") }
                    }
                }
            }
        }
        if (streamedText.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(streamedText, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        if (running) {
            Button(onClick = { runner.stop(); status = "Tâche arrêtée." }, modifier = Modifier.fillMaxWidth()) { Text("Arrêter la tâche") }
        } else {
            Button(
                onClick = {
                    if (!store.wantsMicrophone() || !VoiceOnlyPermissions.granted(context, Manifest.permission.RECORD_AUDIO)) {
                        status = "Le microphone est désactivé. L'accès doit être activé dans les paramètres Android."
                    } else {
                        val tag = Locale.getDefault().toLanguageTag()
                        recognizer.start(tag, waitSeconds = 6, pauseSeconds = 3)
                        status = "Écoute en cours…"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (voice.listening) "Écoute…" else "Parler") }
            if (voice.listening) {
                TextButton(onClick = { recognizer.stop() }) { Text("Terminer la phrase") }
                TextButton(onClick = { recognizer.cancel(); status = "Écoute annulée." }) { Text("Annuler") }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Le moteur de Wake Word local n'est pas encore embarqué dans cette première intégration. Le microphone ne reste donc pas ouvert en veille : l'écoute commence uniquement après ton appui.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (store.wantsOverlay() && !VoiceOnlyPermissions.overlayGranted(context)) {
            Text("Overlay non autorisé : les tâches resteront limitées aux capacités disponibles.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (store.wantsAccessibility() && !VoiceOnlyPermissions.accessibilityGranted(context)) {
            Text("Accessibilité non activée : le contrôle des applications Android ne sera pas disponible.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private const val REFERENCE_CONTRACT = """
version: 1
profile:
  privacy_profile: "balanced"
model:
  name: ""
  provider: "openai_compatible"
  endpoint: "https://api.example.com/v1"
  model_id: ""
  api_key: ""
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
"""
