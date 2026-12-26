package io.composecast.server.sdk.render

import io.composecast.protocol.Sound
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The sounds of `modifier.sound` (T-108, ADR 0073), made here: Remote Compose's own `remoteSoundExpression` plays one
 * tone of constant loudness, always at full volume (docs/remote-compose.md, behavior 44).
 */
internal object Sounds {
    /** Hz; enough for tones up to 2 kHz, and half the size of the player's own 22050. */
    private const val SAMPLE_RATE = 11025
    private const val BITS = 16
    private const val CHANNELS = 1
    private const val HEADER_BYTES = 11
    private const val VOLUME = 0.35

    /** Seconds until the note is at full loudness; a note that starts at once clicks. */
    private const val ATTACK = 0.004

    /** How far the loudness falls until the end of the note: to `e^-FADE`. */
    private const val FADE = 4.0

    /** A note that glides [from] to [to] Hz, from [start] on for [length] seconds. */
    private class Note(val from: Double, val to: Double, val start: Double, val length: Double)

    private fun notes(sound: Sound): List<Note> = when (sound) {
        Sound.Click -> listOf(Note(1400.0, 1000.0, 0.0, 0.035))
        Sound.Pop -> listOf(Note(320.0, 760.0, 0.0, 0.11))
        Sound.Success -> listOf(Note(659.3, 659.3, 0.0, 0.16), Note(987.8, 987.8, 0.11, 0.3))
        Sound.Error -> listOf(Note(233.1, 233.1, 0.0, 0.16), Note(174.6, 164.8, 0.14, 0.28))
    }

    /** The sound in Remote Compose's `SoundData` format: a header and 16-bit little-endian samples. */
    fun data(sound: Sound): ByteArray {
        val samples = samples(notes(sound))
        val out = ByteBuffer.allocate(HEADER_BYTES + samples.size * 2)
        out.put('S'.code.toByte()).put('C'.code.toByte()).put(1)
        out.put(BITS.toByte()).put(CHANNELS.toByte()).putShort(SAMPLE_RATE.toShort()).putInt(samples.size)
        for (sample in samples) {
            val value = (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).roundToInt()
            out.put(value.toByte()).put((value shr Byte.SIZE_BITS).toByte())
        }
        return out.array()
    }

    private fun samples(notes: List<Note>): DoubleArray {
        val out = DoubleArray((notes.maxOf { it.start + it.length } * SAMPLE_RATE).roundToInt())
        for (note in notes) {
            val first = (note.start * SAMPLE_RATE).roundToInt()
            val count = min((note.length * SAMPLE_RATE).roundToInt(), out.size - first)
            var phase = 0.0
            for (i in 0 until count) {
                val done = i.toDouble() / count
                phase += 2 * PI * (note.from + (note.to - note.from) * done) / SAMPLE_RATE
                val loudness = min(1.0, i / (ATTACK * SAMPLE_RATE)) * exp(-FADE * done) * (1 - done)
                out[first + i] += sin(phase) * loudness * VOLUME
            }
        }
        return out
    }
}
