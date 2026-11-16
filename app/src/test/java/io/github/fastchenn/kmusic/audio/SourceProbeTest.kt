package io.github.fastchenn.kmusic.audio

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SourceProbeTest {
    private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    private fun wav(bits: Int = 24, tag: Int = 1, oddChunk: Boolean = false): ByteArray {
        val fmt = le(16).putShort(tag.toShort()).putShort(2).putInt(44100)
            .putInt(44100 * 2 * bits / 8).putShort((2 * bits / 8).toShort()).putShort(bits.toShort()).array()
        val payload = ByteArrayOutputStream().apply {
            write("WAVE".toByteArray())
            if (oddChunk) { write("JUNK".toByteArray()); write(le(4).putInt(1).array()); write(byteArrayOf(7,0)) }
            write("fmt ".toByteArray()); write(le(4).putInt(fmt.size).array()); write(fmt)
            write("data".toByteArray()); write(le(4).putInt(0).array())
        }.toByteArray()
        return "RIFF".toByteArray() + le(4).putInt(payload.size).array() + payload
    }
    private fun read(bytes: ByteArray) = SourceProbe.read(ByteArrayInputStream(bytes))
    @Test fun readsPcm24WithOddMetadataWithoutResampling() {
        assertEquals(SourceInfo("WAV",44100,24,2),read(wav(oddChunk=true)).requireSupported())
    }
    @Test fun preservesPcm16Metadata() { assertEquals(16,read(wav(16)).requireSupported().bits) }
    @Test fun rejects32BitInsteadOfQuietlyLosingPrecision() {
        assertThrows(IllegalArgumentException::class.java) { read(wav(32)).requireSupported() }
    }
    @Test fun rejectsFloatWav() {
        assertThrows(IllegalArgumentException::class.java) { read(wav(32,3)) }
    }
    @Test fun rejectsTruncatedHeader() {
        assertThrows(java.io.EOFException::class.java) { read(wav().copyOf(24)) }
    }
    @Test fun rejectsOversizedMetadataBeforeAllocation() {
        val data="RIFF".toByteArray()+le(4).putInt(-1).array()+"WAVEJUNK".toByteArray()+le(4).putInt(Int.MAX_VALUE).array()
        assertThrows(IllegalArgumentException::class.java) { read(data) }
    }
    @Test fun readsFlacStreamInfoExactly() {
        val packed=(96000L shl 44) or (1L shl 41) or (23L shl 36) or 1234
        val info=ByteArray(34)
        ByteBuffer.wrap(info,10,8).putLong(packed)
        assertEquals(SourceInfo("FLAC",96000,24,2),read("fLaC".toByteArray()+byteArrayOf(128.toByte(),0,0,34)+info).requireSupported())
    }
    @Test fun rejectsInvalidFlacStreamInfoLength() {
        assertThrows(IllegalArgumentException::class.java) { read("fLaC".toByteArray()+byteArrayOf(0,0,0,33)+ByteArray(33)) }
    }
}
