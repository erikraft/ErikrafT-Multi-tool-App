package com.erikraft.tool.sstv

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal const val MAX_WAV_BYTES = 50 * 1024 * 1024

internal object NativeSstvCodec {
    private const val RATE = 22050
    private const val W = 320
    private const val H = 256
    private data class Mode(val name: String, val scan: Double) {
        val pixel = scan / W
        val line = 0.004862 + 0.000572 + 3 * (0.000572 + scan)
    }
    private val modes = mapOf(44 to Mode("Martin 1", 0.146432), 40 to Mode("Martin 2", 0.073216))

    fun encode(bitmap: Bitmap, vis: Int): ByteArray {
        val mode = modes[vis] ?: error("Unsupported SSTV mode")
        val scaled = Bitmap.createScaledBitmap(bitmap, W, H, true)
        val pixels = IntArray(W * H)
        scaled.getPixels(pixels, 0, W, 0, 0, W, H)
        val writer = ToneWriter(RATE)
        writer.tone(1900.0, 0.3); writer.tone(1200.0, 0.01)
        writer.tone(1900.0, 0.3); writer.tone(1200.0, 0.03)
        var parity = 0
        for (bit in 0..6) {
            val value = (vis shr bit) and 1
            parity = parity xor value
            writer.tone(if (value == 1) 1100.0 else 1300.0, 0.03)
        }
        writer.tone(if (parity == 1) 1100.0 else 1300.0, 0.03)
        writer.tone(1200.0, 0.03)
        for (y in 0 until H) {
            writer.tone(1200.0, 0.004862); writer.tone(1500.0, 0.000572)
            for (channel in intArrayOf(1, 2, 0)) {
                for (x in 0 until W) {
                    val color = pixels[y * W + x]
                    val value = when (channel) { 0 -> Color.red(color); 1 -> Color.green(color); else -> Color.blue(color) }
                    writer.tone(1500.0 + value / 255.0 * 800.0, mode.pixel)
                }
                writer.tone(1500.0, 0.000572)
            }
        }
        if (scaled !== bitmap) scaled.recycle()
        return writer.toWav()
    }

    fun decode(bytes: ByteArray): Pair<Bitmap, String> {
        require(bytes.size <= MAX_WAV_BYTES) { "WAV file exceeds the 50 MB offline decoding limit." }
        require(bytes.size >= 44 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "Choose a PCM WAV file." }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var p = 12; var fmt = 0; var channels = 0; var rate = 0; var bits = 0; var dataAt = -1; var dataSize = 0
        while (p <= bytes.size - 8) {
            val id = String(bytes, p, 4, Charsets.US_ASCII)
            val sizeLong = b.getInt(p + 4).toLong() and 0xFFFF_FFFFL
            val bodyLong = p.toLong() + 8L
            val remaining = bytes.size.toLong() - bodyLong
            require(sizeLong <= remaining) { "Truncated WAV chunk." }
            val size = sizeLong.toInt()
            val body = bodyLong.toInt()
            if (id == "fmt " && size >= 16) {
                fmt = b.getShort(body).toInt() and 65535
                channels = b.getShort(body + 2).toInt() and 65535
                rate = b.getInt(body + 4)
                bits = b.getShort(body + 14).toInt() and 65535
            }
            if (id == "data") { dataAt = body; dataSize = size; break }
            val next = bodyLong + sizeLong + (sizeLong and 1L)
            require(next <= bytes.size.toLong()) { "Truncated WAV chunk padding." }
            p = next.toInt()
        }
        require(fmt == 1 && bits == 16 && channels in 1..2 && rate in 8000..96000 && dataAt >= 0) { "Decoder accepts 16-bit PCM WAV (mono/stereo, 8–96 kHz)." }
        require(dataSize % (2 * channels) == 0) { "WAV data contains an incomplete PCM frame." }
        val count = dataSize / (2 * channels)
        val audio = FloatArray(count)
        for (i in 0 until count) {
            var sum = 0
            for (c in 0 until channels) sum += b.getShort(dataAt + (i * channels + c) * 2).toInt()
            audio[i] = sum.toFloat() / channels / 32768f
        }
        fun peak(start: Int, length: Int, low: Double, high: Double): Double {
            if (start < 0 || length < 16 || start.toLong() + length > audio.size) return Double.NaN
            val weighted = DoubleArray(length) { index ->
                audio[start + index] * 0.5 * (1 - cos(2 * PI * index / (length - 1)))
            }
            fun powerAt(frequency: Double): Double {
                val coefficient = 2 * cos(2 * PI * frequency / rate)
                var q1 = 0.0
                var q2 = 0.0
                for (sample in weighted) {
                    val q0 = coefficient * q1 - q2 + sample
                    q2 = q1
                    q1 = q0
                }
                return q1 * q1 + q2 * q2 - coefficient * q1 * q2
            }
            val ratio = (sqrt(5.0) - 1.0) / 2.0
            var left = low
            var right = high
            var x1 = right - ratio * (right - left)
            var x2 = left + ratio * (right - left)
            var p1 = powerAt(x1)
            var p2 = powerAt(x2)
            repeat(18) {
                if (p1 < p2) {
                    left = x1
                    x1 = x2
                    p1 = p2
                    x2 = left + ratio * (right - left)
                    p2 = powerAt(x2)
                } else {
                    right = x2
                    x2 = x1
                    p2 = p1
                    x1 = right - ratio * (right - left)
                    p1 = powerAt(x1)
                }
            }
            return (left + right) / 2.0
        }
        val probe = max(32, (rate * 0.005).roundToInt())
        val headerSize = (rate * 0.64).roundToInt()
        fun headerMatches(candidate: Int, broad: Boolean): Boolean {
            val a = peak(candidate + (rate * 0.15).roundToInt(), probe, 1750.0, 2050.0)
            val c = peak(candidate + (rate * 0.3025).roundToInt(), probe, 1050.0, 1350.0)
            val d = peak(candidate + (rate * 0.315).roundToInt(), probe, 1750.0, 2050.0)
            val e = peak(candidate + (rate * 0.615).roundToInt(), probe, 1050.0, 1350.0)
            return if (broad) {
                a in 1780.0..2020.0 && c in 1080.0..1320.0 && d in 1780.0..2020.0 && e in 1080.0..1320.0
            } else {
                a in 1835.0..1965.0 && c in 1115.0..1285.0 && d in 1835.0..1965.0 && e in 1115.0..1285.0
            }
        }
        val transitionLength = max(32, (rate * 0.0025).roundToInt())
        val transitionOffsets = intArrayOf(
            (rate * 0.300).roundToInt(),
            (rate * 0.310).roundToInt(),
            (rate * 0.610).roundToInt(),
        )
        val beforeTransitionFrequencies = doubleArrayOf(1900.0, 1200.0, 1900.0)
        val afterTransitionFrequencies = doubleArrayOf(1200.0, 1900.0, 1200.0)

        fun tonePower(start: Int, frequency: Double): Double {
            if (start < 0 || start.toLong() + transitionLength > audio.size) return 0.0
            val coefficient = 2 * cos(2 * PI * frequency / rate)
            var q1 = 0.0
            var q2 = 0.0
            for (index in 0 until transitionLength) {
                val weight = 0.5 * (1 - cos(2 * PI * index / (transitionLength - 1)))
                val q0 = coefficient * q1 - q2 + audio[start + index] * weight
                q2 = q1
                q1 = q0
            }
            return (q1 * q1 + q2 * q2 - coefficient * q1 * q2).coerceAtLeast(0.0)
        }

        fun transitionScore(candidate: Int): Double {
            var score = 0.0
            for (index in transitionOffsets.indices) {
                val boundary = candidate + transitionOffsets[index]
                score += tonePower(
                    boundary - transitionLength,
                    beforeTransitionFrequencies[index],
                )
                score += tonePower(
                    boundary,
                    afterTransitionFrequencies[index],
                )
            }
            return score
        }

        var headerEnd = -1
        var offset = 0
        val lastOffset = min(audio.size - headerSize, rate * 60)
        val coarseStep = max(1, (rate * 0.001).roundToInt())
        while (offset <= lastOffset) {
            if (headerMatches(offset, broad = true)) {
                val refineStart = max(0, offset - coarseStep)
                val refineEnd = min(lastOffset, offset + coarseStep)
                var bestOffset = -1
                var bestScore = Double.NEGATIVE_INFINITY
                for (candidate in refineStart..refineEnd) {
                    if (!headerMatches(candidate, broad = false)) continue
                    val score = transitionScore(candidate)
                    if (score > bestScore) {
                        bestScore = score
                        bestOffset = candidate
                    }
                }
                if (bestOffset >= 0) {
                    headerEnd = bestOffset + headerSize
                    break
                }
            }
            offset += coarseStep
        }
        require(headerEnd >= 0) { "SSTV header not found." }
        val bitSize = (rate * 0.03).roundToInt()
        var vis = 0; var parity = 0
        for (bit in 0..7) {
            val hz = peak(headerEnd + bit * bitSize + (bitSize * 0.1).roundToInt(), (bitSize * 0.8).roundToInt(), 1000.0, 1400.0)
            require(hz.isFinite()) { "Invalid SSTV VIS header." }
            val value = if (hz <= 1200.0) 1 else 0
            parity = parity xor value
            if (bit < 7 && value == 1) vis = vis or (1 shl bit)
        }
        require(parity == 0) { "Invalid SSTV parity." }
        val mode = modes[vis] ?: error("Unsupported VIS code " + vis + ". Native decoder supports Martin 1 and Martin 2.")
        val imageStart = headerEnd + bitSize * 9
        val chanOffsets = doubleArrayOf(0.005434, 0.005434 + mode.scan + 0.000572, 0.005434 + 2 * (mode.scan + 0.000572))
        val window = max(24, (mode.pixel * 4.5 * rate).roundToInt())
        val lastLineStart = imageStart.toLong() + ((H - 1) * mode.line * rate).roundToInt()
        val lastPixelCenter = lastLineStart + ((chanOffsets[2] + (W - 1) * mode.pixel) * rate).roundToInt()
        val requiredScanEnd = lastPixelCenter + (window + 1L) / 2L
        require(requiredScanEnd <= audio.size.toLong()) {
            "WAV recording is missing samples required for the complete SSTV image scan."
        }
        val pixels = IntArray(W * H) { Color.BLACK }
        val channelsOut = Array(3) { IntArray(W) }
        for (y in 0 until H) {
            val lineStart = imageStart + (y * mode.line * rate).roundToInt()
            for (ch in 0..2) for (x in 0 until W) {
                val center = lineStart + ( (chanOffsets[ch] + x * mode.pixel) * rate).roundToInt()
                val start = center - window / 2
                val hz = peak(start, window, 1400.0, 2400.0)
                channelsOut[ch][x] = if (hz.isFinite()) ((hz - 1500) / 3.1372549).roundToInt().coerceIn(0, 255) else 0
            }
            for (x in 0 until W) pixels[y * W + x] = Color.rgb(channelsOut[2][x], channelsOut[0][x], channelsOut[1][x])
        }
        return Bitmap.createBitmap(pixels, W, H, Bitmap.Config.ARGB_8888) to mode.name
    }
    private class ToneWriter(private val rate: Int) {
        private var samples = ShortArray(rate * 4)
        private var size = 0
        private var elapsedSeconds = 0.0
        private var phase = 0.0

        fun tone(frequency: Double, seconds: Double) {
            elapsedSeconds += seconds
            val endpoint = (elapsedSeconds * rate).roundToInt()
            val count = (endpoint - size).coerceAtLeast(0)
            val needed = size + count
            if (needed > samples.size) {
                var capacity = samples.size
                require(needed <= rate * 180) { "SSTV transmission exceeds the supported duration." }
                while (capacity < needed) capacity = (capacity * 2).coerceAtMost(rate * 180)
                require(capacity >= needed) { "SSTV transmission exceeds the supported duration." }
                samples = samples.copyOf(capacity)
            }
            val increment = 2.0 * PI * frequency / rate
            repeat(count) {
                samples[size++] = (sin(phase) * 0.72 * Short.MAX_VALUE).roundToInt().toShort()
                phase += increment
                if (phase >= 2.0 * PI) phase -= 2.0 * PI
            }
        }

        fun toWav(): ByteArray {
            val dataSize = size * 2
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()); header.putInt(36 + dataSize); header.put("WAVE".toByteArray())
            header.put("fmt ".toByteArray()); header.putInt(16); header.putShort(1); header.putShort(1)
            header.putInt(rate); header.putInt(rate * 2); header.putShort(2); header.putShort(16)
            header.put("data".toByteArray()); header.putInt(dataSize)
            val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (index in 0 until size) pcm.putShort(samples[index])
            return ByteArrayOutputStream(44 + dataSize).apply {
                write(header.array())
                write(pcm.array())
            }.toByteArray()
        }
    }

}