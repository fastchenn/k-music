package io.github.fastchenn.kmusic

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.flac.FlacLibrary
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.fastchenn.kmusic.audio.AudioDiagnostics
import io.github.fastchenn.kmusic.audio.FidelityRenderersFactory
import io.github.fastchenn.kmusic.audio.SourceProbe
import java.util.concurrent.Executors

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val io = Executors.newSingleThreadExecutor()
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus = false

    override fun onCreate() {
        super.onCreate()
        check(FlacLibrary.isAvailable()) { "libFLAC JNI failed to load; refusing a silent decoder fallback" }
        val extractors = DefaultExtractorsFactory().setParseHagcMetadata(false)
        val player = ExoPlayer.Builder(this, FidelityRenderersFactory(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
                setHandleAudioBecomingNoisy(true)
                setWakeMode(C.WAKE_MODE_LOCAL)
                volume = 1f
                skipSilenceEnabled = false
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setAudioOffloadPreferences(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED).build())
                    .build()
            }
        val audioManager = getSystemService(AudioManager::class.java)
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if (change != AudioManager.AUDIOFOCUS_GAIN) player.pause()
            }, Handler(Looper.getMainLooper())).build()
        focusRequest = request
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady && !hasFocus) {
                    hasFocus = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                    if (!hasFocus) {
                        AudioDiagnostics.error = "无法获得音频焦点，已暂停；不会覆盖通话或其他优先音频。"
                        player.pause()
                    }
                } else if (!playWhenReady && hasFocus) {
                    audioManager.abandonAudioFocusRequest(request)
                    hasFocus = false
                }
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                AudioDiagnostics.decoder = decoderName + if (AudioDiagnostics.source?.container == "FLAC") "（FLAC 由 libFLAC extractor 解码）" else ""
            }
            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, config: AudioSink.AudioTrackConfig) {
                AudioDiagnostics.submitted = AudioDiagnostics.track(config)
                AudioDiagnostics.submittedEncoding = config.encoding
                val source = AudioDiagnostics.source
                if (source != null && (config.sampleRate != source.sampleRate || (source.bits == 24 && config.encoding == C.ENCODING_PCM_16BIT))) {
                    player.pause()
                    AudioDiagnostics.error = "输出提交格式发生降级，已暂停；请更换输出设备后重新选曲。"
                }
            }
            override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) { AudioDiagnostics.underruns++ }
            override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) { AudioDiagnostics.error = "${error.errorCodeName}: ${error.message}" }
        })
        val intent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(intent)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    return if ((controller.uid == Process.myUid() || controller.isTrusted)) super.onConnect(session, controller)
                    else MediaSession.ConnectionResult.reject()
                }
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> {
                    val future = SettableFuture.create<MutableList<MediaItem>>()
                    io.execute {
                        try {
                            require(controller.uid == Process.myUid()) { "只能由 K Music 打开本地文件。" }
                            require(mediaItems.size == 1) { "首版每次只打开一首本地音频。" }
                            val uri = requireNotNull(mediaItems.single().localConfiguration?.uri)
                            require(uri.scheme == "content") { "只接受系统文件选择器授权的本地文件。" }
                            val info = contentResolver.openInputStream(uri).use { SourceProbe.read(requireNotNull(it)).requireSupported() }
                            AudioDiagnostics.reset(info)
                            future.set(mediaItems)
                        } catch (e: Exception) {
                            AudioDiagnostics.error = e.message ?: "无法读取音频文件"
                            future.setException(e)
                        }
                    }
                    return future
                }
            }).build()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (session?.player?.playWhenReady != true) stopSelf()
    }
    override fun onDestroy() {
        focusRequest?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        hasFocus = false
        session?.run { player.release(); release() }
        session = null
        io.shutdownNow()
        super.onDestroy()
    }
}
