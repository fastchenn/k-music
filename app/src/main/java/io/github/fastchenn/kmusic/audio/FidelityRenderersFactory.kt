package io.github.fastchenn.kmusic.audio

import android.content.Context
import android.media.AudioFormat
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioSink

@UnstableApi
class FidelityRenderersFactory(
    context: Context,
    private val outputProvider: (Context) -> AudioOutputProvider = { AudioTrackAudioOutputProvider.Builder(it).build() },
) : DefaultRenderersFactory(context) {
    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
        setEnableAudioFloatOutput(true)
    }

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink {
        val provider = object : ForwardingAudioOutputProvider(outputProvider(context)) {
            override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.OutputConfig {
                val source = formatConfig.format.customData as? SourceInfo
                    ?: throw AudioOutputProvider.ConfigurationException("Missing validated source for PCM output")
                val encoding = if (source.bits == 24) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
                val channelMask = when {
                    source.channels == 2 -> AudioFormat.CHANNEL_OUT_STEREO
                    formatConfig.format.channelMask == AudioFormat.CHANNEL_OUT_FRONT_CENTER -> AudioFormat.CHANNEL_OUT_FRONT_CENTER
                    else -> AudioFormat.CHANNEL_OUT_MONO
                }
                val output = super.getOutputConfig(formatConfig)
                if (output.sampleRate != source.sampleRate || output.encoding != encoding ||
                    output.channelMask != channelMask || output.isOffload || output.isTunneling ||
                    output.usePlaybackParameters
                ) {
                    throw AudioOutputProvider.ConfigurationException(
                        "输出格式与已验证的音源不符，已停止播放。",
                    )
                }
                return output
            }
        }
        val sink = DefaultAudioSink.Builder(context)
            .setAudioOutputProvider(provider)
            .setEnableFloatOutput(true)
            .setEnableAudioOutputPlaybackParameters(false)
            .build()
        return object : ForwardingAudioSink(sink) {
            override fun configure(config: AudioSink.AudioSinkConfig) {
                val format = config.format
                val periodIndex = config.mediaPeriodId?.let { config.timeline.getIndexOfPeriod(it.periodUid) }
                val playbackSource = periodIndex?.takeIf { it != C.INDEX_UNSET }?.let {
                    val period = config.timeline.getPeriod(it, Timeline.Period())
                    config.timeline.getWindow(period.windowIndex, Timeline.Window()).mediaItem.playbackSource
                } ?: throw AudioSink.ConfigurationException("找不到此音轨对应的已验证文件，已停止播放。", format)
                val source = playbackSource.info
                playbackSource.decoded = AudioDiagnostics.pcm(format)
                val encoding = if (source.bits == 24) C.ENCODING_PCM_24BIT else C.ENCODING_PCM_16BIT
                if (format.sampleMimeType != MimeTypes.AUDIO_RAW || format.pcmEncoding != encoding ||
                    format.sampleRate != source.sampleRate || format.channelCount != source.channels ||
                    format.encoderDelay != 0 || format.encoderPadding != 0 || config.outputChannelMapping != null
                ) {
                    throw AudioSink.ConfigurationException("解码得到的 PCM 与已验证的音源不符，已停止播放。", format)
                }
                // DefaultAudioSink preserves custom data in the post-processor format, including on reroutes.
                val taggedFormat = format.buildUpon().setCustomData(source).build()
                super.configure(
                    AudioSink.AudioSinkConfig.Builder(taggedFormat)
                        .setTimeline(config.timeline)
                        .setMediaPeriodId(config.mediaPeriodId)
                        .build(),
                )
            }

            override fun setPlaybackParameters(playbackParameters: PlaybackParameters) =
                super.setPlaybackParameters(PlaybackParameters.DEFAULT)

            override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) =
                super.setSkipSilenceEnabled(false)

            override fun setVolume(volume: Float) = super.setVolume(1f)
        }
    }
}
