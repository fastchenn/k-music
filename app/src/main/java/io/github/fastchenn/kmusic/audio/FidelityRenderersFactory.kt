package io.github.fastchenn.kmusic.audio

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

@UnstableApi
class FidelityRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
        setEnableAudioFloatOutput(true)
    }
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink {
        var expectedSource: SourceInfo? = null
        val provider = AudioTrackAudioOutputProvider.Builder(context)
            .setAudioTrackBuilderModifier { _, output ->
                expectedSource?.let { expected ->
                    require(output.sampleRate == expected.sampleRate &&
                        output.encoding == (if (expected.bits == 24) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT) &&
                        Integer.bitCount(output.channelMask) == expected.channels && !output.isOffload) {
                        "Output configuration would alter validated source; refusing AudioTrack creation"
                    }
                }
            }.build()
        val sink = DefaultAudioSink.Builder(context)
            .setAudioOutputProvider(provider)
            .setEnableFloatOutput(true)
            .setEnableAudioOutputPlaybackParameters(false)
            .build()
        return object : ForwardingAudioSink(sink) {
            override fun configure(config: AudioSink.AudioSinkConfig) {
                val format = config.format
                AudioDiagnostics.decoded = AudioDiagnostics.pcm(format)
                val source = AudioDiagnostics.source
                expectedSource = source
                if (format.pcmEncoding !in setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_FLOAT)) {
                    throw AudioSink.ConfigurationException("Unsupported PCM representation; refusing implicit precision loss", format)
                }
                if (source != null && (format.sampleRate != source.sampleRate || format.channelCount != source.channels ||
                    (source.bits == 24 && format.pcmEncoding == C.ENCODING_PCM_16BIT))) {
                    throw AudioSink.ConfigurationException("Decoded PCM disagrees with validated source; refusing playback", format)
                }
                super.configure(config)
            }
        }
    }
}
