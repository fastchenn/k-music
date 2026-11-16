package io.github.fastchenn.kmusic.audio

import java.io.EOFException
import java.io.InputStream

/** Container metadata only. It does not prove decoder or hardware output fidelity. */
data class SourceInfo(val container: String, val sampleRate: Int, val bits: Int, val channels: Int) {
    fun requireSupported(): SourceInfo {
        require(bits == 16 || bits == 24) { "首版仅接受 16/24 bit 整数 PCM；此文件为 $bits bit，已停止，避免静默降精度。" }
        require(channels in 1..2) { "首版仅支持单声道或双声道，已停止，避免隐式混音。" }
        require(sampleRate in 8000..192000) { "首版支持 8–192 kHz，当前为 $sampleRate Hz。" }
        return this
    }
    fun description() = "$container · $sampleRate Hz · $bits bit · $channels 声道"
}

object SourceProbe {
    private const val HEADER_BUDGET = 16L * 1024 * 1024

    fun read(input: InputStream): SourceInfo {
        val magic = input.exact(4)
        return when (String(magic, Charsets.US_ASCII)) {
            "fLaC" -> flac(input)
            "RIFF" -> wav(input)
            else -> throw IllegalArgumentException("首版只支持原生 FLAC 和 RIFF/WAV 文件；不支持的容器已停止。")
        }
    }

    private fun flac(input: InputStream): SourceInfo {
        val header = input.exact(4)
        require(header[0].toInt() and 0x7f == 0) { "FLAC 缺少首个 STREAMINFO 块。" }
        val size = ((header[1].toInt() and 255) shl 16) or ((header[2].toInt() and 255) shl 8) or (header[3].toInt() and 255)
        require(size == 34) { "FLAC STREAMINFO 长度无效。" }
        val data = input.exact(size)
        var packed = 0L
        for (i in 10..17) packed = (packed shl 8) or (data[i].toLong() and 255)
        val rate = (packed ushr 44).toInt()
        val channels = ((packed ushr 41) and 7).toInt() + 1
        val bits = ((packed ushr 36) and 31).toInt() + 1
        require(rate > 0) { "FLAC 采样率无效。" }
        return SourceInfo("FLAC", rate, bits, channels)
    }

    private fun wav(input: InputStream): SourceInfo {
        input.exact(4) // RIFF size; chunk lengths are bounded separately.
        require(input.exact(4).contentEquals("WAVE".toByteArray())) { "RIFF 文件不是 WAVE。" }
        var scanned = 12L
        while (scanned < HEADER_BUDGET) {
            val chunk = input.exact(8)
            val name = String(chunk, 0, 4, Charsets.US_ASCII)
            val size = chunk.u32(4)
            scanned += 8
            require(size <= HEADER_BUDGET - scanned) { "WAV 头部过大，无法可靠解析。" }
            if (name == "fmt ") {
                require(size in 16..65536) { "WAV fmt 块长度无效。" }
                val fmt = input.exact(size.toInt())
                val tag = fmt.u16(0)
                val channels = fmt.u16(2)
                val rateLong = fmt.u32(4)
                require(rateLong in 1..Int.MAX_VALUE.toLong()) { "WAV 采样率无效。" }
                val bits = fmt.u16(14)
                require(bits > 0 && bits % 8 == 0) { "WAV 采样位宽无效。" }
                require(fmt.u16(12) == channels * (bits / 8)) { "WAV blockAlign 与声道/位宽不一致。" }
                require(fmt.u32(8) == rateLong * fmt.u16(12)) { "WAV byteRate 无效。" }
                if (tag == 0xfffe) {
                    require(fmt.size >= 40 && fmt.u16(16) >= 22) { "WAV extensible 头部被截断。" }
                    require(fmt.u16(18) == bits) { "首版暂不支持容器位宽与有效位深不同的 WAV。" }
                    val pcmGuid = byteArrayOf(1,0,0,0,0,0,16,0,128.toByte(),0,0,170.toByte(),0,56,155.toByte(),113)
                    require(fmt.copyOfRange(24,40).contentEquals(pcmGuid)) { "首版仅支持整数 PCM WAV。" }
                    val mask = fmt.u32(20)
                    require(mask == 0L || mask == (if (channels == 1) 4L else 3L)) { "不支持此 WAV 声道布局。" }
                } else require(tag == 1) { "首版仅支持整数 PCM WAV；浮点及压缩 WAV 已停止。" }
                return SourceInfo("WAV", rateLong.toInt(), bits, channels)
            }
            require(name != "data") { "WAV 在 fmt 之前出现 data 块。" }
            input.skipExactly(size + (size and 1))
            scanned += size + (size and 1)
        }
        error("未在允许的头部范围内找到 WAV fmt 块。")
    }

    private fun InputStream.exact(size: Int): ByteArray {
        val out = ByteArray(size)
        var n = 0
        while (n < size) {
            val read = read(out, n, size - n)
            if (read < 0) throw EOFException("文件头部被截断。")
            if (read == 0) { val b = read(); if (b < 0) throw EOFException(); out[n++] = b.toByte() }
            else n += read
        }
        return out
    }
    private fun InputStream.skipExactly(size: Long) {
        var left = size
        while (left > 0) {
            val skipped = skip(left)
            if (skipped > 0) left -= skipped
            else { if (read() < 0) throw EOFException("WAV 块被截断。"); left-- }
        }
    }
    private fun ByteArray.u16(p: Int) = (this[p].toInt() and 255) or ((this[p+1].toInt() and 255) shl 8)
    private fun ByteArray.u32(p: Int): Long = (0..3).fold(0L) { a, i -> a or ((this[p+i].toLong() and 255) shl (8*i)) }
}
