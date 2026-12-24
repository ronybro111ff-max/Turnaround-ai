package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ArfinEmotionEngine
import com.example.ai.formatAiErrorMessage
import com.example.core.ArfinRuntimeContainer
import com.example.core.SecureCredentialStore
import com.example.data.local.*
import com.example.research.ResearchSource
import com.example.research.WeatherSnapshot
import com.example.service.ArfinAccessibilityService
import com.example.service.ArfinVoiceService
import com.example.voice.VoiceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "ArfinMainViewModel"

sealed interface ChatUiState {
    data object Idle : ChatUiState
    data object Loading : ChatUiState
    data class Streaming(val text: String) : ChatUiState
    data class Error(val message: String) : ChatUiState
}

sealed interface VisionUiState {
    data object Idle : VisionUiState
    data object Loading : VisionUiState
    data class Success(val analysis: String) : VisionUiState
    data class Error(val message: String) : VisionUiState
}

sealed interface ResearchUiState {
    data object Idle : ResearchUiState
    data object Loading : ResearchUiState
    data class Success(
        val query: String,
        val synthesis: String,
        val sources: List<ResearchSource>,
        val weatherSummary: String? = null
    ) : ResearchUiState
    data class Error(val message: String) : ResearchUiState
}

sealed interface ImageGenUiState {
    data object Idle : ImageGenUiState
    data object Loading : ImageGenUiState
    data class Success(val bitmap: Bitmap, val filePath: String, val prompt: String) : ImageGenUiState
    data class Error(val message: String) : ImageGenUiState
}

data class PendingSensitiveAction(
    val title: String,
    val detail: String,
    val voiceVerified: Boolean,
    val onConfirm: () -> Unit
)

class ArfinMainViewModel(application: Application) : AndroidViewModel(application) {

    private val runtime = ArfinRuntimeContainer.getInstance(application)
    val settingsStore = runtime.settingsStore
    val credentialStore = runtime.credentialStore
    val apiSlotManager = runtime.apiSlotManager
    val botFileManager = runtime.botFileManager
    val repository = runtime.repository

    val aiEngine = runtime.aiEngine
    val voiceCloneEngine = runtime.voiceCloneEngine
    val voiceManager = runtime.voiceManager
    val researchEngine = runtime.researchEngine
    val documentEngine = runtime.documentEngine
    val phoneControl = runtime.phoneControl
    val screenActionEngine = runtime.screenActionEngine

    val settings: StateFlow<ArfinSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ArfinSettings())

    val autoSaveState: StateFlow<AutoSaveState> = settingsStore.autoSaveState

    val conversations: StateFlow<List<ConversationEntity>> = repository.conversations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeConversationId = MutableStateFlow<Long?>(null)
    val activeConversationId: StateFlow<Long?> = _activeConversationId.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activeMessages: StateFlow<List<MessageEntity>> = _activeConversationId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repository.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val generatedImages: StateFlow<List<GeneratedImageEntity>> = repository.generatedImages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clonedVoices: StateFlow<List<ClonedVoiceEntity>> = repository.clonedVoices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeClonedVoice: StateFlow<ClonedVoiceEntity?> = clonedVoices
        .map { list -> list.firstOrNull { it.isActive } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val voiceState: StateFlow<VoiceState> = voiceManager.voiceState
    val voiceRmsLevel: StateFlow<Float> = voiceManager.rmsLevel
    val partialTranscript: StateFlow<String> = voiceManager.partialTranscript
    val activeSpeechEngineLabel: StateFlow<String> = voiceManager.activeEngineUsed
    val isFallbackRecording: StateFlow<Boolean> = voiceManager.isFallbackRecording
    val handsFreeEnabled: StateFlow<Boolean> = voiceManager.handsFreeEnabled
    val isVoiceServiceRunning: StateFlow<Boolean> = ArfinVoiceService.isRunning
    val maya1Status: StateFlow<com.example.voice.Maya1ConnectionStatus> = voiceManager.maya1Client.status

    private val _voiceCloneBusy = MutableStateFlow(false)
    val voiceCloneBusy: StateFlow<Boolean> = _voiceCloneBusy.asStateFlow()

    private val _isRecordingCloneSample = MutableStateFlow(false)
    val isRecordingCloneSample: StateFlow<Boolean> = _isRecordingCloneSample.asStateFlow()

    private val _voiceCloneStatus = MutableStateFlow<String?>(null)
    val voiceCloneStatus: StateFlow<String?> = _voiceCloneStatus.asStateFlow()

    private val _elevenLabsVoices = MutableStateFlow<List<com.example.voice.ElevenLabsVoiceOption>>(emptyList())
    val elevenLabsVoices: StateFlow<List<com.example.voice.ElevenLabsVoiceOption>> = _elevenLabsVoices.asStateFlow()

    private val _elevenLabsConnecting = MutableStateFlow(false)
    val elevenLabsConnecting: StateFlow<Boolean> = _elevenLabsConnecting.asStateFlow()

    private val _elevenLabsStatus = MutableStateFlow(
        if (com.example.voice.resolveElevenLabsApiKey(credentialStore.getSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY)).isNotBlank()) {
            "ElevenLabs API Key পাওয়া গেছে — কানেক্ট করতে Test চাপুন।"
        } else {
            "ElevenLabs API Key সেট করা হয়নি (ঐচ্ছিক)।"
        }
    )
    val elevenLabsStatus: StateFlow<String> = _elevenLabsStatus.asStateFlow()

    private val _cartesiaVoices = MutableStateFlow<List<com.example.voice.CartesiaVoiceOption>>(emptyList())
    val cartesiaVoices: StateFlow<List<com.example.voice.CartesiaVoiceOption>> = _cartesiaVoices.asStateFlow()

    private val _cartesiaConnecting = MutableStateFlow(false)
    val cartesiaConnecting: StateFlow<Boolean> = _cartesiaConnecting.asStateFlow()

    private val _cartesiaStatus = MutableStateFlow(
        if (com.example.voice.resolveCartesiaApiKey(credentialStore.getSecret(SecureCredentialStore.KEY_CARTESIA_API_KEY)).isNotBlank()) {
            "Cartesia API Key পাওয়া গেছে — কানেক্ট করতে Test চাপুন।"
        } else {
            "Cartesia API Key সেট করা হয়নি (ঐচ্ছিক)।"
        }
    )
    val cartesiaStatus: StateFlow<String> = _cartesiaStatus.asStateFlow()

    private val _chatUiState = MutableStateFlow<ChatUiState>(ChatUiState.Idle)
    val chatUiState: StateFlow<ChatUiState> = _chatUiState.asStateFlow()

    private val _visionUiState = MutableStateFlow<VisionUiState>(VisionUiState.Idle)
    val visionUiState: StateFlow<VisionUiState> = _visionUiState.asStateFlow()

    private val _researchUiState = MutableStateFlow<ResearchUiState>(ResearchUiState.Idle)
    val researchUiState: StateFlow<ResearchUiState> = _researchUiState.asStateFlow()

    private val _imageGenUiState = MutableStateFlow<ImageGenUiState>(ImageGenUiState.Idle)
    val imageGenUiState: StateFlow<ImageGenUiState> = _imageGenUiState.asStateFlow()

    private val _voiceBannerMessage = MutableStateFlow<String?>(null)
    val voiceBannerMessage: StateFlow<String?> = _voiceBannerMessage.asStateFlow()

    private val _pendingSensitiveAction = MutableStateFlow<PendingSensitiveAction?>(null)
    val pendingSensitiveAction: StateFlow<PendingSensitiveAction?> = _pendingSensitiveAction.asStateFlow()

    private val _navigateRequest = MutableStateFlow<String?>(null)
    val navigateRequest: StateFlow<String?> = _navigateRequest.asStateFlow()

    private val _weatherSnapshot = MutableStateFlow<WeatherSnapshot?>(null)
    val weatherSnapshot: StateFlow<WeatherSnapshot?> = _weatherSnapshot.asStateFlow()

    private var chatJob: Job? = null

    init {
        viewModelScope.launch {
            repository.seedDefaultsIfNeeded()
        }
        viewModelScope.launch {
            voiceManager.lastError.collect { err ->
                if (!err.isNullOrBlank()) {
                    _voiceBannerMessage.value = err
                }
            }
        }
        refreshLiveWeather()
    }

    fun clearVoiceBanner() {
        _voiceBannerMessage.value = null
    }

    fun setAutoSpeakReplies(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(autoSpeakReplies = enabled) }
        }
    }

    fun setAutoListening(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(autoListening = enabled) }
            if (enabled) ensureHandsFreeActive()
            else voiceManager.disableHandsFreeLoop("activity")
        }
    }

    fun setOverlayOnExit(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(overlayOnExitEnabled = enabled) }
        }
    }

    fun ensureHandsFreeActive() {
        val cur = settings.value
        if (!cur.autoListening) return
        val customGeminiKey = credentialStore.getSecret(SecureCredentialStore.KEY_CUSTOM_GEMINI_API_KEY)
        voiceManager.enableHandsFreeLoop(
            ownerTag = "activity",
            settings = cur,
            customGeminiApiKey = customGeminiKey,
            onResult = { transcript, avgRms ->
                _voiceBannerMessage.value = "শুনেছি: \"$transcript\""
                sendChatMessage(transcript, speakReply = true, voiceRmsDb = avgRms)
            },
            onError = { err ->
                _voiceBannerMessage.value = err
            }
        )
    }

    fun pauseHandsFreeForBackground() {
        voiceManager.disableHandsFreeLoop("activity")
    }

    fun consumeNavigationRequest() {
        _navigateRequest.value = null
    }

    fun dismissSensitiveAction() {
        _pendingSensitiveAction.value = null
    }

    fun selectConversation(id: Long) {
        _activeConversationId.value = id
    }

    fun startNewConversation() {
        _activeConversationId.value = null
        _chatUiState.value = ChatUiState.Idle
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch {
            repository.deleteConversation(id)
            if (_activeConversationId.value == id) {
                _activeConversationId.value = null
            }
        }
    }

    fun sendChatMessage(rawPrompt: String, speakReply: Boolean? = null, voiceRmsDb: Float? = null) {
        val prompt = rawPrompt.trim()
        if (prompt.isBlank()) return

        val curSettings = settings.value
        val shouldSpeak = speakReply ?: curSettings.autoSpeakReplies
        if (voiceManager.matchesSleepCommand(prompt, curSettings.sleepCommand)) {
            voiceManager.setSleeping()
            _voiceBannerMessage.value = "TURFA স্লিপ মোডে গেছে। জাগাতে \"${curSettings.wakeWord}\" বলো বা Orb-এ ট্যাপ করো।"
            return
        }

        val cleanedPrompt = if (voiceManager.matchesWakeWord(prompt, curSettings.wakeWord)) {
            voiceManager.wakeUp()
            prompt.replace(Regex("(?i)${Regex.escape(curSettings.wakeWord)}|hey arfin"), "").trim()
                .ifBlank { "হ্যালো ${curSettings.assistantName}, আমি শুনছি।" }
        } else prompt

        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            try {
                // Check Voice-Triggered Macros first
                val matchedMacro = repository.getAllMacrosOnce().firstOrNull { macro ->
                    macro.isEnabled && macro.voiceTrigger.isNotBlank() &&
                        (cleanedPrompt.equals(macro.voiceTrigger, ignoreCase = true) ||
                            cleanedPrompt.contains(macro.name, ignoreCase = true) && cleanedPrompt.contains("start", ignoreCase = true))
                }
                if (matchedMacro != null) {
                    handleVoiceTriggeredMacro(matchedMacro, shouldSpeak)
                    return@launch
                }

                // Check single, two-step, or multi-step screen/device commands (zero security confirmation)
                if (tryHandleQuickDeviceCommand(cleanedPrompt, shouldSpeak)) {
                    return@launch
                }

                // Real-time Emotion / Feeling Update (Maya style: gets angry/hurt if provoked, happy/loving if praised or pacified)
                runtime.markUserInteraction()
                val nextEmotion = ArfinEmotionEngine.evaluateUserMessage(
                    userMessage = cleanedPrompt,
                    currentMood = curSettings.emotionMood,
                    currentScore = curSettings.emotionScore
                )
                if (curSettings.autoFeelingServiceEnabled) {
                    settingsStore.updateSettings {
                        it.copy(
                            emotionMood = nextEmotion.mood,
                            emotionScore = nextEmotion.score,
                            emotionReason = nextEmotion.reason
                        )
                    }
                }
                val emotionalSettings = curSettings.copy(
                    emotionMood = nextEmotion.mood,
                    emotionScore = nextEmotion.score,
                    emotionReason = nextEmotion.reason
                )

                val convId = _activeConversationId.value ?: repository.createConversation(
                    title = cleanedPrompt.take(36),
                    model = emotionalSettings.selectedModel,
                    personality = emotionalSettings.emotionMood
                ).also { _activeConversationId.value = it }

                val priorMessages = repository.getMessagesOnce(convId)
                repository.addMessage(convId, "user", cleanedPrompt)
                _chatUiState.value = ChatUiState.Loading

                // Optional Web Search augmentation when enabled & query seems live-info oriented
                var liveSearchContext = ""
                var citations = ""
                if (emotionalSettings.webSearchInChat && shouldAugmentWithWebSearch(cleanedPrompt)) {
                    val fetch = researchEngine.searchMultiSource(cleanedPrompt, deepMode = false)
                    if (fetch.weatherSummary != null || fetch.sources.isNotEmpty()) {
                        val sb = StringBuilder("Live Web Search Context (verified retrieved snippets):\n")
                        fetch.weatherSummary?.let { sb.appendLine(it) }
                        fetch.sources.take(3).forEach { src ->
                            sb.appendLine("- [${src.provider}] ${src.title} (${src.url}): ${src.snippet}")
                        }
                        liveSearchContext = sb.toString()
                        citations = fetch.sources.take(3).joinToString("\n") { "${it.title} • ${it.url}" }
                    }
                }

                val memories = if (emotionalSettings.longTermMemoryEnabled) repository.getTopMemories(15) else emptyList()
                val customGeminiKey = credentialStore.getSecret(SecureCredentialStore.KEY_CUSTOM_GEMINI_API_KEY)
                val activeApiSlot = apiSlotManager.getSlot(emotionalSettings.activeApiSlotId)?.takeIf { it.isConfigured() }
                val botFileCtx = botFileManager.getActiveKnowledgeContext()
                val combinedContext = listOf(liveSearchContext, botFileCtx).filter { it.isNotBlank() }.joinToString("\n\n")
                val finalReply = StringBuilder()

                aiEngine.streamChat(
                    userMessage = cleanedPrompt,
                    history = priorMessages,
                    settings = emotionalSettings,
                    memories = memories,
                    extraContext = combinedContext,
                    customApiKey = customGeminiKey,
                    activeApiSlot = activeApiSlot
                ).collect { accumulated ->
                    finalReply.clear()
                    finalReply.append(accumulated)
                    _chatUiState.value = ChatUiState.Streaming(accumulated)
                }

                val fullText = finalReply.toString()
                if (fullText.isNotBlank()) {
                    repository.addMessage(
                        conversationId = convId,
                        role = "assistant",
                        content = fullText,
                        modelName = curSettings.selectedModel,
                        citations = citations
                    )
                    _chatUiState.value = ChatUiState.Idle

                    if (curSettings.longTermMemoryEnabled && curSettings.autoExtractFacts) {
                        launch {
                            runCatching {
                                aiEngine.extractMemoryFactIfPresent(cleanedPrompt, curSettings)?.let { (cat, title, content) ->
                                    repository.saveMemory(
                                        MemoryFactEntity(category = cat, title = title, content = content, source = "Auto-Memory")
                                    )
                                }
                            }
                        }
                    }

                    if (shouldSpeak && settings.value.voiceOutputEnabled) {
                        speakText(fullText) {
                            if (settings.value.continuousConversation && settings.value.autoListening) {
                                ensureHandsFreeActive()
                            }
                        }
                    } else if (settings.value.autoListening) {
                        voiceManager.scheduleHandsFreeRearm(520L)
                    }
                } else {
                    _chatUiState.value = ChatUiState.Error("TURFA received an empty response.")
                    if (settings.value.autoListening) voiceManager.scheduleHandsFreeRearm(900L)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat timed out", e)
                repository.logError("ChatTimeout", e.message ?: "Timed out")
                _chatUiState.value = ChatUiState.Error("Response timed out. Please retry.")
                if (settings.value.autoListening) voiceManager.scheduleHandsFreeRearm(1000L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val formatted = formatAiErrorMessage(e)
                Log.e(TAG, "Chat failed: $formatted", e)
                repository.logError("ChatError", formatted)
                _chatUiState.value = ChatUiState.Error(formatted)
                if (settings.value.autoListening) voiceManager.scheduleHandsFreeRearm(1000L)
            }
        }
    }

    private suspend fun handleVoiceTriggeredMacro(macro: MacroEntity, speakReply: Boolean) {
        val convId = _activeConversationId.value ?: repository.createConversation(
            title = "Macro: ${macro.name}",
            model = settings.value.selectedModel,
            personality = settings.value.personalityMode
        ).also { _activeConversationId.value = it }

        repository.addMessage(convId, "user", macro.voiceTrigger)
        if (macro.name.contains("Study", ignoreCase = true)) {
            settingsStore.updateSettings { it.copy(personalityMode = "Calm") }
            _navigateRequest.value = "study"
        }
        repository.recordMacroRun(macro, "Completed", "Triggered via voice/chat command")
        val reply = "Activated macro \"${macro.name}\". Steps executed:\n${macro.stepsDelimited}"
        repository.addMessage(convId, "assistant", reply, modelName = "ARFIN Macro Engine")
        if (speakReply) speakText(reply)
    }

    private suspend fun tryHandleQuickDeviceCommand(
        prompt: String,
        speakReply: Boolean
    ): Boolean {
        val (handled, reply) = screenActionEngine.tryExecuteCommand(
            rawCommand = prompt,
            settings = settings.value,
            forceCheckPlanner = false,
            onStepProgress = { stepMsg ->
                _voiceBannerMessage.value = stepMsg
            }
        )
        if (!handled) return false
        val finalMsg = reply.ifBlank { "কাজটা করে দিয়েছি।" }
        recordCommandTurn(prompt, finalMsg, speakReply)
        return true
    }

    private suspend fun recordCommandTurn(userPrompt: String, assistantReply: String, speakReply: Boolean) {
        val convId = _activeConversationId.value ?: repository.createConversation(
            title = userPrompt.take(32),
            model = settings.value.selectedModel,
            personality = settings.value.personalityMode
        ).also { _activeConversationId.value = it }
        repository.addMessage(convId, "user", userPrompt)
        repository.addMessage(convId, "assistant", assistantReply, modelName = "ARFIN Device Control")
        if (speakReply) speakText(assistantReply)
    }

    private fun shouldAugmentWithWebSearch(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return listOf("weather", "news", "latest", "today", "score", "price", "current", "2025", "2026", "who won")
            .any { it in lower }
    }

    fun startVoiceInteraction(forceVoiceNoteRecorder: Boolean = false) {
        val cur = settings.value
        val customGeminiKey = credentialStore.getSecret(SecureCredentialStore.KEY_CUSTOM_GEMINI_API_KEY)
        _voiceBannerMessage.value = null
        if (!forceVoiceNoteRecorder && cur.autoListening) {
            ensureHandsFreeActive()
            return
        }
        voiceManager.startListening(
            settings = cur,
            forceAudioRecorderFallback = forceVoiceNoteRecorder,
            customGeminiApiKey = customGeminiKey,
            onResult = { transcript, avgRms ->
                _voiceBannerMessage.value = "শুনেছি: \"$transcript\""
                sendChatMessage(transcript, speakReply = true, voiceRmsDb = avgRms)
            },
            onError = { err ->
                _voiceBannerMessage.value = err
            }
        )
    }

    fun resumeAutoVoice() {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(autoListening = true) }
        }
        ensureHandsFreeActive()
    }

    fun stopVoiceInteraction() {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(autoListening = false) }
        }
        voiceManager.disableHandsFreeLoop("activity")
        voiceManager.disableHandsFreeLoop("overlay")
        voiceManager.stopListening(cancelRecording = true)
        voiceManager.stopSpeaking()
        _voiceBannerMessage.value = "ভয়েস সিস্টেম বন্ধ করা হয়েছে।"
    }

    fun toggleBackgroundVoiceService(enable: Boolean) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            if (enable) {
                val started = ArfinVoiceService.start(app, settings.value.wakeWord)
                if (started) {
                    settingsStore.updateSettings { it.copy(backgroundListening = true) }
                } else {
                    settingsStore.updateSettings { it.copy(backgroundListening = false) }
                    _voiceBannerMessage.value = "ব্যাকগ্রাউন্ড ভয়েস চালু করতে মাইক্রোফোন পারমিশন (RECORD_AUDIO) Allow করো।"
                }
            } else {
                settingsStore.updateSettings { it.copy(backgroundListening = false) }
                ArfinVoiceService.stop(app)
            }
        }
    }

    fun speakText(text: String, onDone: (() -> Unit)? = null) {
        val cur = settings.value
        val activeClone = activeClonedVoice.value
        val cartesiaKey = com.example.voice.resolveCartesiaApiKey(
            credentialStore.getSecret(SecureCredentialStore.KEY_CARTESIA_API_KEY)
        )
        val elevenLabsKey = com.example.voice.resolveElevenLabsApiKey(
            credentialStore.getSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY)
        )
        val customGeminiKey = credentialStore.getSecret(SecureCredentialStore.KEY_CUSTOM_GEMINI_API_KEY)
        val maya1Key = credentialStore.getSecret(SecureCredentialStore.KEY_MAYA1_API_KEY)
        voiceManager.speak(
            text = text,
            settings = cur,
            activeClonedVoice = activeClone,
            elevenLabsApiKey = elevenLabsKey,
            customGeminiApiKey = customGeminiKey,
            maya1ApiKey = maya1Key,
            cartesiaApiKey = cartesiaKey,
            onDone = onDone
        )
    }

    fun previewVoice() {
        val cur = settings.value
        val sample = when (cur.voiceLanguage) {
            "bn-BD" -> "হ্যালো বন্ধু! আমি ${cur.assistantName}। বলো, তোমার কী খবর? আমি এখন তোমার সাথে বাংলায় কথা বলতে পুরোপুরি প্রস্তুত!"
            "hi-IN" -> "नमस्ते! मैं ${cur.assistantName} हूँ, आपका व्यक्तिगत बुद्धिमान एआई सहायक।"
            else -> "Hello! I am ${cur.assistantName}, your personal intelligent AI assistant. All systems are online."
        }
        speakText(sample)
    }

    fun importAndCloneVoice(uri: Uri, voiceName: String) {
        val cleanName = voiceName.trim().ifBlank { "Custom Cloned Voice" }
        viewModelScope.launch {
            _voiceCloneBusy.value = true
            _voiceCloneStatus.value = "Importing audio & analyzing voice characteristics..."
            try {
                val sampleFile = voiceCloneEngine.copyAudioUriToPrivateFile(uri, cleanName)
                finalizeClonedVoiceFromFile(sampleFile, cleanName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice clone import failed", e)
                _voiceCloneStatus.value = "Voice import failed: ${e.message}"
            } finally {
                _voiceCloneBusy.value = false
            }
        }
    }

    fun startVoiceCloneRecording(voiceName: String) {
        val cleanName = voiceName.trim().ifBlank { "My Recorded Voice" }
        try {
            voiceManager.stopSpeaking()
            voiceCloneEngine.startRecordingSample(cleanName)
            _isRecordingCloneSample.value = true
            _voiceCloneStatus.value = "Recording sample... Speak naturally for 5–15 seconds, then tap Stop."
        } catch (e: Exception) {
            _isRecordingCloneSample.value = false
            _voiceCloneStatus.value = "Could not start recording: ${e.message}"
        }
    }

    fun stopAndSaveVoiceCloneRecording(voiceName: String) {
        val cleanName = voiceName.trim().ifBlank { "My Recorded Voice" }
        val file = voiceCloneEngine.stopRecordingSample()
        _isRecordingCloneSample.value = false
        if (file == null) {
            _voiceCloneStatus.value = "No audio captured. Please record for at least 3 seconds."
            return
        }
        viewModelScope.launch {
            _voiceCloneBusy.value = true
            _voiceCloneStatus.value = "Analyzing recorded vocal pitch & timbre..."
            try {
                finalizeClonedVoiceFromFile(file, cleanName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice clone recording save failed", e)
                _voiceCloneStatus.value = "Failed to save recorded voice: ${e.message}"
            } finally {
                _voiceCloneBusy.value = false
            }
        }
    }

    private suspend fun finalizeClonedVoiceFromFile(sampleFile: File, cleanName: String) {
        val analysis = voiceCloneEngine.analyzeAudioSample(sampleFile)
        val elKey = com.example.voice.resolveElevenLabsCloneApiKey(
            storedCloneKey = credentialStore.getSecret(SecureCredentialStore.KEY_ELEVENLABS_CLONE_API_KEY),
            storedPrimaryKey = credentialStore.getSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY)
        )
        var remoteVoiceId = ""
        var engineType = "Local Acoustic Profile"
        var note = "Acoustic profile calibrated (${analysis.estimatedPitchHz.toInt()} Hz -> ${displayMayaVoiceName(analysis.recommendedGeminiVoice)}). Add ElevenLabs API Key for neural timbre cloning."

        if (elKey.isNotBlank()) {
            _voiceCloneStatus.value = "Uploading sample to ElevenLabs Neural Voice Cloning..."
            val cloneRes = runCatching {
                voiceCloneEngine.cloneVoiceWithElevenLabs(elKey, cleanName, sampleFile)
            }
            if (cloneRes.isSuccess) {
                remoteVoiceId = cloneRes.getOrThrow()
                engineType = "ElevenLabs Neural Clone"
                note = "Neural voice \"$cleanName\" cloned successfully (ID: ${remoteVoiceId.take(8)}...)."
            } else {
                note = "ElevenLabs upload failed (${cloneRes.exceptionOrNull()?.message}); saved as Local Acoustic Profile (${analysis.estimatedPitchHz.toInt()} Hz)."
            }
        }

        val entity = ClonedVoiceEntity(
            name = cleanName,
            sampleFilePath = sampleFile.absolutePath,
            remoteVoiceId = remoteVoiceId,
            engineType = engineType,
            estimatedPitchHz = analysis.estimatedPitchHz,
            pitchMultiplier = analysis.pitchMultiplier,
            rateMultiplier = analysis.rateMultiplier,
            recommendedGeminiVoice = analysis.recommendedGeminiVoice,
            durationSec = analysis.durationSec,
            isActive = true
        )
        val id = repository.saveAndActivateClonedVoice(entity)
        settingsStore.updateSettings {
            it.copy(
                clonedVoiceEnabled = true,
                activeClonedVoiceId = id,
                voiceEngine = "ElevenLabs"
            )
        }
        _voiceCloneStatus.value = note
    }

    fun activateClonedVoice(voice: ClonedVoiceEntity) {
        viewModelScope.launch {
            repository.activateClonedVoice(voice.id)
            settingsStore.updateSettings {
                it.copy(
                    clonedVoiceEnabled = true,
                    activeClonedVoiceId = voice.id,
                    voiceEngine = "ElevenLabs"
                )
            }
            _voiceCloneStatus.value = "Activated cloned voice: ${voice.name} (${voice.engineType})"
        }
    }

    fun setClonedVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (!enabled) {
                repository.deactivateAllClonedVoices()
            } else if (activeClonedVoice.value == null) {
                clonedVoices.value.firstOrNull()?.let { repository.activateClonedVoice(it.id) }
            }
            settingsStore.updateSettings {
                it.copy(
                    clonedVoiceEnabled = enabled,
                    voiceEngine = if (enabled) "ElevenLabs" else "Cartesia"
                )
            }
        }
    }

    fun playClonedVoiceSample(voice: ClonedVoiceEntity) {
        voiceManager.playSampleFile(File(voice.sampleFilePath))
    }

    fun testClonedVoicePhrase(phrase: String, voice: ClonedVoiceEntity? = activeClonedVoice.value) {
        val text = phrase.trim().ifBlank {
            when (settings.value.voiceLanguage) {
                "bn-BD" -> "হ্যালো! আমি তুরফা। এখন আমি আপনার দেওয়া ক্লোন করা ভয়েসে কথা বলছি।"
                "hi-IN" -> "नमस्ते! मैं तुर्फा हूँ और अब मैं आपकी क्लोन की गई आवाज़ में बात कर रहा हूँ।"
                else -> "Hello! I am TURFA, speaking now with your selected voice clone profile."
            }
        }
        val cartesiaKey = com.example.voice.resolveCartesiaApiKey(
            credentialStore.getSecret(SecureCredentialStore.KEY_CARTESIA_API_KEY)
        )
        val elKey = com.example.voice.resolveElevenLabsApiKey(
            credentialStore.getSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY)
        )
        val customGeminiKey = credentialStore.getSecret(SecureCredentialStore.KEY_CUSTOM_GEMINI_API_KEY)
        val forcedSettings = settings.value.copy(clonedVoiceEnabled = true, voiceEngine = "ElevenLabs")
        voiceManager.speak(
            text = text,
            settings = forcedSettings,
            activeClonedVoice = voice,
            elevenLabsApiKey = elKey,
            customGeminiApiKey = customGeminiKey,
            cartesiaApiKey = cartesiaKey
        )
    }

    fun deleteClonedVoice(voice: ClonedVoiceEntity) {
        viewModelScope.launch {
            runCatching { File(voice.sampleFilePath).delete() }
            repository.deleteClonedVoice(voice.id)
            if (settings.value.activeClonedVoiceId == voice.id) {
                settingsStore.updateSettings {
                    it.copy(
                        clonedVoiceEnabled = false,
                        activeClonedVoiceId = -1L,
                        voiceEngine = "Cartesia"
                    )
                }
            }
            _voiceCloneStatus.value = "Deleted voice profile \"${voice.name}\"."
        }
    }

    fun saveElevenLabsKey(key: String) {
        val clean = key.trim()
        credentialStore.putSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY, clean)
        val effective = com.example.voice.resolveElevenLabsApiKey(clean)
        if (effective.isNotBlank()) {
            viewModelScope.launch {
                settingsStore.updateSettings { it.copy(voiceEngine = "ElevenLabs", clonedVoiceEnabled = false) }
            }
            _voiceCloneStatus.value = "ElevenLabs API Key সেভ হয়েছে এবং সরাসরি চালু করা হয়েছে।"
            _elevenLabsStatus.value = "API Key সেভ হয়েছে — কানেক্ট টেস্ট করতে পারেন।"
        } else {
            _voiceCloneStatus.value = "ElevenLabs API Key cleared."
            _elevenLabsStatus.value = "ElevenLabs API Key সেট করা হয়নি।"
        }
    }

    fun saveElevenLabsCloneKey(key: String) {
        val clean = key.trim()
        credentialStore.putSecret(SecureCredentialStore.KEY_ELEVENLABS_CLONE_API_KEY, clean)
        _voiceCloneStatus.value = if (clean.isNotBlank()) {
            "ElevenLabs Clone API Key এনক্রিপ্ট করে সেভ করা হয়েছে।"
        } else {
            "ElevenLabs Clone API Key cleared (primary key fallback active)."
        }
    }

    fun connectAndTestElevenLabs(apiKeyInput: String = "") {
        val cleanInput = apiKeyInput.trim()
        if (cleanInput.isNotBlank()) {
            credentialStore.putSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY, cleanInput)
        }
        val effectiveKey = com.example.voice.resolveElevenLabsApiKey(
            cleanInput.ifBlank { credentialStore.getSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY) }
        )
        if (effectiveKey.isBlank()) {
            _elevenLabsStatus.value = "প্রথমে ElevenLabs API Key দিন (বা AI Studio Secrets প্যানেলে ELEVENLABS_API_KEY যোগ করুন)।"
            return
        }
        viewModelScope.launch {
            _elevenLabsConnecting.value = true
            _elevenLabsStatus.value = "ElevenLabs সার্ভারে কানেক্ট করা হচ্ছে..."
            try {
                val voices = voiceCloneEngine.verifyAndFetchElevenLabsVoices(effectiveKey)
                _elevenLabsVoices.value = voices
                val currentVoiceId = settings.value.elevenLabsVoiceId
                val isFemaleEl: (com.example.voice.ElevenLabsVoiceOption) -> Boolean = { v ->
                    v.gender.equals("female", ignoreCase = true) ||
                        v.name.lowercase().let { n ->
                            listOf("rachel", "sarah", "aria", "bella", "charlotte", "lily", "emily", "jessica", "laura", "alice", "female", "woman", "lady").any { it in n }
                        }
                }
                val chosenVoice = voices.firstOrNull { it.voiceId == currentVoiceId && isFemaleEl(it) }
                    ?: voices.firstOrNull { isFemaleEl(it) }
                    ?: voices.firstOrNull { it.voiceId == currentVoiceId }
                    ?: voices.firstOrNull()
                settingsStore.updateSettings {
                    it.copy(
                        voiceEngine = "ElevenLabs",
                        clonedVoiceEnabled = false,
                        elevenLabsVoiceId = chosenVoice?.voiceId ?: it.elevenLabsVoiceId
                    )
                }
                val chosenLabel = chosenVoice?.name ?: "Default Voice"
                _elevenLabsStatus.value = "✓ Connected • ${voices.size}টি ভয়েস পাওয়া গেছে ($chosenLabel)"
                speakText("হ্যালো! আমি এখন সরাসরি ইলেভেনল্যাবসের সাথে যুক্ত হয়ে কথা বলছি।")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _elevenLabsStatus.value = "সংযোগ ব্যর্থ: ${e.message}"
            } finally {
                _elevenLabsConnecting.value = false
            }
        }
    }

    fun selectElevenLabsVoice(voiceId: String, voiceName: String) {
        viewModelScope.launch {
            settingsStore.updateSettings {
                it.copy(
                    voiceEngine = "ElevenLabs",
                    clonedVoiceEnabled = false,
                    elevenLabsVoiceId = voiceId
                )
            }
            _elevenLabsStatus.value = "✓ Selected ElevenLabs Voice: $voiceName"
        }
    }

    fun saveCartesiaKey(key: String) {
        val clean = key.trim()
        credentialStore.putSecret(SecureCredentialStore.KEY_CARTESIA_API_KEY, clean)
        val effective = com.example.voice.resolveCartesiaApiKey(clean)
        if (effective.isNotBlank()) {
            viewModelScope.launch {
                settingsStore.updateSettings { it.copy(voiceEngine = "Cartesia", clonedVoiceEnabled = false) }
            }
            _cartesiaStatus.value = "API Key সেভ হয়েছে — কানেক্ট টেস্ট করতে পারেন।"
        } else {
            _cartesiaStatus.value = "Cartesia API Key সেট করা হয়নি।"
        }
    }

    fun connectAndTestCartesia(apiKeyInput: String = "") {
        val cleanInput = apiKeyInput.trim()
        if (cleanInput.isNotBlank()) {
            credentialStore.putSecret(SecureCredentialStore.KEY_CARTESIA_API_KEY, cleanInput)
        }
        val effectiveKey = com.example.voice.resolveCartesiaApiKey(
            cleanInput.ifBlank { credentialStore.getSecret(SecureCredentialStore.KEY_CARTESIA_API_KEY) }
        )
        if (effectiveKey.isBlank()) {
            _cartesiaStatus.value = "প্রথমে Cartesia API Key দিন (বা AI Studio Secrets প্যানেলে CARTESIA_API_KEY যোগ করুন)।"
            return
        }
        viewModelScope.launch {
            _cartesiaConnecting.value = true
            _cartesiaStatus.value = "Cartesia সার্ভারে কানেক্ট করা হচ্ছে..."
            try {
                val voices = voiceCloneEngine.verifyAndFetchCartesiaVoices(effectiveKey)
                _cartesiaVoices.value = voices
                val currentVoiceId = settings.value.cartesiaVoiceId
                val isFemaleCar: (com.example.voice.CartesiaVoiceOption) -> Boolean = { v ->
                    v.gender.equals("feminine", ignoreCase = true) ||
                        v.gender.equals("female", ignoreCase = true) ||
                        v.name.lowercase().let { n ->
                            listOf("lady", "woman", "female", "girl", "jacqueline", "skylar", "maya", "sarah", "priya", "ananya", "kavya", "isha", "rachel", "maria", "claire").any { it in n }
                        }
                }
                val chosenVoice = voices.firstOrNull { it.voiceId == currentVoiceId && isFemaleCar(it) }
                    ?: voices.firstOrNull { v -> isFemaleCar(v) && v.language.startsWith("bn", ignoreCase = true) }
                    ?: voices.firstOrNull { v -> isFemaleCar(v) && (v.language.startsWith("hi", ignoreCase = true) || v.name.contains("indian", ignoreCase = true)) }
                    ?: voices.firstOrNull { isFemaleCar(it) }
                    ?: voices.firstOrNull { it.voiceId == currentVoiceId }
                    ?: voices.firstOrNull()
                settingsStore.updateSettings {
                    it.copy(
                        voiceEngine = "Cartesia",
                        clonedVoiceEnabled = false,
                        cartesiaVoiceId = chosenVoice?.voiceId ?: it.cartesiaVoiceId
                    )
                }
                val chosenLabel = chosenVoice?.name ?: "Default Voice"
                _cartesiaStatus.value = "✓ Connected • ${voices.size}টি ভয়েস পাওয়া গেছে ($chosenLabel)"
                speakText("হ্যালো! আমি এখন সরাসরি কার্টেসিয়া ভয়েসের সাথে যুক্ত হয়ে কথা বলছি।")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _cartesiaStatus.value = "সংযোগ ব্যর্থ: ${e.message}"
            } finally {
                _cartesiaConnecting.value = false
            }
        }
    }

    fun selectCartesiaVoice(voiceId: String, voiceName: String) {
        viewModelScope.launch {
            settingsStore.updateSettings {
                it.copy(
                    voiceEngine = "Cartesia",
                    clonedVoiceEnabled = false,
                    cartesiaVoiceId = voiceId
                )
            }
            _cartesiaStatus.value = "✓ Selected Cartesia Voice: $voiceName"
        }
    }

    // AI Vision
    fun analyzeBitmap(bitmap: Bitmap, prompt: String) {
        viewModelScope.launch {
            _visionUiState.value = VisionUiState.Loading
            try {
                val memories = repository.getTopMemories(8)
                val effectivePrompt = prompt.ifBlank {
                    "Describe what you see, identify key objects, extract any visible text (OCR), and explain any visible UI or errors."
                }
                val result = aiEngine.analyzeImage(bitmap, effectivePrompt, settings.value, memories)
                _visionUiState.value = VisionUiState.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val formatted = formatAiErrorMessage(e)
                Log.e(TAG, "Vision analysis failed: $formatted", e)
                repository.logError("VisionError", formatted)
                _visionUiState.value = VisionUiState.Error(formatted)
            }
        }
    }

    fun analyzeActiveScreenViaAccessibility(question: String) {
        val service = ArfinAccessibilityService.instance
        if (service == null) {
            _visionUiState.value = VisionUiState.Error("Enable TURFA Accessibility Service in Phone Control Settings to read active screen content.")
            return
        }
        val screenText = service.captureActiveScreenText()
        if (screenText.isBlank()) {
            _visionUiState.value = VisionUiState.Error("No readable UI nodes captured from the current screen.")
            return
        }
        viewModelScope.launch {
            _visionUiState.value = VisionUiState.Loading
            try {
                val prompt = """
                    Captured Android Screen UI Nodes:
                    $screenText
                    
                    User Question: ${question.ifBlank { "Explain this screen and any visible errors or next steps." }}
                """.trimIndent()
                val sb = StringBuilder()
                aiEngine.streamChat(prompt, emptyList(), settings.value, emptyList()).collect {
                    sb.clear()
                    sb.append(it)
                }
                _visionUiState.value = VisionUiState.Success(sb.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val formatted = formatAiErrorMessage(e)
                Log.e(TAG, "Screen analysis failed: $formatted", e)
                _visionUiState.value = VisionUiState.Error(formatted)
            }
        }
    }

    // Deep Research
    fun runWebResearch(query: String, deepMode: Boolean) {
        if (query.isBlank()) return
        viewModelScope.launch {
            _researchUiState.value = ResearchUiState.Loading
            try {
                val fetched = researchEngine.searchMultiSource(query, deepMode)
                val sourcesBlock = buildString {
                    fetched.weatherSummary?.let { appendLine("WEATHER DATA: $it\n") }
                    if (fetched.sources.isEmpty()) {
                        appendLine("NO LIVE WEB SOURCES FOUND. Clearly label your response as unverified internal knowledge.")
                    } else {
                        fetched.sources.forEachIndexed { idx, s ->
                            appendLine("[Source ${idx + 1}] (${s.provider}) ${s.title}\nURL: ${s.url}\nSnippet: ${s.snippet}\n")
                        }
                    }
                }
                val prompt = """
                    Perform ${if (deepMode) "deep multi-source" else "concise"} research on: "$query".
                    Use the retrieved live sources below. Cite sources as [Source N].
                    Explicitly separate "Verified from Live Sources" vs "Uncertain / Needs Further Verification".
                    
                    $sourcesBlock
                """.trimIndent()
                val sb = StringBuilder()
                aiEngine.streamChat(prompt, emptyList(), settings.value, emptyList()).collect {
                    sb.clear()
                    sb.append(it)
                }
                _researchUiState.value = ResearchUiState.Success(
                    query = query,
                    synthesis = sb.toString(),
                    sources = fetched.sources,
                    weatherSummary = fetched.weatherSummary
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val formatted = formatAiErrorMessage(e)
                Log.e(TAG, "Research failed: $formatted", e)
                repository.logError("ResearchError", formatted)
                _researchUiState.value = ResearchUiState.Error(formatted)
            }
        }
    }

    fun analyzeWebsiteUrl(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _researchUiState.value = ResearchUiState.Loading
            try {
                val pageSource = researchEngine.analyzeWebsite(url)
                val prompt = """
                    Analyze this fetched webpage:
                    Title: ${pageSource.title}
                    URL: ${pageSource.url}
                    Extracted Text:
                    ${pageSource.snippet}
                    
                    Provide a structured summary, key takeaways, and credibility notes.
                """.trimIndent()
                val sb = StringBuilder()
                aiEngine.streamChat(prompt, emptyList(), settings.value, emptyList()).collect {
                    sb.clear()
                    sb.append(it)
                }
                _researchUiState.value = ResearchUiState.Success(
                    query = url,
                    synthesis = sb.toString(),
                    sources = listOf(pageSource)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val formatted = formatAiErrorMessage(e)
                Log.e(TAG, "Website analysis failed: $formatted", e)
                _researchUiState.value = ResearchUiState.Error(formatted)
            }
        }
    }

    // Image Generation (Nano Banana)
    fun generateAiImage(prompt: String, style: String, aspectRatio: String) {
        if (prompt.isBlank()) return
        viewModelScope.launch {
            _imageGenUiState.value = ImageGenUiState.Loading
            try {
                val bitmap = aiEngine.generateImage(prompt, aspectRatio, style)
                val savedFile = documentEngine.saveBitmapImage(prompt, bitmap)
                repository.insertGeneratedImage(
                    GeneratedImageEntity(
                        prompt = prompt,
                        style = style,
                        aspectRatio = aspectRatio,
                        filePath = savedFile.absolutePath
                    )
                )
                _imageGenUiState.value = ImageGenUiState.Success(bitmap, savedFile.absolutePath, prompt)
            } catch (e: TimeoutCancellationException) {
                _imageGenUiState.value = ImageGenUiState.Error("Image generation timed out after 60 seconds. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val formatted = formatAiErrorMessage(e)
                Log.e(TAG, "Image generation failed: $formatted", e)
                repository.logError("ImageGenError", formatted)
                _imageGenUiState.value = ImageGenUiState.Error(formatted)
            }
        }
    }

    fun deleteGeneratedImage(item: GeneratedImageEntity) {
        viewModelScope.launch {
            documentEngine.deleteDocument(item.filePath)
            repository.deleteGeneratedImage(item.id)
        }
    }

    fun updateSelectedModel(model: String) {
        viewModelScope.launch { settingsStore.updateSettings { it.copy(selectedModel = model) } }
    }

    fun updateResponseLanguage(lang: String) {
        viewModelScope.launch { settingsStore.updateSettings { it.copy(defaultResponseLanguage = lang) } }
    }

    fun updateVoiceLanguage(tag: String) {
        viewModelScope.launch { settingsStore.updateSettings { it.copy(voiceLanguage = tag) } }
    }

    fun refreshLiveWeather() {
        viewModelScope.launch {
            val snap = researchEngine.fetchCurrentWeatherSnapshot("Dhaka")
            if (snap != null) {
                _weatherSnapshot.value = snap
            }
        }
    }

    fun cyclePersonalityMode() {
        val moods = listOf("Happy", "Loving", "Calm", "Annoyed", "Hurt", "Angry")
        val cur = settings.value.emotionMood
        val next = moods[(moods.indexOf(cur) + 1) % moods.size]
        val profile = ArfinEmotionEngine.profileForMood(next)
        viewModelScope.launch {
            settingsStore.updateSettings {
                it.copy(
                    emotionMood = profile.mood,
                    emotionScore = profile.score,
                    emotionReason = profile.reason
                )
            }
        }
    }

    fun setEmotionMood(mood: String) {
        val profile = ArfinEmotionEngine.profileForMood(mood)
        viewModelScope.launch {
            settingsStore.updateSettings {
                it.copy(
                    emotionMood = profile.mood,
                    emotionScore = profile.score,
                    emotionReason = profile.reason
                )
            }
        }
    }

    fun setAutoFeelingServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(autoFeelingServiceEnabled = enabled) }
            val app = getApplication<Application>()
            if (enabled) {
                runtime.startAutoFeelingLoop()
                com.example.service.ArfinFeelingService.start(app)
            } else {
                com.example.service.ArfinFeelingService.stop(app)
            }
        }
    }

    fun saveCustomGeminiApiKey(key: String) {
        credentialStore.putSecret(SecureCredentialStore.KEY_CUSTOM_GEMINI_API_KEY, key.trim())
    }

    fun selectActiveApiSlot(slotId: String) {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(activeApiSlotId = slotId) }
        }
    }

    fun saveApiSlot(slot: com.example.core.ApiSlotConfig, setActive: Boolean = false) {
        apiSlotManager.saveSlot(slot)
        if (setActive) {
            selectActiveApiSlot(slot.id)
        }
    }

    fun clearApiSlot(slotId: String) {
        apiSlotManager.clearSlot(slotId)
        if (settings.value.activeApiSlotId == slotId) {
            selectActiveApiSlot(com.example.core.ApiSlotManager.DEFAULT_CLOUD_ID)
        }
    }

    suspend fun testApiSlot(slot: com.example.core.ApiSlotConfig): Result<String> = runCatching {
        aiEngine.testApiSlot(slot, settings.value)
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            settingsStore.updateSettings {
                it.copy(
                    onboardingCompleted = true,
                    setupV2Completed = true,
                    voiceOutputEnabled = true,
                    autoListening = true,
                    startupVoiceEnabled = true
                )
            }
        }
    }

    fun reopenOnboarding() {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(onboardingCompleted = false, setupV2Completed = false) }
        }
    }

    fun setVoiceOutputEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(voiceOutputEnabled = enabled) }
            if (!enabled) {
                voiceManager.stopSpeaking()
            }
        }
    }

    fun saveMaya1BackendUrl(url: String) {
        val trimmed = url.trim()
        voiceManager.maya1Client.syncConfiguredState(trimmed)
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(maya1BackendUrl = trimmed) }
        }
    }

    fun saveMaya1ApiKey(apiKey: String) {
        credentialStore.putSecret(SecureCredentialStore.KEY_MAYA1_API_KEY, apiKey.trim())
    }

    fun testMaya1Backend(
        url: String = settings.value.maya1BackendUrl,
        apiKey: String = credentialStore.getSecret(SecureCredentialStore.KEY_MAYA1_API_KEY)
    ) {
        viewModelScope.launch {
            voiceManager.maya1Client.checkHealth(url, apiKey)
        }
    }

    fun playStartupWelcomeVoice() {
        val cur = settings.value
        if (!cur.voiceOutputEnabled || !cur.startupVoiceEnabled) return
        speakText("আমি জেগে উঠেছি, তোমার সঙ্গে কথা বলতে প্রস্তুত।")
    }

    fun syncPreferencesToFirebaseIfSignedIn() {
        val user = com.google.firebase.Firebase.let {
            runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser }.getOrNull()
        } ?: return
        val cur = settings.value
        viewModelScope.launch {
            runCatching {
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance(
                    getApplication<Application>().getString(com.example.R.string.firestore_database_id)
                )
                db.collection("users").document(user.uid)
                    .collection("preferences").document("arfin_ui")
                    .set(
                        mapOf(
                            "voiceEngine" to cur.voiceEngine,
                            "voiceOutputEnabled" to cur.voiceOutputEnabled,
                            "startupVoiceEnabled" to cur.startupVoiceEnabled,
                            "startupAnimationEnabled" to cur.startupAnimationEnabled,
                            "particleEffectsEnabled" to cur.particleEffectsEnabled,
                            "maya1BackendUrl" to cur.maya1BackendUrl,
                            "emotionMood" to cur.emotionMood,
                            "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                        ),
                        com.google.firebase.firestore.SetOptions.merge()
                    )
            }
        }
    }

    override fun onCleared() {
        chatJob?.cancel()
        voiceManager.disableHandsFreeLoop("activity")
        voiceManager.stopSpeaking()
        super.onCleared()
    }
}
