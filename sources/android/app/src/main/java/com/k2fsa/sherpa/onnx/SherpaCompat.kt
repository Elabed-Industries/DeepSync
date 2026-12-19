package com.k2fsa.sherpa.onnx

import android.content.res.AssetManager

/**
 * Compatibility layer when the prebuilt sherpa-onnx native AAR is not bundled.
 * Constructors throw UnsatisfiedLinkError so callers degrade cleanly.
 */
class SileroVadModelConfig {
    var model: String = ""
    var windowSize: Int = 512
}

class VadModelConfig {
    var sileroVadModelConfig: SileroVadModelConfig = SileroVadModelConfig()
    var sampleRate: Int = 16000
    var numThreads: Int = 1
    var provider: String = "cpu"
}

class Vad(@Suppress("UNUSED_PARAMETER") assetManager: AssetManager?, @Suppress("UNUSED_PARAMETER") config: VadModelConfig) {
    init { throw UnsatisfiedLinkError("Local speech VAD runtime (sherpa-onnx) is not bundled in this build.") }
    fun compute(@Suppress("UNUSED_PARAMETER") samples: FloatArray): Float = 0f
    fun release() {}
}

class OfflineSenseVoiceModelConfig {
    var model: String = ""
    var language: String = "auto"
    var useInverseTextNormalization: Boolean = true
}

class OfflineModelConfig {
    var senseVoice: OfflineSenseVoiceModelConfig = OfflineSenseVoiceModelConfig()
    var tokens: String = ""
    var numThreads: Int = 2
    var provider: String = "cpu"
}

class OfflineRecognizerConfig {
    var modelConfig: OfflineModelConfig = OfflineModelConfig()
}

class OfflineRecognizerResult(val text: String = "")

class OfflineStream {
    fun acceptWaveform(@Suppress("UNUSED_PARAMETER") samples: FloatArray, @Suppress("UNUSED_PARAMETER") sampleRate: Int) {}
    fun release() {}
}

class OfflineRecognizer(@Suppress("UNUSED_PARAMETER") assetManager: AssetManager?, @Suppress("UNUSED_PARAMETER") config: OfflineRecognizerConfig) {
    init { throw UnsatisfiedLinkError("Local speech ASR runtime (sherpa-onnx) is not bundled in this build.") }
    fun createStream(): OfflineStream = OfflineStream()
    fun decode(@Suppress("UNUSED_PARAMETER") stream: OfflineStream) {}
    fun getResult(@Suppress("UNUSED_PARAMETER") stream: OfflineStream): OfflineRecognizerResult = OfflineRecognizerResult()
    fun release() {}
}

class OfflineTtsVitsModelConfig {
    var model: String = ""
    var tokens: String = ""
    var lexicon: String = ""
}

class OfflineTtsModelConfig {
    var vits: OfflineTtsVitsModelConfig = OfflineTtsVitsModelConfig()
    var numThreads: Int = 2
    var provider: String = "cpu"
}

class OfflineTtsConfig {
    var model: OfflineTtsModelConfig = OfflineTtsModelConfig()
    var maxNumSentences: Int = 1
    var ruleFsts: String = ""
}

class OfflineTts(@Suppress("UNUSED_PARAMETER") assetManager: AssetManager?, @Suppress("UNUSED_PARAMETER") config: OfflineTtsConfig) {
    init { throw UnsatisfiedLinkError("Local TTS runtime (sherpa-onnx) is not bundled in this build.") }
    fun sampleRate(): Int = 44100
    fun numSpeakers(): Int = 1
    fun generateWithCallback(
        @Suppress("UNUSED_PARAMETER") text: String,
        @Suppress("UNUSED_PARAMETER") sid: Int,
        @Suppress("UNUSED_PARAMETER") speed: Float,
        @Suppress("UNUSED_PARAMETER") callback: (FloatArray) -> Int,
    ) {}
    fun release() {}
}

class OnlineTransducerModelConfig {
    var encoder: String = ""
    var decoder: String = ""
    var joiner: String = ""
}

class OnlineModelConfig {
    var transducer: OnlineTransducerModelConfig = OnlineTransducerModelConfig()
    var tokens: String = ""
    var numThreads: Int = 1
    var provider: String = "cpu"
    var modelType: String = "zipformer2"
}

class FeatureConfig(var sampleRate: Int = 16000, var featureDim: Int = 80, var dither: Float = 0f)

class KeywordSpotterConfig {
    var featConfig: FeatureConfig = FeatureConfig()
    var modelConfig: OnlineModelConfig = OnlineModelConfig()
    var keywordsFile: String = ""
}

class KeywordSpotterResult(val keyword: String = "")

class OnlineStream {
    fun acceptWaveform(@Suppress("UNUSED_PARAMETER") samples: FloatArray, @Suppress("UNUSED_PARAMETER") sampleRate: Int) {}
    fun release() {}
}

class KeywordSpotter(@Suppress("UNUSED_PARAMETER") assetManager: AssetManager?, @Suppress("UNUSED_PARAMETER") config: KeywordSpotterConfig) {
    init { throw UnsatisfiedLinkError("Local wake-word runtime (sherpa-onnx) is not bundled in this build.") }
    fun createStream(@Suppress("UNUSED_PARAMETER") keywords: String): OnlineStream = OnlineStream()
    fun isReady(@Suppress("UNUSED_PARAMETER") stream: OnlineStream): Boolean = false
    fun decode(@Suppress("UNUSED_PARAMETER") stream: OnlineStream) {}
    fun getResult(@Suppress("UNUSED_PARAMETER") stream: OnlineStream): KeywordSpotterResult = KeywordSpotterResult()
    fun reset(@Suppress("UNUSED_PARAMETER") stream: OnlineStream) {}
    fun release() {}
}
