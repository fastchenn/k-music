package io.github.fastchenn.kmusic.audio

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackPcmTest {
    @Test
    fun wavAndFlacPreserveEverySampleAtTheAudioTrackBoundary() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val assets = instrumentation.context.assets
        val context = instrumentation.targetContext
        val capture = CapturingOutput()
        val files = mutableListOf<File>()
        lateinit var player: ExoPlayer
        instrumentation.runOnMainSync {
            player = ExoPlayer.Builder(context, FidelityRenderersFactory(context) {
                capture.wrap(AudioTrackAudioOutputProvider.Builder(it).build())
            })
                .setMediaSourceFactory(DefaultMediaSourceFactory(context, DefaultExtractorsFactory().setParseHagcMetadata(false)))
                .build()
        }
        try {
            for ((name, extension) in listOf(
                "pcm-44100-16" to "wav",
                "pcm-48000-24" to "flac",
                "pcm-44100-24" to "wav",
                "pcm-48000-16" to "flac",
            )) {
                val file = File.createTempFile("kmusic-", ".$extension", context.cacheDir)
                files.add(file)
                assets.open("pcm/$name.$extension").use { input -> file.outputStream().use { input.copyTo(it) } }
                val source = file.inputStream().use { SourceProbe.read(it).requireSupported() }
                val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setTag(PlaybackSource(source)).build()
                val reference = assets.open("pcm/$name.raw").use { it.readBytes() }

                capture.reset()
                assertNull("Playback failed for $name.$extension", play(player, item))
                assertEquals(source.sampleRate, capture.config?.sampleRate)
                if (source.bits == 16) {
                    assertEquals(C.ENCODING_PCM_16BIT, capture.config?.encoding)
                    assertArrayEquals(name, reference, capture.bytes.toByteArray())
                } else {
                    assertEquals(C.ENCODING_PCM_FLOAT, capture.config?.encoding)
                    val pcm = ByteBuffer.wrap(capture.bytes.toByteArray()).order(ByteOrder.nativeOrder())
                    assertEquals(reference.size / 3 * 4, pcm.remaining())
                    for (i in reference.indices step 3) {
                        val expected = (reference[i].toInt() and 255) or
                            ((reference[i + 1].toInt() and 255) shl 8) or (reference[i + 2].toInt() shl 16)
                        assertEquals("$name sample ${i / 3}", expected.toDouble(), pcm.float * 8388608.0, 0.0)
                    }
                }
            }

            capture.reset()
            val mismatchedSource = PlaybackSource(SourceInfo("WAV", 48000, 16, 2))
            val invalid = MediaItem.Builder().setUri(Uri.fromFile(files.first())).setTag(mismatchedSource).build()
            assertNotNull("A mismatched PCM format must fail playback", play(player, invalid))
            assertEquals("Mismatched PCM must never reach the output", 0, capture.bytes.size())
        } finally {
            instrumentation.runOnMainSync { player.release() }
            files.forEach { it.delete() }
        }
    }

    private fun play(player: ExoPlayer, item: MediaItem): PlaybackException? {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val finished = CountDownLatch(1)
        var playbackError: PlaybackException? = null
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) finished.countDown()
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error
                finished.countDown()
            }
        }
        instrumentation.runOnMainSync {
            player.addListener(listener)
            player.setMediaItem(item)
            player.prepare()
            player.play()
        }
        try {
            assertTrue("Timed out playing ${item.localConfiguration?.uri}", finished.await(15, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { player.removeListener(listener) }
        }
        return playbackError
    }

    private class CapturingOutput {
        val bytes = ByteArrayOutputStream()
        var config: AudioOutputProvider.OutputConfig? = null
            private set

        fun reset() {
            bytes.reset()
            config = null
        }

        fun wrap(provider: AudioOutputProvider): AudioOutputProvider = object : ForwardingAudioOutputProvider(provider) {
            override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
                this@CapturingOutput.config = config
                return object : ForwardingAudioOutput(super.getAudioOutput(config)) {
                    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
                        val read = buffer.duplicate()
                        val written = super.write(buffer, encodedAccessUnitCount, presentationTimeUs)
                        val consumed = ByteArray(buffer.position() - read.position())
                        read.get(consumed)
                        bytes.write(consumed)
                        return written
                    }
                }
            }
        }
    }
}
