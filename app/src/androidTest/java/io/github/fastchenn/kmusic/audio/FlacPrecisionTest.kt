package androidx.media3.exoplayer.audio

import androidx.media3.decoder.flac.FlacDecoderJni
import androidx.media3.decoder.flac.FlacLibrary
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@UnstableApi
@RunWith(AndroidJUnit4::class)
class FlacPrecisionTest {
    @Test fun nativeFlacMatchesReferencePcmAcrossAllFixtureRatesAndDepths() {
        assertTrue("Packaged JNI must load; no platform fallback is allowed",FlacLibrary.isAvailable())
        val assets=InstrumentationRegistry.getInstrumentation().context.assets
        val cases=JSONArray(assets.open("pcm/manifest.json").bufferedReader().use { it.readText() })
        for (i in 0 until cases.length()) {
            val case=cases.getJSONObject(i);val name=case.getString("name")
            val expected=assets.open("pcm/$name.raw").use { it.readBytes() }
            val encoded=assets.open("pcm/$name.flac").use { it.readBytes() }
            val decoder=FlacDecoderJni()
            try {
                decoder.setData(ByteBuffer.wrap(encoded))
                val metadata=decoder.decodeStreamMetadata()
                assertEquals(case.getInt("bits"),metadata.bitsPerSample)
                assertEquals(case.getInt("rate"),metadata.sampleRate)
                val frame=ByteBuffer.allocate(metadata.maxDecodedFrameSize)
                val decoded=ByteArrayOutputStream()
                while (true) {
                    decoder.decodeSample(frame)
                    if (!frame.hasRemaining()) break
                    val bytes=ByteArray(frame.remaining());frame.get(bytes);decoded.write(bytes)
                    check(decoded.size() <= expected.size) { "Decoder emitted excess samples: $name" }
                }
                assertArrayEquals("Native PCM must match every source byte: $name",expected,decoded.toByteArray())
            } finally { decoder.release() }
        }
    }
    @Test fun media3Pcm24ToFloatConversionPreservesEveryFixtureSample() {
        val assets=InstrumentationRegistry.getInstrumentation().context.assets
        val cases=JSONArray(assets.open("pcm/manifest.json").bufferedReader().use { it.readText() })
        for (i in 0 until cases.length()) {
            val case=cases.getJSONObject(i)
            if (case.getInt("bits") != 24) continue
            val raw=assets.open("pcm/${case.getString("name")}.raw").use { it.readBytes() }
            val processor=ToFloatPcmAudioProcessor()
            processor.configure(AudioProcessor.AudioFormat(case.getInt("rate"),2,C.ENCODING_PCM_24BIT))
            processor.flush()
            val input=ByteBuffer.allocateDirect(raw.size).order(ByteOrder.nativeOrder()).put(raw)
            input.flip();processor.queueInput(input)
            val output=processor.output.order(ByteOrder.nativeOrder())
            assertEquals(raw.size / 3 * 4,output.remaining())
            for (p in raw.indices step 3) {
                val original=(raw[p].toInt() and 255) or ((raw[p+1].toInt() and 255) shl 8) or (raw[p+2].toInt() shl 16)
                val restored=(output.float.toDouble()*8388608.0).toLong()
                assertEquals("24-bit low bits must survive float representation",original.toLong(),restored)
            }
            processor.reset()
        }
    }
}
