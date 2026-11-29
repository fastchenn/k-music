package io.github.fastchenn.kmusic.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink

internal class PlaybackSource(val info: SourceInfo) {
    @Volatile var decoded = "等待解码"
    @Volatile var submitted = "等待输出"
    @Volatile var decoder = if (info.container == "FLAC") "libFLAC extractor" else "WAV PCM"
    @Volatile var underruns = 0
}

@get:UnstableApi
internal val MediaItem?.playbackSource: PlaybackSource?
    get() = this?.localConfiguration?.tag as? PlaybackSource

@UnstableApi
object AudioDiagnostics {
    @Volatile internal var source: PlaybackSource? = null
    @Volatile var error = ""

    fun pcm(format: Format): String = "${format.sampleRate} Hz · ${encoding(format.pcmEncoding)} · ${format.channelCount} 声道"
    fun track(config: AudioSink.AudioTrackConfig): String =
        "${config.sampleRate} Hz · ${encoding(config.encoding)} · channelMask=${config.channelConfig} · offload=${config.offload}"
    fun encoding(value: Int): String = when (value) {
        C.ENCODING_PCM_16BIT -> "PCM16"
        C.ENCODING_PCM_24BIT -> "PCM24"
        C.ENCODING_PCM_32BIT -> "PCM32"
        C.ENCODING_PCM_FLOAT -> "float32"
        else -> "encoding=$value"
    }
    fun report(context: Context): String = buildString {
        val current = source
        appendLine("文件参数：${current?.info?.description() ?: "未选择文件"}")
        appendLine("解码器：${current?.decoder ?: "尚未初始化"}")
        appendLine("送入 AudioSink 的 PCM：${current?.decoded ?: "尚未收到 PCM"}")
        appendLine("AudioTrack 提交配置：${current?.submitted ?: "尚未初始化"}")
        appendLine("应用增益 1.0 · 速度 1.0 · EQ/音量统一/跳过静音关闭")
        appendLine("24 bit 使用 float32 表示；未验证硬件最终输出。")
        appendLine("缓冲欠载：${current?.underruns ?: 0}")
        appendLine("\n输出证据：普通系统路径，端到端 bit-perfect 未验证。")
        appendLine("实际 DAC 采样率/位深：未知（不能由文件或提交配置推断）。")
        appendLine("\n${devices(context)}")
        if (error.isNotEmpty()) appendLine("\n错误：$error")
    }
    private fun devices(context: Context): String {
        val manager = context.getSystemService(AudioManager::class.java)
        return runCatching {
            val devices = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            buildString {
                appendLine("已连接输出设备（不代表当前活动路由）：")
                for (device in devices) {
                    appendLine("• ${device.productName} · type=${device.type}")
                    if (device.type in setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET)) {
                        if (Build.VERSION.SDK_INT >= 34) appendLine(usbCapabilities(manager, device))
                        else appendLine("  Android 14 以下，无官方 USB bit-perfect API；本版未集成独立 USB 驱动。")
                    }
                }
            }
        }.getOrElse { "设备能力查询失败：${it.javaClass.simpleName}；不作 bit-perfect 判断。" }
    }
    @RequiresApi(34)
    private fun usbCapabilities(manager: AudioManager, device: AudioDeviceInfo): String {
        val attrs = manager.getSupportedMixerAttributes(device)
            .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
        return if (attrs.isEmpty()) "  系统未报告 bit-perfect 能力。"
        else "  系统报告 ${attrs.size} 个 bit-perfect 配置；本版仅查询，尚未启用或验证。"
    }
}
