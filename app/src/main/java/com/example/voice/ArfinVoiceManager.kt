package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.ai.ArfinAiEngine
import com.example.ai.ArfinEmotionEngine
import com.example.data.local.ArfinSettings
import com.example.data.local.ClonedVoiceEntity
import com.example.data.local.VoiceProfileEntity
import com.example.data.local.displayMayaVoiceName
import com.example.data.local.normalizeVoiceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private const val TAG = "ArfinVoiceManager"

enum class VoiceState {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    SLEEPING
}

data class VoiceOption(
    val id: String,
    val label: String,
    val localeTag: String,
    val pitchBias: Float = 1.0f,
    val rateBias: Float = 1.0f
)

class ArfinVoiceManager(
    private val context: Context,
    private val aiEngine: ArfinAiEngine? = null,
    private val voiceCloneEngine: VoiceCloneEngine? = null,
    val maya1Client: Maya1VoiceClient = Maya1VoiceClient()
) : TextToSpeech.OnInitListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speechJob: Job? = null
    @Volatile private var mediaPlayer: MediaPlayer? = null
    @Volatile private var audioTrack: AudioTrack? = null
    private val audioManager by lazy { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    private var focusRequest: AudioFocusRequest? = null

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var ttsInitFailed = false
    @Volatile private var activeUtteranceId: String? = null
    private var systemTtsSupportsTargetLocale = false
    private var speechRecognizer: SpeechRecognizer? = null

    private val _voiceState = MutableStateFlow(VoiceState.IDLE)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _availableSystemVoices = MutableStateFlow<List<Voice>>(emptyList())
    val availableSystemVoices: StateFlow<List<Voice>> = _availableSystemVoices.asStateFlow()

    private val _activeEngineUsed = MutableStateFlow("Cartesia")
    val activeEngineUsed: StateFlow<String> = _activeEngineUsed.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _isFallbackRecording = MutableStateFlow(false)
    val isFallbackRecording: StateFlow<Boolean> = _isFallbackRecording.asStateFlow()

    private val _handsFreeEnabled = MutableStateFlow(false)
    val handsFreeEnabled: StateFlow<Boolean> = _handsFreeEnabled.asStateFlow()

    private val _handsFreeOwnerTag = MutableStateFlow("")
    val handsFreeOwnerTag: StateFlow<String> = _handsFreeOwnerTag.asStateFlow()

    private var autoRearmJob: Job? = null
    private var hfOnResult: ((String, Float) -> Unit)? = null
    private var hfOnError: ((String) -> Unit)? = null

    private var fallbackRecorder: MediaRecorder? = null
    private var fallbackAudioFile: File? = null
    private var fallbackAmpJob: Job? = null
    private var fallbackOnResult: ((String, Float) -> Unit)? = null
    private var fallbackOnError: ((String) -> Unit)? = null
    private var pendingSystemTts: Triple<String, ArfinSettings, ClonedVoiceEntity?>? = null
    private var pendingGeminiFailureNote: String? = null
    private var listeningAttemptActive = false

    private var currentSettings = ArfinSettings()
    private var currentClonedVoice: ClonedVoiceEntity? = null
    private var currentCustomGeminiKey: String = ""
    private var rmsSamples = mutableListOf<Float>()

    fun enableHandsFreeLoop(
        ownerTag: String,
        settings: ArfinSettings,
        customGeminiApiKey: String = "",
        onResult: (transcript: String, avgRmsDb: Float) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        currentSettings = settings
        if (customGeminiApiKey.isNotBlank()) currentCustomGeminiKey = customGeminiApiKey
        _handsFreeOwnerTag.value = ownerTag
        hfOnResult = onResult
        hfOnError = onError
        _handsFreeEnabled.value = true
        if (_voiceState.value == VoiceState.IDLE && !_isFallbackRecording.value && !listeningAttemptActive) {
            scheduleHandsFreeRearm(180L)
        }
    }

    fun disableHandsFreeLoop(ownerTag: String? = null) {
        if (ownerTag != null && _handsFreeOwnerTag.value != ownerTag) return
        _handsFreeEnabled.value = false
        _handsFreeOwnerTag.value = ""
        autoRearmJob?.cancel()
        autoRearmJob = null
        listeningAttemptActive = false
        stopFallbackRecorderOnly()
        runCatching { speechRecognizer?.cancel() }
        _rmsLevel.value = 0f
        _partialTranscript.value = ""
        if (_voiceState.value == VoiceState.LISTENING) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    fun scheduleHandsFreeRearm(delayMs: Long = 180L) {
        if (!_handsFreeEnabled.value) return
        val onRes = hfOnResult ?: return
        val onErr = hfOnError ?: {}
        autoRearmJob?.cancel()
        autoRearmJob = scope.launch {
            delay(delayMs)
            if (_handsFreeEnabled.value &&
                _voiceState.value == VoiceState.IDLE &&
                !_isFallbackRecording.value &&
                !listeningAttemptActive
            ) {
                startListening(
                    settings = currentSettings,
                    forceAudioRecorderFallback = false,
                    customGeminiApiKey = currentCustomGeminiKey,
                    onResult = onRes,
                    onError = onErr
                )
            }
        }
    }

    val presetVoices: List<VoiceOption> = listOf(
        VoiceOption("arfin_core", "ARFIN Core (Balanced)", "en-US", 1.0f, 1.0f),
        VoiceOption("arfin_nova", "ARFIN Nova (Warm & Clear)", "en-US", 1.08f, 1.02f),
        VoiceOption("arfin_atlas", "ARFIN Atlas (Deep & Calm)", "en-US", 0.86f, 0.96f),
        VoiceOption("arfin_bn", "ARFIN Bangla (বাংলা)", "bn-BD", 1.0f, 0.98f),
        VoiceOption("arfin_hi", "ARFIN Hindi (हिन्दी)", "hi-IN", 1.0f, 0.98f)
    )

    val geminiNeuralVoices: List<String> = listOf(
        "Kore",
        "Aoede",
        "Leda",
        "Zephyr",
        "Puck",
        "Charon",
        "Fenrir"
    )

    init {
        tts = runCatching { TextToSpeech(context.applicationContext, this) }
            .onFailure {
                ttsInitFailed = true
                Log.w(TAG, "TextToSpeech init failed", it)
            }
            .getOrNull()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            ttsInitFailed = false
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    scope.launch(Dispatchers.Main) {
                        if (utteranceId != null && utteranceId != activeUtteranceId) return@launch
                        _voiceState.value = VoiceState.SPEAKING
                    }
                }

                override fun onDone(utteranceId: String?) {
                    scope.launch(Dispatchers.Main) {
                        if (utteranceId != null && utteranceId != activeUtteranceId) return@launch
                        activeUtteranceId = null
                        abandonSpeechAudioFocus()
                        if (_voiceState.value == VoiceState.SPEAKING) {
                            _voiceState.value = VoiceState.IDLE
                            finishPlaybackAndMaybeRearm(onSpeechFinishedCallback)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    scope.launch(Dispatchers.Main) {
                        if (utteranceId != null && utteranceId != activeUtteranceId) return@launch
                        activeUtteranceId = null
                        abandonSpeechAudioFocus()
                        _voiceState.value = VoiceState.IDLE
                        _lastError.value = "ফোনের TTS ভয়েস চালাতে ব্যর্থ হয়েছে।"
                        finishPlaybackAndMaybeRearm(onSpeechFinishedCallback)
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    scope.launch(Dispatchers.Main) {
                        if (utteranceId != null && utteranceId != activeUtteranceId) return@launch
                        activeUtteranceId = null
                        abandonSpeechAudioFocus()
                        _voiceState.value = VoiceState.IDLE
                        _lastError.value = "TTS ভয়েস এরর ($errorCode)। বাংলা TTS ডেটা ইনস্টল আছে কিনা দেখুন।"
                        finishPlaybackAndMaybeRearm(onSpeechFinishedCallback)
                    }
                }
            })
            runCatching {
                _availableSystemVoices.value = tts?.voices?.toList().orEmpty()
            }
            applyVoiceSettings(currentSettings, currentClonedVoice)
            pendingSystemTts?.let { (txt, st, clone) ->
                pendingSystemTts = null
                speakSystemTts(txt, st, clone, pendingGeminiFailureNote, onSpeechFinishedCallback)
            }
        } else {
            ttsInitFailed = true
            _lastError.value = "এই ডিভাইসে System Text-to-Speech পাওয়া যায়নি।"
            pendingSystemTts = null
            if (_voiceState.value == VoiceState.PROCESSING || _voiceState.value == VoiceState.SPEAKING) {
                _voiceState.value = VoiceState.IDLE
            }
        }
    }

    @Volatile private var onSpeechFinishedCallback: (() -> Unit)? = null

    private fun finishPlaybackAndMaybeRearm(onDone: (() -> Unit)?) {
        onSpeechFinishedCallback = null
        onDone?.invoke()
        if (_handsFreeEnabled.value && currentSettings.voiceOutputEnabled && currentSettings.autoListening) {
            scheduleHandsFreeRearm(180L)
        }
    }

    fun applyVoiceSettings(
        settings: ArfinSettings,
        clonedVoice: ClonedVoiceEntity? = currentClonedVoice
    ) {
        currentSettings = settings
        currentClonedVoice = clonedVoice
        if (!ttsReady) return
        val preset = presetVoices.find { it.label == settings.selectedVoiceName }
        val langTag = if (settings.voiceLanguage.isNotBlank()) settings.voiceLanguage else (preset?.localeTag ?: "bn-BD")
        val locale = Locale.forLanguageTag(langTag)
        var res = runCatching { tts?.setLanguage(locale) }.getOrNull() ?: TextToSpeech.LANG_NOT_SUPPORTED
        if ((res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) && langTag.startsWith("bn")) {
            res = runCatching { tts?.setLanguage(Locale.forLanguageTag("bn-IN")) }.getOrNull() ?: TextToSpeech.LANG_NOT_SUPPORTED
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                res = runCatching { tts?.setLanguage(Locale.forLanguageTag("bn")) }.getOrNull() ?: TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        systemTtsSupportsTargetLocale = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
        if (systemTtsSupportsTargetLocale) {
            runCatching {
                val targetPrefix = langTag.substringBefore("-").lowercase()
                val preferredVoice = tts?.voices
                    ?.filter { v -> v.locale.language.equals(targetPrefix, ignoreCase = true) }
                    ?.sortedWith(
                        compareByDescending<Voice> { it.quality }
                            .thenBy { it.isNetworkConnectionRequired }
                            .thenByDescending { it.name.contains("bn-bd", ignoreCase = true) }
                            .thenByDescending {
                                val lower = it.name.lowercase()
                                lower.contains("female") || lower.contains("x-bn") ||
                                    lower.contains("tanisha") || lower.contains("nabanita") ||
                                    (!lower.contains("male") && !lower.contains("bashkar") && !lower.contains("pradeep"))
                            }
                    )
                    ?.firstOrNull()
                if (preferredVoice != null) {
                    tts?.voice = preferredVoice
                }
            }
        } else {
            runCatching { tts?.setLanguage(Locale.US) }
        }
        val clonePitchMult = if (settings.clonedVoiceEnabled && clonedVoice != null) clonedVoice.pitchMultiplier else 1.0f
        val cloneRateMult = if (settings.clonedVoiceEnabled && clonedVoice != null) clonedVoice.rateMultiplier else 1.0f
        val emotion = ArfinEmotionEngine.profileForMood(settings.emotionMood, settings.emotionScore)
        val femalePitchMult = 1.08f
        tts?.setPitch((settings.voicePitch * (preset?.pitchBias ?: 1.0f) * clonePitchMult * emotion.pitchFactor * femalePitchMult).coerceIn(0.6f, 2.0f))
        tts?.setSpeechRate((settings.voiceSpeed * (preset?.rateBias ?: 1.0f) * cloneRateMult * emotion.rateFactor).coerceIn(0.55f, 2.0f))
    }

    fun speak(
        text: String,
        settings: ArfinSettings,
        activeClonedVoice: ClonedVoiceEntity? = null,
        elevenLabsApiKey: String = "",
        customGeminiApiKey: String = "",
        maya1ApiKey: String = "",
        cartesiaApiKey: String = "",
        onDone: (() -> Unit)? = null
    ) {
        currentSettings = settings
        currentClonedVoice = activeClonedVoice
        currentCustomGeminiKey = customGeminiApiKey
        onSpeechFinishedCallback = onDone

        val cleanText = text
            .replace(Regex("[*`#>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleanText.isBlank()) {
            finishPlaybackAndMaybeRearm(onDone)
            return
        }

        autoRearmJob?.cancel()
        stopSpeaking()
        _lastError.value = null
        onSpeechFinishedCallback = onDone

        if (!settings.voiceOutputEnabled) {
            stopSpeaking()
            finishPlaybackAndMaybeRearm(onDone)
            return
        }

        val normalizedEngine = normalizeVoiceEngine(settings.voiceEngine)
        val hasCartesia = cartesiaApiKey.isNotBlank() && voiceCloneEngine != null
        val hasElevenLabs = elevenLabsApiKey.isNotBlank() && voiceCloneEngine != null
        val activeClone = activeClonedVoice?.takeIf {
            settings.clonedVoiceEnabled && it.remoteVoiceId.isNotBlank()
        }

        if (normalizedEngine == "Permanent Voice" || (!hasCartesia && !hasElevenLabs)) {
            speakSystemTts(
                cleanText = cleanText,
                settings = settings,
                activeClonedVoice = activeClonedVoice,
                geminiFailureNote = null,
                onDone = onDone
            )
            return
        }

        val preferElevenLabs = normalizedEngine == "ElevenLabs" || (activeClone != null && hasElevenLabs)
        val primaryIsEleven = if (preferElevenLabs && hasElevenLabs) true
        else if (!preferElevenLabs && hasCartesia) false
        else hasElevenLabs

        speechJob = scope.launch {
            val engine = voiceCloneEngine ?: return@launch
            _voiceState.value = VoiceState.PROCESSING
            val order = if (primaryIsEleven) {
                buildList {
                    if (hasElevenLabs) add("ElevenLabs")
                    if (hasCartesia) add("Cartesia")
                }
            } else {
                buildList {
                    if (hasCartesia) add("Cartesia")
                    if (hasElevenLabs) add("ElevenLabs")
                }
            }

            var lastErr: String? = null
            for (provider in order) {
                try {
                    if (provider == "Cartesia") {
                        _activeEngineUsed.value = "Cartesia Sonic-3"
                        val outFile = File(context.cacheDir, "cartesia_tts_${System.currentTimeMillis()}.mp3")
                        engine.synthesizeWithCartesia(
                            apiKey = cartesiaApiKey,
                            voiceId = settings.cartesiaVoiceId.ifBlank { VoiceCloneEngine.DEFAULT_CARTESIA_VOICE_ID },
                            text = cleanText,
                            languageCode = settings.voiceLanguage,
                            outFile = outFile
                        )
                        playAudioFile(outFile, settings, deleteAfterPlay = true, onDone = onDone)
                        return@launch
                    } else {
                        val targetVoiceId = activeClone?.remoteVoiceId
                            ?: settings.elevenLabsVoiceId.ifBlank { VoiceCloneEngine.DEFAULT_ELEVENLABS_VOICE_ID }
                        _activeEngineUsed.value = if (activeClone != null) {
                            "ElevenLabs Clone (${activeClone.name})"
                        } else {
                            "ElevenLabs Multilingual v2"
                        }
                        val outFile = File(context.cacheDir, "el_tts_${System.currentTimeMillis()}.mp3")
                        engine.synthesizeWithElevenLabs(
                            apiKey = elevenLabsApiKey,
                            voiceId = targetVoiceId,
                            text = cleanText,
                            outFile = outFile,
                            speed = settings.voiceSpeed
                        )
                        playAudioFile(outFile, settings, deleteAfterPlay = true, onDone = onDone)
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "$provider TTS failed: ${e.message}")
                    lastErr = "$provider ভয়েস এরর: ${e.message}"
                }
            }
            // Permanent voice fallback so replies are still spoken aloud if cloud TTS has a transient error
            speakSystemTts(
                cleanText = cleanText,
                settings = settings,
                activeClonedVoice = activeClonedVoice,
                geminiFailureNote = lastErr,
                onDone = onDone
            )
        }
    }

    private suspend fun speakViaGeminiOrSystemTts(
        cleanText: String,
        settings: ArfinSettings,
        activeClonedVoice: ClonedVoiceEntity?,
        useGeminiNeural: Boolean,
        customGeminiApiKey: String,
        onDone: (() -> Unit)?
    ) {
        var geminiFailureNote: String? = null
        if (useGeminiNeural && aiEngine != null) {
            try {
                _voiceState.value = VoiceState.PROCESSING
                val useCloneProfile = (settings.clonedVoiceEnabled || normalizeVoiceEngine(settings.voiceEngine) == "Added Voice") && activeClonedVoice != null
                val chosenVoice = if (useCloneProfile && activeClonedVoice != null) {
                    activeClonedVoice.recommendedGeminiVoice.ifBlank { settings.geminiVoiceName }
                } else {
                    settings.geminiVoiceName.ifBlank { "Kore" }
                }
                _activeEngineUsed.value = if (useCloneProfile && activeClonedVoice != null) {
                    "Added Voice (${activeClonedVoice.name})"
                } else {
                    "Maya-1 Neural (${displayMayaVoiceName(chosenVoice)})"
                }
                val chunkedText = cleanText.take(900)
                val (audioBytes, mimeType) = aiEngine.synthesizeNeuralSpeech(
                    text = chunkedText,
                    voiceName = chosenVoice,
                    languageCode = settings.voiceLanguage,
                    emotionMood = settings.emotionMood,
                    customApiKey = customGeminiApiKey
                )
                if (audioBytes.isNotEmpty()) {
                    val isRawPcm = mimeType.contains("pcm", ignoreCase = true) ||
                        mimeType.contains("L16", ignoreCase = true)
                    if (isRawPcm && abs(settings.voiceSpeed - 1.0f) < 0.04f) {
                        val rate = parsePcmRateFromMime(mimeType, 24000)
                        val playedViaTrack = playPcmViaAudioTrack(
                            pcmBytes = audioBytes,
                            sampleRate = rate,
                            volume = settings.voiceVolume,
                            onDone = onDone
                        )
                        if (playedViaTrack) return
                    }

                    val tempFile = withContext(Dispatchers.IO) {
                        val ext = when {
                            isRawPcm -> "wav"
                            mimeType.contains("mp3", ignoreCase = true) ||
                                mimeType.contains("mpeg", ignoreCase = true) -> "mp3"
                            mimeType.contains("ogg", ignoreCase = true) -> "ogg"
                            else -> "wav"
                        }
                        val payload = if (isRawPcm) {
                            val rate = parsePcmRateFromMime(mimeType, 24000)
                            createWavBytesFromPcm(audioBytes, sampleRate = rate)
                        } else {
                            audioBytes
                        }
                        val outFile = File(context.cacheDir, "gemini_tts_${System.currentTimeMillis()}.$ext")
                        FileOutputStream(outFile).use { it.write(payload) }
                        outFile
                    }
                    playAudioFile(tempFile, settings, deleteAfterPlay = true, onDone = onDone)
                    return
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                geminiFailureNote = e.localizedMessage ?: e.message ?: "Cloud Real Voice unavailable"
                Log.w(TAG, "ARFIN Real Voice failed, falling back to local TTS: $geminiFailureNote")
            }
        }
        speakSystemTts(cleanText, settings, activeClonedVoice, geminiFailureNote, onDone)
    }

    private suspend fun playPcmViaAudioTrack(
        pcmBytes: ByteArray,
        sampleRate: Int,
        volume: Float,
        onDone: (() -> Unit)?
    ): Boolean {
        return try {
            releaseAudioOutputs()
            requestSpeechAudioFocus()
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(8192)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minBuf, minOf(pcmBytes.size, 65536)))
                .build()

            val clampedVol = volume.coerceIn(0.15f, 1.0f)
            track.setVolume(clampedVol)
            audioTrack = track
            _voiceState.value = VoiceState.SPEAKING
            track.play()

            withContext(Dispatchers.IO) {
                var offset = 0
                val chunkSize = 8192
                while (offset < pcmBytes.size && audioTrack === track) {
                    val toWrite = minOf(chunkSize, pcmBytes.size - offset)
                    // Compute live amplitude from 16-bit PCM samples so 3D companion & orb pulse with Maya-1 voice
                    var sum = 0.0
                    var samples = 0
                    var idx = offset
                    while (idx + 1 < offset + toWrite) {
                        val s = ((pcmBytes[idx + 1].toInt() shl 8) or (pcmBytes[idx].toInt() and 0xFF)).toShort().toInt()
                        sum += s * s
                        samples++
                        idx += 8
                    }
                    if (samples > 0) {
                        val rms = kotlin.math.sqrt(sum / samples) / 14000.0
                        _rmsLevel.value = rms.toFloat().coerceIn(0.08f, 1.0f)
                    }
                    val written = track.write(pcmBytes, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }
            }
            _rmsLevel.value = 0f
            if (audioTrack === track) {
                releaseAudioTrackOnly()
                abandonSpeechAudioFocus()
                _voiceState.value = VoiceState.IDLE
                finishPlaybackAndMaybeRearm(onDone)
            }
            true
        } catch (e: CancellationException) {
            releaseAudioTrackOnly()
            abandonSpeechAudioFocus()
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack PCM playback failed, falling back to MediaPlayer WAV: ${e.message}")
            releaseAudioTrackOnly()
            abandonSpeechAudioFocus()
            false
        }
    }

    private fun speakSystemTts(
        cleanText: String,
        settings: ArfinSettings,
        activeClonedVoice: ClonedVoiceEntity?,
        geminiFailureNote: String?,
        onDone: (() -> Unit)?
    ) {
        if (ttsInitFailed) {
            _voiceState.value = VoiceState.IDLE
            _lastError.value = buildString {
                append("ভয়েস চালানো যায়নি — ফোনে Text-to-Speech ইঞ্জিন নেই")
                if (!geminiFailureNote.isNullOrBlank()) append(" (${geminiFailureNote.take(80)})")
            }
            finishPlaybackAndMaybeRearm(onDone)
            return
        }
        if (!ttsReady) {
            pendingGeminiFailureNote = geminiFailureNote
            pendingSystemTts = Triple(cleanText, settings, activeClonedVoice)
            return
        }
        val clone = activeClonedVoice?.takeIf {
            settings.clonedVoiceEnabled || normalizeVoiceEngine(settings.voiceEngine) == "Added Voice"
        }
        _activeEngineUsed.value = if (clone != null) {
            "Added Voice (${clone.name})"
        } else {
            "Device Voice (Bangla)"
        }
        applyVoiceSettings(settings, activeClonedVoice)

        val hasBengaliScript = Regex("[\\u0980-\\u09FF]").containsMatchIn(cleanText)
        if (hasBengaliScript && settings.voiceLanguage.startsWith("bn") && !systemTtsSupportsTargetLocale) {
            // Try bn-IN or engine default voice instead of silently dropping speech
            val altRes = runCatching { tts?.setLanguage(Locale("bn", "IN")) }.getOrNull()
            if (altRes == TextToSpeech.LANG_MISSING_DATA || altRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                runCatching { tts?.setLanguage(Locale.getDefault()) }
            }
            _lastError.value = if (!geminiFailureNote.isNullOrBlank()) {
                "ক্লাউড ভয়েস ধীর হওয়ায় লোকাল ভয়েসে চালানো হচ্ছে।"
            } else null
        }

        requestSpeechAudioFocus()
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, settings.voiceVolume.coerceIn(0.15f, 1.0f))
        }
        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceId = utteranceId
        _voiceState.value = VoiceState.SPEAKING
        val speakRes = runCatching {
            tts?.speak(cleanText.take(3500), TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }.getOrNull()
        if (speakRes == null || speakRes == TextToSpeech.ERROR) {
            activeUtteranceId = null
            abandonSpeechAudioFocus()
            _voiceState.value = VoiceState.IDLE
            _lastError.value = "System TTS ভয়েস প্লেব্যাক এরর।"
            finishPlaybackAndMaybeRearm(onDone)
        }
    }

    fun playSampleFile(file: File, onDone: (() -> Unit)? = null) {
        if (!file.exists() || file.length() == 0L) {
            _lastError.value = "অডিও স্যাম্পল ফাইল পাওয়া যায়নি।"
            onDone?.invoke()
            return
        }
        stopSpeaking()
        scope.launch {
            playAudioFile(file, currentSettings, deleteAfterPlay = false, onDone = onDone)
        }
    }

    private fun playAudioFile(
        file: File,
        settings: ArfinSettings,
        deleteAfterPlay: Boolean,
        onDone: (() -> Unit)?
    ) {
        releaseAudioOutputs()
        requestSpeechAudioFocus()
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                val vol = settings.voiceVolume.coerceIn(0.15f, 1.0f)
                setVolume(vol, vol)
                val targetSpeed = settings.voiceSpeed.coerceIn(0.6f, 1.8f)
                if (abs(targetSpeed - 1.0f) >= 0.04f) {
                    runCatching {
                        playbackParams = PlaybackParams().apply { speed = targetSpeed }
                    }
                }
                setOnCompletionListener { mp ->
                    if (mediaPlayer === mp) {
                        releaseMediaPlayer()
                        abandonSpeechAudioFocus()
                        if (deleteAfterPlay) runCatching { file.delete() }
                        _voiceState.value = VoiceState.IDLE
                        finishPlaybackAndMaybeRearm(onDone)
                    } else if (deleteAfterPlay) {
                        runCatching { file.delete() }
                    }
                }
                setOnErrorListener { mp, what, extra ->
                    if (mediaPlayer === mp) {
                        releaseMediaPlayer()
                        abandonSpeechAudioFocus()
                        if (deleteAfterPlay) runCatching { file.delete() }
                        _voiceState.value = VoiceState.IDLE
                        _lastError.value = "অডিও প্লেব্যাক এরর ($what/$extra)"
                        finishPlaybackAndMaybeRearm(onDone)
                    } else if (deleteAfterPlay) {
                        runCatching { file.delete() }
                    }
                    true
                }
                start()
            }
            mediaPlayer = player
            _voiceState.value = VoiceState.SPEAKING
        } catch (e: Exception) {
            Log.e(TAG, "MediaPlayer playback failed", e)
            releaseMediaPlayer()
            abandonSpeechAudioFocus()
            if (deleteAfterPlay) runCatching { file.delete() }
            _voiceState.value = VoiceState.IDLE
            _lastError.value = "অডিও প্লেব্যাক ব্যর্থ: ${e.message}"
            finishPlaybackAndMaybeRearm(onDone)
        }
    }

    private fun requestSpeechAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                focusRequest = req
                audioManager?.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager?.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun abandonSpeechAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
                focusRequest = null
            }
        }
    }

    private fun releaseAudioTrackOnly() {
        val track = audioTrack
        audioTrack = null
        runCatching {
            track?.let {
                if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.stop()
                it.release()
            }
        }
    }

    private fun releaseMediaPlayer() {
        val player = mediaPlayer
        mediaPlayer = null
        runCatching {
            player?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
    }

    private fun releaseAudioOutputs() {
        releaseMediaPlayer()
        releaseAudioTrackOnly()
    }

    fun stopSpeaking() {
        speechJob?.cancel()
        speechJob = null
        onSpeechFinishedCallback = null
        activeUtteranceId = null
        releaseAudioOutputs()
        abandonSpeechAudioFocus()
        runCatching { tts?.stop() }
        if (_voiceState.value == VoiceState.SPEAKING || _voiceState.value == VoiceState.PROCESSING) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    fun startListening(
        settings: ArfinSettings,
        forceAudioRecorderFallback: Boolean = false,
        customGeminiApiKey: String = "",
        onResult: (transcript: String, avgRmsDb: Float) -> Unit,
        onError: (String) -> Unit
    ) {
        currentSettings = settings
        if (customGeminiApiKey.isNotBlank()) currentCustomGeminiKey = customGeminiApiKey
        if (settings.interruptibleSpeech && _voiceState.value == VoiceState.SPEAKING) {
            stopSpeaking()
        }
        if (_isFallbackRecording.value) {
            stopVoiceRecordingFallbackAndProcess()
            return
        }

        // If on-device Android SpeechRecognizer is missing (e.g. AOSP/emulator) or user picked fallback recorder,
        // use Gemini Direct Voice Note capture seamlessly so talking to ARFIN ALWAYS works!
        if (forceAudioRecorderFallback || !SpeechRecognizer.isRecognitionAvailable(context)) {
            startVoiceRecordingFallback(settings, onResult, onError, autoStopOnSilence = !forceAudioRecorderFallback)
            return
        }

        rmsSamples.clear()
        _partialTranscript.value = ""
        _lastError.value = null
        listeningAttemptActive = true

        runCatching { speechRecognizer?.cancel() }
        runCatching { speechRecognizer?.destroy() }
        val recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }
            .onFailure {
                listeningAttemptActive = false
                Log.w(TAG, "SpeechRecognizer creation failed; falling back to direct voice capture", it)
            }
            .getOrNull()
        if (recognizer == null) {
            startVoiceRecordingFallback(settings, onResult, onError, autoStopOnSilence = true)
            return
        }
        speechRecognizer = recognizer.apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _voiceState.value = VoiceState.LISTENING
                }

                override fun onBeginningOfSpeech() {
                    _voiceState.value = VoiceState.LISTENING
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _rmsLevel.value = normalized
                    rmsSamples.add(rmsdB)
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _rmsLevel.value = 0f
                    _voiceState.value = VoiceState.PROCESSING
                }

                override fun onError(error: Int) {
                    if (!listeningAttemptActive) return
                    listeningAttemptActive = false
                    _rmsLevel.value = 0f
                    _voiceState.value = VoiceState.IDLE

                    if (_handsFreeEnabled.value && (
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        )
                    ) {
                        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                            runCatching { speechRecognizer?.destroy() }
                            speechRecognizer = null
                        }
                        scheduleHandsFreeRearm(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 900L else 420L)
                        return
                    }

                    // Automatic failover to Gemini direct audio recording on device SpeechRecognizer failures
                    // (including Android 12+ error 11 ERROR_SERVER_DISCONNECTED, 12/13 unsupported language, 10 rate limit, 3 audio)
                    val canFailover = error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_SERVER ||
                        error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_AUDIO ||
                        error in 10..15
                    if (canFailover && aiEngine != null) {
                        Log.w(TAG, "SpeechRecognizer error ($error); switching automatically to direct voice capture")
                        runCatching { speechRecognizer?.destroy() }
                        speechRecognizer = null
                        startVoiceRecordingFallback(settings, onResult, onError, autoStopOnSilence = true)
                        return
                    }
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "মাইক্রোফোন পারমিশন দেওয়া হয়নি — Allow করো।"
                        SpeechRecognizer.ERROR_NO_MATCH -> "কোনো কথা শোনা যায়নি — আবার Orb-এ ট্যাপ করে বলো অথবা লিখে পাঠাও!"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "সময় শেষ, কথা শোনা যায়নি — আবার ট্যাপ করে বলো।"
                        else -> "ভয়েস এরর ($error) — Voice Note বা লিখে কথা বলো।"
                    }
                    _lastError.value = msg
                    onError(msg)
                    if (_handsFreeEnabled.value && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        scheduleHandsFreeRearm(1100L)
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (!listeningAttemptActive) return
                    listeningAttemptActive = false
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull().orEmpty()
                    val avgRms = if (rmsSamples.isNotEmpty()) rmsSamples.average().toFloat() else 0f
                    _voiceState.value = VoiceState.IDLE
                    if (best.isNotBlank()) {
                        onResult(best, avgRms)
                    } else if (_handsFreeEnabled.value) {
                        scheduleHandsFreeRearm(420L)
                    } else {
                        onError("কোনো কথা শোনা যায়নি — আবার বলো বা নিচের বক্সে লিখে পাঠাও।")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, settings.voiceLanguage)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, settings.voiceLanguage)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Fast end-of-speech detection so TURFA answers immediately after the user stops speaking
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 450L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 350L)
        }
        try {
            _voiceState.value = VoiceState.LISTENING
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            listeningAttemptActive = false
            Log.w(TAG, "SpeechRecognizer start failed; launching direct voice recorder", e)
            startVoiceRecordingFallback(settings, onResult, onError, autoStopOnSilence = true)
        }
    }

    fun startVoiceRecordingFallback(
        settings: ArfinSettings,
        onResult: (transcript: String, avgRmsDb: Float) -> Unit,
        onError: (String) -> Unit,
        autoStopOnSilence: Boolean = false
    ) {
        currentSettings = settings
        stopFallbackRecorderOnly()
        fallbackOnResult = onResult
        fallbackOnError = onError
        _lastError.value = null
        _partialTranscript.value = if (autoStopOnSilence) {
            "শুনছি... কথা বলো (শেষ হলে নিজেই পাঠাবে বা Stop চাপো)"
        } else {
            "ভয়েস রেকর্ড হচ্ছে... কথা বলে Stop/Orb চাপো"
        }

        val outFile = File(context.cacheDir, "arfin_voice_in_${System.currentTimeMillis()}.m4a")
        try {
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(16_000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            fallbackRecorder = recorder
            fallbackAudioFile = outFile
            _isFallbackRecording.value = true
            _voiceState.value = VoiceState.LISTENING

            rmsSamples.clear()
            fallbackAmpJob = scope.launch {
                var elapsedMs = 0L
                var peakAmp = 0
                var speechDetected = false
                var silenceMs = 0L

                while (_isFallbackRecording.value) {
                    val amp = runCatching { fallbackRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                    val norm = (amp / 22000f).coerceIn(0.05f, 1f)
                    _rmsLevel.value = norm
                    rmsSamples.add((norm * 10f) - 2f)

                    if (elapsedMs >= 250L) {
                        if (amp > peakAmp) peakAmp = amp
                        if (amp > 1200) {
                            speechDetected = true
                            silenceMs = 0L
                        } else if (speechDetected) {
                            val quietCutoff = maxOf(620, (peakAmp * 0.16f).toInt())
                            if (amp < quietCutoff) {
                                silenceMs += 60L
                            } else {
                                silenceMs = 0L
                            }
                        }
                    }

                    if (autoStopOnSilence && speechDetected && silenceMs >= 700L) {
                        stopVoiceRecordingFallbackAndProcess()
                        break
                    }
                    if (autoStopOnSilence && elapsedMs >= 6500L && !speechDetected && peakAmp < 180) {
                        val staleFile = fallbackAudioFile
                        stopFallbackRecorderOnly()
                        runCatching { staleFile?.delete() }
                        _rmsLevel.value = 0f
                        _partialTranscript.value = ""
                        _voiceState.value = VoiceState.IDLE
                        if (_handsFreeEnabled.value) {
                            scheduleHandsFreeRearm(450L)
                        } else {
                            val noMicMsg = "মাইকে কোনো শব্দ আসেনি — এমুলেটরে মাইক না থাকলে নিচের বক্সে লিখে কথা বলো, তুরফা মুখেই উত্তর দেবে!"
                            _lastError.value = noMicMsg
                            onError(noMicMsg)
                        }
                        break
                    }
                    val maxDuration = if (autoStopOnSilence) 20_000L else 45_000L
                    if (elapsedMs >= maxDuration) {
                        stopVoiceRecordingFallbackAndProcess()
                        break
                    }

                    delay(60L)
                    elapsedMs += 60L
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Direct voice recording failed", e)
            stopFallbackRecorderOnly()
            _voiceState.value = VoiceState.IDLE
            _partialTranscript.value = ""
            onError("মাইক্রোফোন পাওয়া যায়নি (${e.localizedMessage ?: "Permission নেই"}) — নিচের বক্সে লিখে কথা বলো!")
        }
    }

    fun stopVoiceRecordingFallbackAndProcess() {
        val file = fallbackAudioFile
        val onRes = fallbackOnResult
        val onErr = fallbackOnError
        val avgRms = if (rmsSamples.isNotEmpty()) rmsSamples.average().toFloat() else 2f

        stopFallbackRecorderOnly()
        _rmsLevel.value = 0f

        if (file == null || !file.exists() || file.length() < 512L) {
            runCatching { file?.delete() }
            _voiceState.value = VoiceState.IDLE
            _partialTranscript.value = ""
            if (_handsFreeEnabled.value) {
                scheduleHandsFreeRearm(550L)
            } else {
                onErr?.invoke("কথা খুব ছোট ছিল — আরেকটু সময় ধরে বলো।")
            }
            return
        }

        val engine = aiEngine
        if (engine == null) {
            runCatching { file.delete() }
            _voiceState.value = VoiceState.IDLE
            onErr?.invoke("AI engine unavailable.")
            return
        }

        _voiceState.value = VoiceState.PROCESSING
        _partialTranscript.value = "তোমার কথা বুঝতেছি..."

        scope.launch {
            try {
                val audioBytes = withContext(Dispatchers.IO) { file.readBytes() }
                runCatching { file.delete() }
                val transcript = engine.transcribeAudioClip(
                    audioBytes = audioBytes,
                    mimeType = "audio/mp4",
                    languageHint = currentSettings.defaultResponseLanguage,
                    customApiKey = currentCustomGeminiKey
                )
                _partialTranscript.value = ""
                _voiceState.value = VoiceState.IDLE
                if (transcript.isNotBlank()) {
                    onRes?.invoke(transcript, avgRms)
                } else if (_handsFreeEnabled.value) {
                    scheduleHandsFreeRearm(550L)
                } else {
                    onErr?.invoke("কথা পরিষ্কার শোনা যায়নি — মাইকের কাছে মুখ রেখে বলো অথবা লিখে পাঠাও।")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio transcription failed", e)
                _partialTranscript.value = ""
                _voiceState.value = VoiceState.IDLE
                if (_handsFreeEnabled.value) {
                    scheduleHandsFreeRearm(1100L)
                } else {
                    onErr?.invoke("ভয়েস প্রসেসিং এরর: ${e.localizedMessage ?: "আবার চেষ্টা করো"}")
                }
            }
        }
    }

    private fun stopFallbackRecorderOnly() {
        fallbackAmpJob?.cancel()
        fallbackAmpJob = null
        _isFallbackRecording.value = false
        runCatching { fallbackRecorder?.stop() }
        runCatching { fallbackRecorder?.release() }
        fallbackRecorder = null
        fallbackAudioFile = null
    }

    fun stopListening(cancelRecording: Boolean = false) {
        listeningAttemptActive = false
        if (_isFallbackRecording.value) {
            if (cancelRecording) {
                val file = fallbackAudioFile
                stopFallbackRecorderOnly()
                runCatching { file?.delete() }
                _rmsLevel.value = 0f
                _partialTranscript.value = ""
                if (_voiceState.value == VoiceState.LISTENING) {
                    _voiceState.value = VoiceState.IDLE
                }
            } else {
                stopVoiceRecordingFallbackAndProcess()
            }
            return
        }
        runCatching { speechRecognizer?.stopListening() }
        _rmsLevel.value = 0f
        if (_voiceState.value == VoiceState.LISTENING) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    fun setSleeping() {
        stopFallbackRecorderOnly()
        runCatching { speechRecognizer?.stopListening() }
        stopSpeaking()
        _voiceState.value = VoiceState.SLEEPING
    }

    fun wakeUp() {
        if (_voiceState.value == VoiceState.SLEEPING) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    fun matchesWakeWord(transcript: String, wakeWord: String): Boolean {
        val norm = transcript.lowercase().trim()
        val target = wakeWord.lowercase().trim()
        return target.isNotBlank() && (norm.contains(target) || norm.contains("hey arfin") || norm.contains("arfin"))
    }

    fun matchesSleepCommand(transcript: String, sleepCmd: String): Boolean {
        val norm = transcript.lowercase().trim()
        val target = sleepCmd.lowercase().trim()
        return target.isNotBlank() && (norm.contains(target) || norm.contains("goodnight arfin") || norm.contains("go to sleep arfin"))
    }

    fun verifyVoiceProfile(avgRmsDb: Float, profiles: List<VoiceProfileEntity>): Boolean {
        if (profiles.isEmpty()) return false
        return profiles.any { abs(it.energyDb - avgRmsDb) <= 8.5f }
    }

    fun release() {
        speechJob?.cancel()
        stopFallbackRecorderOnly()
        releaseAudioOutputs()
        abandonSpeechAudioFocus()
        scope.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
