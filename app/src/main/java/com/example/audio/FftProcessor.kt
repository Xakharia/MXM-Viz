package com.example.audio

import com.example.model.AudioAnalysisFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class FftProcessor(private val fftSize: Int = 1024, private val sampleRate: Int = 44100) {
    private val real = FloatArray(fftSize)
    private val imag = FloatArray(fftSize)
    private val window = FloatArray(fftSize) { i ->
        (0.5f * (1f - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }

    private class FluxHistoryRing(capacity: Int = 36) {
        private val buffer = FloatArray(capacity)
        private var index = 0
        private var count = 0
        private var runningSum = 0f

        fun mean(): Float = if (count == 0) 0f else runningSum / count

        fun push(value: Float) {
            if (count < buffer.size) {
                buffer[index] = value
                runningSum += value
                count++
            } else {
                runningSum -= buffer[index]
                buffer[index] = value
                runningSum += value
            }
            index = (index + 1) % buffer.size
        }
    }

    private class SignalPathState(initialHalfSize: Int) {
        var prevMagnitudes = FloatArray(initialHalfSize)
        val smoothedSpectrum = FloatArray(64)
        val fluxHistory = FloatArray(24)
        var fluxIndex = 0
        var beatEnvelope = 0f
        var lastBeatMs = -10_000L

        val kickHistory = FluxHistoryRing(36)
        val snareHistory = FluxHistoryRing(36)
        val hatHistory = FluxHistoryRing(36)
        var lastKickMs = -10_000L
        var lastSnareMs = -10_000L
        var lastHatMs = -10_000L
        var kickEnv = 0f
        var snareEnv = 0f
        var hatEnv = 0f
        var kickCount = 0
        var snareCount = 0
        var hatCount = 0
        var lastFrameMs = -1L

        fun ensurePrevSize(half: Int) {
            if (prevMagnitudes.size < half) {
                prevMagnitudes = FloatArray(half)
            }
        }
    }

    private val pcmState = SignalPathState(fftSize / 2)
    private val fftBytesState = SignalPathState(fftSize / 2)

    private val bandBinRanges: Array<IntRange> = Array(64) { band ->
        val minFreq = 40.0
        val maxFreq = 16500.0
        val fStart = minFreq * (maxFreq / minFreq).pow(band / 64.0)
        val fEnd = minFreq * (maxFreq / minFreq).pow((band + 1) / 64.0)
        val binHz = sampleRate.toDouble() / fftSize
        val startBin = (fStart / binHz).toInt().coerceIn(1, fftSize / 2 - 1)
        val endBin = (fEnd / binHz).toInt().coerceIn(startBin, fftSize / 2 - 1)
        startBin..endBin
    }

    fun processPcm16(
        pcm: ShortArray,
        length: Int,
        sensitivity: Float = 1.0f,
        frequencyTilt: Float = 0f,
        drumSensitivity: Float = 1.0f,
        nowMs: Long = System.currentTimeMillis()
    ): AudioAnalysisFrame = processInterleavedPcm16(
        pcm = pcm,
        length = length,
        channels = 1,
        sensitivity = sensitivity,
        frequencyTilt = frequencyTilt,
        drumSensitivity = drumSensitivity,
        nowMs = nowMs
    )

    fun processInterleavedPcm16(
        pcm: ShortArray,
        length: Int,
        channels: Int = 1,
        sensitivity: Float = 1.0f,
        frequencyTilt: Float = 0f,
        drumSensitivity: Float = 1.0f,
        nowMs: Long = System.currentTimeMillis()
    ): AudioAnalysisFrame {
        val ch = channels.coerceAtLeast(1)
        val safeLen = length.coerceIn(0, pcm.size)
        val frameCount = (safeLen / ch).coerceAtMost(fftSize)

        var sumSq = 0.0
        var leftSumSq = 0.0
        var rightSumSq = 0.0
        var peak = 1e-6f
        var leftPeak = 1e-6f
        var rightPeak = 1e-6f

        for (i in 0 until fftSize) {
            val monoSample: Float
            if (i < frameCount) {
                if (ch >= 2) {
                    val l = pcm[i * ch] / 32768f
                    val r = pcm[i * ch + 1] / 32768f
                    val absL = kotlin.math.abs(l)
                    val absR = kotlin.math.abs(r)
                    if (absL > leftPeak) leftPeak = absL
                    if (absR > rightPeak) rightPeak = absR
                    leftSumSq += l * l
                    rightSumSq += r * r
                    monoSample = (l + r) * 0.5f
                    val maxCh = if (absL > absR) absL else absR
                    if (maxCh > peak) peak = maxCh
                } else {
                    monoSample = pcm[i] / 32768f
                    val absM = kotlin.math.abs(monoSample)
                    if (absM > peak) peak = absM
                    leftPeak = peak
                    rightPeak = peak
                    leftSumSq += monoSample * monoSample
                    rightSumSq += monoSample * monoSample
                }
            } else {
                monoSample = 0f
            }
            sumSq += monoSample * monoSample
            real[i] = monoSample * window[i]
            imag[i] = 0f
        }

        val activeSamples = frameCount.coerceAtLeast(1)
        val rms = sqrt(sumSq / activeSamples).toFloat().coerceIn(0f, 1f)
        val leftRms = sqrt(leftSumSq / activeSamples).toFloat().coerceIn(0f, 1f)
        val rightRms = sqrt(rightSumSq / activeSamples).toFloat().coerceIn(0f, 1f)

        val peakDb = (20f * log10(peak.coerceAtLeast(1e-5f))).coerceIn(-60f, 0f)
        val isTrueStereo = ch >= 2
        val leftDb = if (isTrueStereo) {
            (20f * log10(leftPeak.coerceAtLeast(1e-5f))).coerceIn(-60f, 0f)
        } else {
            peakDb
        }
        val rightDb = if (isTrueStereo) {
            (20f * log10(rightPeak.coerceAtLeast(1e-5f))).coerceIn(-60f, 0f)
        } else {
            peakDb
        }

        val monoRmsDb = (20f * log10(rms.coerceAtLeast(1e-5f))).coerceIn(-60f, 0f).coerceAtMost(peakDb)
        val leftRmsDb = if (isTrueStereo) {
            (20f * log10(leftRms.coerceAtLeast(1e-5f))).coerceIn(-60f, 0f).coerceAtMost(leftDb)
        } else {
            monoRmsDb
        }
        val rightRmsDb = if (isTrueStereo) {
            (20f * log10(rightRms.coerceAtLeast(1e-5f))).coerceIn(-60f, 0f).coerceAtMost(rightDb)
        } else {
            monoRmsDb
        }

        val waveform = FloatArray(128) { idx ->
            if (frameCount <= 0) 0f
            else {
                val srcFrame = (idx * frameCount) / 128
                if (ch >= 2) {
                    val base = srcFrame * ch
                    ((pcm[base] / 32768f) + (pcm[base + 1] / 32768f)) * 0.5f
                } else {
                    pcm[srcFrame] / 32768f
                }
            }
        }

        fftInPlace(real, imag)

        val half = fftSize / 2
        val state = pcmState
        state.ensurePrevSize(half)
        var spectralFlux = 0f
        val magnitudes = FloatArray(half)
        for (i in 1 until half) {
            val mag = sqrt(real[i] * real[i] + imag[i] * imag[i]) / (fftSize * 0.25f)
            magnitudes[i] = mag
            val diff = mag - state.prevMagnitudes[i]
            if (diff > 0f) spectralFlux += diff
        }

        val binHz = sampleRate.toFloat() / fftSize.toFloat()
        updateDrumDetectors(
            state = state,
            magnitudes = magnitudes,
            half = half,
            binHz = binHz,
            signalEnergy = rms,
            drumSensitivity = drumSensitivity,
            nowMs = nowMs,
            kickNoiseFloor = 0.032f,
            snareNoiseFloor = 0.024f,
            hatNoiseFloor = 0.018f
        )

        for (i in 1 until half) {
            state.prevMagnitudes[i] = magnitudes[i]
        }

        state.fluxHistory[state.fluxIndex] = spectralFlux
        state.fluxIndex = (state.fluxIndex + 1) % state.fluxHistory.size
        val avgFlux = state.fluxHistory.average().toFloat().coerceAtLeast(0.05f)
        if (nowMs < state.lastBeatMs) state.lastBeatMs = nowMs - 200L
        val isBeat = spectralFlux > avgFlux * 1.48f && rms > 0.03f && (nowMs - state.lastBeatMs > 170L)
        if (isBeat) {
            state.lastBeatMs = nowMs
            state.beatEnvelope = 1f
        } else {
            state.beatEnvelope = (state.beatEnvelope * 0.86f).coerceAtLeast(0f)
        }

        val outSpectrum = FloatArray(64)
        for (b in 0 until 64) {
            var bandMax = 0f
            for (bin in bandBinRanges[b]) {
                if (magnitudes[bin] > bandMax) bandMax = magnitudes[bin]
            }
            val tiltFactor = 1f + frequencyTilt * ((b - 32f) / 32f) * 0.55f
            val scaled = (ln(1f + bandMax * 18f * sensitivity * tiltFactor) / ln(1f + 18f))
                .coerceIn(0f, 1.35f)
            val prev = state.smoothedSpectrum[b]
            val smooth = if (scaled > prev) prev + (scaled - prev) * 0.55f else prev * 0.84f + scaled * 0.16f
            state.smoothedSpectrum[b] = smooth
            outSpectrum[b] = smooth.coerceIn(0f, 1f)
        }

        val bass = averageRange(outSpectrum, 0, 12)
        val mid = averageRange(outSpectrum, 12, 40)
        val treble = averageRange(outSpectrum, 40, 64)
        val vocal = computeBandEnergyNormalized(magnitudes, half, binHz, 300f, 3000f, sensitivity, gain = 14f)

        return AudioAnalysisFrame(
            spectrum = outSpectrum,
            waveform = waveform,
            bass = bass,
            mid = mid,
            treble = treble,
            rms = (rms * 2.2f * sensitivity).coerceIn(0f, 1f),
            beatIntensity = state.beatEnvelope,
            isBeat = isBeat,
            peakDb = peakDb,
            leftDb = leftDb,
            rightDb = rightDb,
            leftLevel = dbToMeterLevel(leftDb),
            rightLevel = dbToMeterLevel(rightDb),
            rmsDb = monoRmsDb,
            leftRmsDb = leftRmsDb,
            rightRmsDb = rightRmsDb,
            leftRmsLevel = dbToMeterLevel(leftRmsDb),
            rightRmsLevel = dbToMeterLevel(rightRmsDb),
            isTrueStereo = isTrueStereo,
            kick = state.kickEnv,
            snare = state.snareEnv,
            hat = state.hatEnv,
            vocal = vocal,
            kickCount = state.kickCount,
            snareCount = state.snareCount,
            hatCount = state.hatCount,
            timestampMs = nowMs
        )
    }

    fun processFftBytes(
        fftBytes: ByteArray,
        waveformBytes: ByteArray?,
        sensitivity: Float = 1.0f,
        frequencyTilt: Float = 0f,
        measuredPeakDb: Float? = null,
        measuredRmsDb: Float? = null,
        sampleRateHz: Float = sampleRate.toFloat(),
        fftCaptureSize: Int = fftBytes.size,
        drumSensitivity: Float = 1.0f,
        nowMs: Long = System.currentTimeMillis()
    ): AudioAnalysisFrame {
        val n = fftBytes.size / 2
        val half = n.coerceAtLeast(2)
        val state = fftBytesState
        state.ensurePrevSize(half)
        var spectralFlux = 0f
        var magEnergySumSq = 0f
        val magnitudes = FloatArray(half)
        for (k in 1 until half) {
            val re = fftBytes[2 * k].toInt()
            val im = fftBytes[2 * k + 1].toInt()
            val mag = sqrt((re * re + im * im).toFloat()) / 128f
            magnitudes[k] = mag
            magEnergySumSq += mag * mag
            val diff = mag - state.prevMagnitudes[k]
            if (diff > 0f) spectralFlux += diff
        }

        val effectiveCapture = fftCaptureSize.coerceAtLeast(fftBytes.size).coerceAtLeast(4)
        val binHz = sampleRateHz.coerceAtLeast(8000f) / effectiveCapture.toFloat()

        val outSpectrum = FloatArray(64)
        for (b in 0 until 64) {
            val k = ((b / 63f).pow(1.45f) * (half - 2)).toInt().coerceIn(1, half - 1)
            val tiltFactor = 1f + frequencyTilt * ((b - 32f) / 32f) * 0.55f
            val valNorm = (ln(1f + magnitudes[k] * 14f * sensitivity * tiltFactor) / ln(1f + 14f))
                .coerceIn(0f, 1f)
            val prev = state.smoothedSpectrum[b]
            val smooth = if (valNorm > prev) prev + (valNorm - prev) * 0.5f else prev * 0.85f + valNorm * 0.15f
            state.smoothedSpectrum[b] = smooth
            outSpectrum[b] = smooth
        }

        var wavePeak = 1e-4f
        var waveSumSq = 0.0
        var waveCount = 0
        if (waveformBytes != null && waveformBytes.isNotEmpty()) {
            waveCount = waveformBytes.size
            for (b in waveformBytes) {
                val s = ((b.toInt() and 0xFF) - 128) / 128f
                val absS = kotlin.math.abs(s)
                if (absS > wavePeak) wavePeak = absS
                waveSumSq += s * s
            }
        }
        val waveform = FloatArray(128) { idx ->
            if (waveformBytes != null && waveformBytes.isNotEmpty()) {
                val src = (idx * waveformBytes.size) / 128
                ((waveformBytes[src].toInt() and 0xFF) - 128) / 128f
            } else 0f
        }

        val fullRms = if (waveCount > 0) sqrt(waveSumSq / waveCount).toFloat().coerceIn(0f, 1f) else 0f
        val fftRmsEstimate = if (half > 2) {
            sqrt(magEnergySumSq / (half - 1)).coerceIn(0f, 1f)
        } else 0f

        updateDrumDetectors(
            state = state,
            magnitudes = magnitudes,
            half = half,
            binHz = binHz,
            signalEnergy = maxOf(fullRms, fftRmsEstimate),
            drumSensitivity = drumSensitivity,
            nowMs = nowMs,
            kickNoiseFloor = 0.048f,
            snareNoiseFloor = 0.036f,
            hatNoiseFloor = 0.026f
        )

        for (k in 1 until half) {
            state.prevMagnitudes[k] = magnitudes[k]
        }

        state.fluxHistory[state.fluxIndex] = spectralFlux
        state.fluxIndex = (state.fluxIndex + 1) % state.fluxHistory.size
        val avgFlux = state.fluxHistory.average().toFloat().coerceAtLeast(0.05f)
        if (nowMs < state.lastBeatMs) state.lastBeatMs = nowMs - 200L
        val isBeat = spectralFlux > avgFlux * 1.45f && (nowMs - state.lastBeatMs > 170L)
        if (isBeat) {
            state.lastBeatMs = nowMs
            state.beatEnvelope = 1f
        } else {
            state.beatEnvelope = (state.beatEnvelope * 0.86f).coerceAtLeast(0f)
        }

        val wavePeakDb = if (waveCount > 0) {
            (20f * log10(wavePeak.coerceAtLeast(1e-4f))).coerceIn(-60f, 0f)
        } else if (fftRmsEstimate > 1e-4f) {
            (20f * log10((fftRmsEstimate * 1.414f).coerceAtLeast(1e-4f))).coerceIn(-60f, 0f)
        } else -60f

        val waveRmsDb = if (waveCount > 0) {
            (20f * log10(fullRms.coerceAtLeast(1e-4f))).coerceIn(-60f, 0f)
        } else if (fftRmsEstimate > 1e-4f) {
            (20f * log10(fftRmsEstimate.coerceAtLeast(1e-4f))).coerceIn(-60f, 0f)
        } else -60f

        val monoPeakDb = (measuredPeakDb ?: wavePeakDb).coerceIn(-60f, 0f)
        val monoRmsDb = (measuredRmsDb ?: waveRmsDb).coerceIn(-60f, 0f).coerceAtMost(monoPeakDb)
        val monoPeakLvl = dbToMeterLevel(monoPeakDb)
        val monoRmsLvl = dbToMeterLevel(monoRmsDb)

        val vocal = computeBandEnergyNormalized(magnitudes, half, binHz, 300f, 3000f, sensitivity, gain = 12f)

        return AudioAnalysisFrame(
            spectrum = outSpectrum,
            waveform = waveform,
            bass = averageRange(outSpectrum, 0, 12),
            mid = averageRange(outSpectrum, 12, 40),
            treble = averageRange(outSpectrum, 40, 64),
            rms = (fullRms * 2f * sensitivity).coerceIn(0f, 1f),
            beatIntensity = state.beatEnvelope,
            isBeat = isBeat,
            peakDb = monoPeakDb,
            leftDb = monoPeakDb,
            rightDb = monoPeakDb,
            leftLevel = monoPeakLvl,
            rightLevel = monoPeakLvl,
            rmsDb = monoRmsDb,
            leftRmsDb = monoRmsDb,
            rightRmsDb = monoRmsDb,
            leftRmsLevel = monoRmsLvl,
            rightRmsLevel = monoRmsLvl,
            isTrueStereo = false,
            kick = state.kickEnv,
            snare = state.snareEnv,
            hat = state.hatEnv,
            vocal = vocal,
            kickCount = state.kickCount,
            snareCount = state.snareCount,
            hatCount = state.hatCount,
            timestampMs = nowMs
        )
    }

    private fun updateDrumDetectors(
        state: SignalPathState,
        magnitudes: FloatArray,
        half: Int,
        binHz: Float,
        signalEnergy: Float,
        drumSensitivity: Float,
        nowMs: Long,
        kickNoiseFloor: Float,
        snareNoiseFloor: Float,
        hatNoiseFloor: Float
    ) {
        val sens = drumSensitivity.coerceIn(0.3f, 2.5f)
        val dtMs = if (state.lastFrameMs >= 0L && nowMs >= state.lastFrameMs) {
            (nowMs - state.lastFrameMs).coerceIn(0L, 500L)
        } else {
            16L
        }
        state.lastFrameMs = nowMs

        if (nowMs < state.lastKickMs) state.lastKickMs = nowMs - KICK_COOLDOWN_MS
        if (nowMs < state.lastSnareMs) state.lastSnareMs = nowMs - SNARE_COOLDOWN_MS
        if (nowMs < state.lastHatMs) state.lastHatMs = nowMs - HAT_COOLDOWN_MS

        val kickFlux = computePositiveBandFlux(magnitudes, state.prevMagnitudes, half, binHz, 35f, 130f)
        val snareLowFlux = computePositiveBandFlux(magnitudes, state.prevMagnitudes, half, binHz, 180f, 400f)
        val snareHighFlux = computePositiveBandFlux(magnitudes, state.prevMagnitudes, half, binHz, 1200f, 4000f)
        val snareFlux = sqrt((snareLowFlux * snareHighFlux).coerceAtLeast(0f))
        val hatFlux = computePositiveBandFlux(magnitudes, state.prevMagnitudes, half, binHz, 8000f, 15000f)

        val notSilent = signalEnergy > 0.008f
        val sensFloorScale = sens.coerceIn(0.35f, 1.75f)

        val kickThreshold = maxOf(
            kickNoiseFloor / sensFloorScale,
            kickNoiseFloor * 0.55f + (state.kickHistory.mean() * 2.15f) / sens
        )
        val snareThreshold = maxOf(
            snareNoiseFloor / sensFloorScale,
            snareNoiseFloor * 0.55f + (state.snareHistory.mean() * 2.10f) / sens
        )
        val hatThreshold = maxOf(
            hatNoiseFloor / sensFloorScale,
            hatNoiseFloor * 0.55f + (state.hatHistory.mean() * 2.05f) / sens
        )

        val kickHit = notSilent &&
            kickFlux > kickThreshold &&
            (nowMs - state.lastKickMs) >= KICK_COOLDOWN_MS
        val snareHit = notSilent &&
            snareFlux > snareThreshold &&
            (nowMs - state.lastSnareMs) >= SNARE_COOLDOWN_MS
        val hatHit = notSilent &&
            hatFlux > hatThreshold &&
            (nowMs - state.lastHatMs) >= HAT_COOLDOWN_MS

        state.kickHistory.push(kickFlux)
        state.snareHistory.push(snareFlux)
        state.hatHistory.push(hatFlux)

        if (kickHit) {
            state.lastKickMs = nowMs
            state.kickEnv = 1f
            state.kickCount++
        } else if (dtMs > 0L && state.kickEnv > 0f) {
            val decayed = state.kickEnv * kotlin.math.exp((-dtMs / KICK_DECAY_MS).toDouble()).toFloat()
            state.kickEnv = if (decayed < 0.005f) 0f else decayed
        }

        if (snareHit) {
            state.lastSnareMs = nowMs
            state.snareEnv = 1f
            state.snareCount++
        } else if (dtMs > 0L && state.snareEnv > 0f) {
            val decayed = state.snareEnv * kotlin.math.exp((-dtMs / SNARE_DECAY_MS).toDouble()).toFloat()
            state.snareEnv = if (decayed < 0.005f) 0f else decayed
        }

        if (hatHit) {
            state.lastHatMs = nowMs
            state.hatEnv = 1f
            state.hatCount++
        } else if (dtMs > 0L && state.hatEnv > 0f) {
            val decayed = state.hatEnv * kotlin.math.exp((-dtMs / HAT_DECAY_MS).toDouble()).toFloat()
            state.hatEnv = if (decayed < 0.005f) 0f else decayed
        }
    }

    private fun computePositiveBandFlux(
        magnitudes: FloatArray,
        prevMagnitudes: FloatArray,
        half: Int,
        binHz: Float,
        minHz: Float,
        maxHz: Float
    ): Float {
        if (binHz <= 0f || half <= 2) return 0f
        val startBin = (minHz / binHz).toInt().coerceIn(1, half - 1)
        val endBin = (maxHz / binHz).toInt().coerceIn(startBin, half - 1)
        var positiveSum = 0f
        for (k in startBin..endBin) {
            val prev = if (k < prevMagnitudes.size) prevMagnitudes[k] else 0f
            val diff = magnitudes[k] - prev
            if (diff > 0f) positiveSum += diff
        }
        val binCount = (endBin - startBin + 1).coerceAtLeast(1)
        return positiveSum / sqrt(binCount.toFloat())
    }

    private companion object {
        const val KICK_COOLDOWN_MS = 180L
        const val SNARE_COOLDOWN_MS = 150L
        const val HAT_COOLDOWN_MS = 70L
        const val KICK_DECAY_MS = 115f
        const val SNARE_DECAY_MS = 90f
        const val HAT_DECAY_MS = 60f
    }

    private fun dbToMeterLevel(db: Float): Float = ((db + 48f) / 48f).coerceIn(0f, 1f)

    private fun computeBandEnergyNormalized(
        magnitudes: FloatArray,
        half: Int,
        binHz: Float,
        minHz: Float,
        maxHz: Float,
        sensitivity: Float,
        gain: Float
    ): Float {
        if (binHz <= 0f || half <= 2) return 0f
        val startBin = (minHz / binHz).toInt().coerceIn(1, half - 1)
        val endBin = (maxHz / binHz).toInt().coerceIn(startBin, half - 1)
        var peakMag = 0f
        var sumSq = 0f
        for (k in startBin..endBin) {
            val m = magnitudes[k]
            if (m > peakMag) peakMag = m
            sumSq += m * m
        }
        val count = (endBin - startBin + 1).coerceAtLeast(1)
        val rmsBand = sqrt(sumSq / count)
        val combined = peakMag * 0.55f + rmsBand * 0.90f
        return (ln(1f + combined * gain * sensitivity) / ln(1f + gain)).coerceIn(0f, 1f)
    }

    private fun averageRange(arr: FloatArray, start: Int, end: Int): Float {
        var sum = 0f
        val safeEnd = end.coerceAtMost(arr.size)
        val count = (safeEnd - start).coerceAtLeast(1)
        for (i in start until safeEnd) sum += arr[i]
        return (sum / count).coerceIn(0f, 1f)
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenRe = cos(ang).toFloat()
            val wLenIm = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until len / 2) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + len / 2] * wRe - im[i + k + len / 2] * wIm
                    val vIm = re[i + k + len / 2] * wIm + im[i + k + len / 2] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + len / 2] = uRe - vRe
                    im[i + k + len / 2] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
