package top.monkeyfans.music.data.decoder

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Integrated loudness (ITU-R BS.1770 / EBU R128) of a decoded file.
 * [gainDb] is always <= 0: ReplayGain only attenuates so it can never clip.
 */
internal data class LoudnessResult(
    val gainDb: Double,
    val peak: Double,
)

/**
 * Decodes the output file with MediaCodec and feeds 16-bit PCM into a BS.1770 meter.
 * Returns null when the format or sample rate is unsupported.
 */
internal object LoudnessAnalyzer {

    private const val TAG = "LoudnessAnalyzer"
    private const val TARGET_LUFS = -18.0
    private const val TIMEOUT_US = 10_000L
    private const val MAX_IDLE_POLLS = 3_000

    suspend fun analyze(context: Context, uri: Uri): LoudnessResult? =
        withContext(Dispatchers.IO) {
            runCatching { analyzeBlocking(context, uri) }
                .onFailure { Log.w(TAG, "loudness analysis failed", it) }
                .getOrNull()
        }

    private fun analyzeBlocking(context: Context, uri: Uri): LoudnessResult? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var inputFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = index
                    inputFormat = format
                    break
                }
            }
            val format = inputFormat ?: return null
            if (trackIndex < 0) return null
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            if (!format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            }

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var meter: LoudnessMeter? = null
            var sawOutput = false
            var inputDone = false
            var outputDone = false
            var stalled = false
            var idlePolls = 0
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                var progressed = false
                if (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val input = decoder.getInputBuffer(inputIndex)
                        if (input == null) {
                            decoder.queueInputBuffer(
                                inputIndex, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            val size = extractor.readSampleData(input, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(
                                    inputIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(
                                    inputIndex, 0, size, extractor.sampleTime, 0,
                                )
                                extractor.advance()
                            }
                        }
                        progressed = true
                    }
                }

                when (val outputIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = decoder.outputFormat
                        sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        progressed = true
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> if (outputIndex >= 0) {
                        progressed = true
                        val encoding = if (decoder.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            decoder.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        if (info.size > 0) {
                            val output = decoder.getOutputBuffer(outputIndex)
                            if (output != null) {
                                output.position(info.offset)
                                output.limit(info.offset + info.size)
                                output.order(ByteOrder.nativeOrder())
                                val activeMeter = meter
                                    ?: LoudnessMeter.create(sampleRate, channels)?.also { meter = it }
                                    ?: return null
                                when (encoding) {
                                    AudioFormat.ENCODING_PCM_16BIT -> {
                                        val samples = ShortArray(info.size / 2)
                                        output.asShortBuffer().get(samples)
                                        activeMeter.add(samples)
                                    }

                                    AudioFormat.ENCODING_PCM_FLOAT -> {
                                        val samples = FloatArray(info.size / 4)
                                        output.asFloatBuffer().get(samples)
                                        activeMeter.add(samples)
                                    }

                                    AudioFormat.ENCODING_PCM_32BIT -> {
                                        val samples = IntArray(info.size / 4)
                                        output.asIntBuffer().get(samples)
                                        activeMeter.add(samples)
                                    }

                                    else -> {
                                        Log.w(TAG, "unsupported PCM encoding $encoding")
                                        return null
                                    }
                                }
                                sawOutput = true
                            }
                        }
                        decoder.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }

                idlePolls = if (progressed) 0 else idlePolls + 1
                if (idlePolls >= MAX_IDLE_POLLS) {
                    Log.w(TAG, "decoder stalled")
                    stalled = true
                    break
                }
            }

            if (!sawOutput || stalled) return null
            return meter?.finish()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

/**
 * BS.1770-4 integrated loudness: K-weighting, 400 ms blocks with 75% overlap,
 * absolute (-70 LUFS) and relative (-10 LU) gating.
 */
private class LoudnessMeter private constructor(
    private val channels: Int,
    private val coefficients: Coeffs,
) {
    private val s1x1 = DoubleArray(channels)
    private val s1x2 = DoubleArray(channels)
    private val s1y1 = DoubleArray(channels)
    private val s1y2 = DoubleArray(channels)
    private val s2x1 = DoubleArray(channels)
    private val s2x2 = DoubleArray(channels)
    private val s2y1 = DoubleArray(channels)
    private val s2y2 = DoubleArray(channels)

    private val stepFrames = max(1, coefficients.sampleRate / 10)
    private val stepSums = DoubleArray(BLOCKS_PER_SECOND)
    private val stepCounts = IntArray(BLOCKS_PER_SECOND)
    private var stepIndex = 0
    private var validSteps = 0
    private var currentSum = 0.0
    private var currentFrames = 0
    private val blocks = ArrayList<Double>()
    private var peak = 0.0

    fun add(interleaved: ShortArray) {
        var index = 0
        repeat(interleaved.size / channels) {
            for (channel in 0 until channels) {
                addSample(interleaved[index++].toDouble() / 32768.0, channel)
            }
            endFrame()
        }
    }

    fun add(interleaved: FloatArray) {
        var index = 0
        repeat(interleaved.size / channels) {
            for (channel in 0 until channels) {
                addSample(interleaved[index++].toDouble(), channel)
            }
            endFrame()
        }
    }

    fun add(interleaved: IntArray) {
        var index = 0
        repeat(interleaved.size / channels) {
            for (channel in 0 until channels) {
                addSample(interleaved[index++].toDouble() / 2147483648.0, channel)
            }
            endFrame()
        }
    }

    private fun addSample(raw: Double, channel: Int) {
        peak = max(peak, abs(raw))
        val stage1 = coefficients.pre.b0 * raw +
                coefficients.pre.b1 * s1x1[channel] +
                coefficients.pre.b2 * s1x2[channel] -
                coefficients.pre.a1 * s1y1[channel] -
                coefficients.pre.a2 * s1y2[channel]
        s1x2[channel] = s1x1[channel]
        s1x1[channel] = raw
        s1y2[channel] = s1y1[channel]
        s1y1[channel] = stage1
        val stage2 = coefficients.rlb.b0 * stage1 +
                coefficients.rlb.b1 * s2x1[channel] +
                coefficients.rlb.b2 * s2x2[channel] -
                coefficients.rlb.a1 * s2y1[channel] -
                coefficients.rlb.a2 * s2y2[channel]
        s2x2[channel] = s2x1[channel]
        s2x1[channel] = stage1
        s2y2[channel] = s2y1[channel]
        s2y1[channel] = stage2
        currentSum += stage2 * stage2
    }

    private fun endFrame() {
        currentFrames++
        if (currentFrames >= stepFrames) {
            pushStep()
        }
    }

    fun finish(): LoudnessResult? {
        if (validSteps == BLOCKS_PER_SECOND) {
            pushStep()
        }
        if (blocks.isEmpty()) return null
        val absoluteGate = 10.0.pow((-70.0 + 0.691) / 10.0)
        val aboveAbsolute = blocks.filter { it > absoluteGate }
        if (aboveAbsolute.isEmpty()) return null
        val absoluteMean = aboveAbsolute.average()
        val relativeLufs = -0.691 + 10.0 * kotlin.math.log10(absoluteMean)
        val relativeGate = 10.0.pow((relativeLufs - 10.0 + 0.691) / 10.0)
        val gated = blocks.filter { it > absoluteGate && it > relativeGate }
        if (gated.isEmpty()) return null
        val integrated = -0.691 + 10.0 * kotlin.math.log10(gated.average())
        if (!integrated.isFinite()) return null
        val gain = min(0.0, TARGET_LUFS - integrated)
        return LoudnessResult(gain, peak)
    }

    private fun pushStep() {
        if (currentFrames == 0) return
        stepSums[stepIndex] = currentSum
        stepCounts[stepIndex] = currentFrames
        stepIndex = (stepIndex + 1) % BLOCKS_PER_SECOND
        validSteps = min(validSteps + 1, BLOCKS_PER_SECOND)
        currentSum = 0.0
        currentFrames = 0
        if (validSteps == BLOCKS_PER_SECOND) {
            var sum = 0.0
            var frames = 0
            for (index in 0 until BLOCKS_PER_SECOND) {
                sum += stepSums[index]
                frames += stepCounts[index]
            }
            if (frames > 0) {
                blocks += sum / (frames.toDouble() * channels)
            }
        }
    }

    private class Biquad(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double,
    )

    private class Coeffs(val sampleRate: Int, val pre: Biquad, val rlb: Biquad)

    companion object {
        private const val BLOCKS_PER_SECOND = 4

        private val COEFFICIENTS_48K = Coeffs(
            48000,
            Biquad(
                1.53512485958697,
                -2.69169618940638,
                1.19839281085285,
                -1.69065929318241,
                0.73248077421585,
            ),
            Biquad(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621),
        )

        private val COEFFICIENTS_44K = Coeffs(
            44100,
            Biquad(
                1.530909230099085,
                -2.65116909718453,
                1.16917852634432,
                -1.66392619058161,
                0.71345012086594,
            ),
            Biquad(1.0, -2.0, 1.0, -1.98916967362980, 0.98919903578704),
        )

        fun create(sampleRate: Int, channels: Int): LoudnessMeter? {
            if (channels !in 1..8) return null
            val coefficients = when (sampleRate) {
                48000 -> COEFFICIENTS_48K
                44100 -> COEFFICIENTS_44K
                else -> return null
            }
            return LoudnessMeter(channels, coefficients)
        }

        private const val TARGET_LUFS = -18.0
    }
}
