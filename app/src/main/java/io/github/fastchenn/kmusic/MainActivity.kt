package io.github.fastchenn.kmusic

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.fastchenn.kmusic.audio.AudioDiagnostics
import io.github.fastchenn.kmusic.audio.SourceProbe
import java.util.concurrent.Executors

@UnstableApi
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private lateinit var status: TextView
    private lateinit var title: TextView
    private lateinit var position: TextView
    private lateinit var seek: SeekBar
    private lateinit var open: Button
    private lateinit var play: Button
    private var dragging = false
    private var generation = 0
    private var active = false
    private var pendingItem: MediaItem? = null
    private val update = object : Runnable {
        override fun run() {
            if (!active) return
            val p = player
            val duration = p?.duration?.coerceAtLeast(0) ?: 0
            val now = p?.currentPosition?.coerceAtLeast(0) ?: 0
            if (!dragging) seek.progress = if (duration > 0) ((now * 1000) / duration).toInt().coerceIn(0,1000) else 0
            position.text = "${time(now)} / ${time(duration)}"
            play.text = if (p?.playWhenReady == true) "暂停" else "播放"
            status.text = AudioDiagnostics.report(this@MainActivity)
            handler.postDelayed(this,1000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,24,24,32) }
        setContentView(ScrollView(this).apply { addView(content) })
        content.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(24, insets.systemWindowInsetTop + 24, 24, insets.systemWindowInsetBottom + 32)
            insets
        }
        fun text(size: Float, value: String) = TextView(this).apply { textSize = size; text = value; setPadding(0,12,0,12); content.addView(this) }
        text(28f,"K Music")
        text(14f,"音频原型 · 本地 WAV / FLAC · 16 / 24 bit")
        title = text(18f,"选择一首本地音乐")
        open = Button(this).apply {
            text = "打开音频文件"; isEnabled = false
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }, 10)
            }
            content.addView(this)
        }
        play = Button(this).apply {
            text = "播放"; isEnabled = false
            setOnClickListener { player?.let { p ->
                if (AudioDiagnostics.error.isNotEmpty()) { title.text = "请重新选曲后播放：${AudioDiagnostics.error}"; return@let }
                if (p.playWhenReady) p.pause() else if (p.mediaItemCount > 0) { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0); p.play() }
            } }
            content.addView(this)
        }
        position = text(14f,"0:00 / 0:00")
        seek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, user: Boolean) {}
                override fun onStartTrackingTouch(bar: SeekBar?) { dragging = true }
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    player?.let { if (it.isCurrentMediaItemSeekable && it.duration > 0) it.seekTo(it.duration * progress / 1000) }
                    dragging = false
                }
            })
            content.addView(this,ViewGroup.LayoutParams(-1,-2))
        }
        status = text(13f,"正在连接播放服务…").apply { setTextIsSelectable(true) }
    }
    override fun onStart() {
        super.onStart(); active = true
        val future = MediaController.Builder(this,SessionToken(this,ComponentName(this,PlaybackService::class.java))).buildAsync()
        controllerFuture = future
        future.addListener({
            if (active && controllerFuture === future) {
                runCatching { future.get() }.onSuccess { p ->
                    player = p; open.isEnabled = true; play.isEnabled = true
                    pendingItem?.let { p.setMediaItem(it); p.prepare(); p.play(); pendingItem = null }
                    p.currentMediaItem?.mediaMetadata?.title?.let { title.text = it }
                    handler.removeCallbacks(update); handler.post(update)
                }.onFailure { status.text = "连接播放服务失败：${it.cause?.message ?: it.message}" }
            }
        }, { handler.post(it) })
    }
    override fun onStop() {
        active = false; generation++
        handler.removeCallbacks(update)
        player = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }
    override fun onDestroy() { io.shutdownNow(); super.onDestroy() }
    @Deprecated("Legacy picker callback retained for a minimal platform Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode != 10 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val token = ++generation
        title.text = "正在检查文件…"
        player?.pause()
        io.execute {
            val result = runCatching {
                val readGrant = Intent.FLAG_GRANT_READ_URI_PERMISSION
                val hasReadGrant = data.flags and readGrant != 0
                val canPersistGrant = data.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0
                if (hasReadGrant && canPersistGrant) {
                    runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                }
                val info = contentResolver.openInputStream(uri).use { SourceProbe.read(requireNotNull(it)).requireSupported() }
                var name = "本地音频"
                contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor ->
                    if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
                }
                Pair(info,name)
            }
            handler.post {
                if (isDestroyed || token != generation) return@post
                result.onSuccess { (info,name) ->
                    title.text = name
                    val item = MediaItem.Builder().setUri(uri)
                        .setMimeType(if (info.container == "FLAC") MimeTypes.AUDIO_FLAC else MimeTypes.AUDIO_WAV)
                        .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build()).build()
                    AudioDiagnostics.reset(info)
                    val p = player
                    if (p == null) pendingItem = item else { p.setMediaItem(item); p.prepare(); p.play() }
                }.onFailure { title.text = "无法播放：${it.message}"; AudioDiagnostics.error = it.message ?: "文件无效" }
            }
        }
    }
    private fun time(ms: Long): String = "%d:%02d".format(ms / 60000,(ms / 1000) % 60)
}
