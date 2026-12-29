package dev.echodesktop.core.playback

import dev.echodesktop.core.util.withoutByteOrderMark
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Filter shapes of the parametric equalizer (RBJ "Audio EQ Cookbook" biquads, as in FFmpeg). */
enum class EqFilterType(val key: String, val hasGain: Boolean) {
    Peak("peak", true),
    LowShelf("lowshelf", true),
    HighShelf("highshelf", true),
    LowPass("lowpass", false),
    HighPass("highpass", false),
    Notch("notch", false);

    companion object {
        fun from(key: String) = entries.firstOrNull { it.key == key } ?: Peak
    }
}

/** One band: shape, centre or cut-off frequency (Hz), gain (dB) and quality factor Q. */
data class EqBand(
    val type: EqFilterType = EqFilterType.Peak,
    val frequencyHz: Double = 1000.0,
    val gainDb: Double = 0.0,
    val q: Double = 1.0,
    val enabled: Boolean = true,
) {
    fun sanitized() = copy(
        frequencyHz = frequencyHz.finiteOr(1000.0).coerceIn(MIN_HZ, MAX_HZ),
        gainDb = gainDb.finiteOr(0.0).coerceIn(-MAX_GAIN, MAX_GAIN),
        q = q.finiteOr(1.0).coerceIn(MIN_Q, MAX_Q),
    )

    /** Magnitude response in dB at [hz] for a [sampleRate] (RBJ cookbook formulas). */
    fun responseDb(hz: Double, sampleRate: Double = 48_000.0): Double {
        if (!enabled) return 0.0
        val c = coefficients(sampleRate)
        val w = 2 * PI * hz / sampleRate
        // |H(e^jw)|² from the biquad coefficients.
        val cw = cos(w); val c2w = cos(2 * w)
        val num = c.b0 * c.b0 + c.b1 * c.b1 + c.b2 * c.b2 + 2 * (c.b0 * c.b1 + c.b1 * c.b2) * cw + 2 * c.b0 * c.b2 * c2w
        val den = c.a0 * c.a0 + c.a1 * c.a1 + c.a2 * c.a2 + 2 * (c.a0 * c.a1 + c.a1 * c.a2) * cw + 2 * c.a0 * c.a2 * c2w
        return 10 * log10((num / den).coerceAtLeast(1e-12))
    }

    /** b0, b1, b2, a1, a2 for a [sampleRate], with a0 = 1: what an engine without FFmpeg filters the samples with. */
    fun biquad(sampleRate: Double): DoubleArray {
        val c = coefficients(sampleRate)
        return doubleArrayOf(c.b0 / c.a0, c.b1 / c.a0, c.b2 / c.a0, c.a1 / c.a0, c.a2 / c.a0)
    }

    private class Coefficients(val b0: Double, val b1: Double, val b2: Double, val a0: Double, val a1: Double, val a2: Double)

    private fun coefficients(sampleRate: Double): Coefficients {
        val b = sanitized()
        val a = 10.0.pow(b.gainDb / 40)
        val w0 = 2 * PI * b.frequencyHz.coerceAtMost(sampleRate / 2 - 1) / sampleRate
        val alpha = sin(w0) / (2 * b.q)
        val cw = cos(w0)
        return when (b.type) {
            EqFilterType.Peak -> Coefficients(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
            EqFilterType.LowShelf -> {
                val s = 2 * sqrt(a) * alpha
                Coefficients(
                    a * ((a + 1) - (a - 1) * cw + s), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - s),
                    (a + 1) + (a - 1) * cw + s, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - s,
                )
            }
            EqFilterType.HighShelf -> {
                val s = 2 * sqrt(a) * alpha
                Coefficients(
                    a * ((a + 1) + (a - 1) * cw + s), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - s),
                    (a + 1) - (a - 1) * cw + s, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - s,
                )
            }
            EqFilterType.LowPass -> Coefficients((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
            EqFilterType.HighPass -> Coefficients((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
            EqFilterType.Notch -> Coefficients(1.0, -2 * cw, 1.0, 1 + alpha, -2 * cw, 1 - alpha)
        }
    }

    /** FFmpeg filter for this band. */
    fun ffmpeg(): String {
        val b = sanitized()
        val f = num(b.frequencyHz)
        val q = num(b.q)
        val g = num(b.gainDb)
        return when (b.type) {
            EqFilterType.Peak -> "equalizer=f=$f:t=q:w=$q:g=$g"
            EqFilterType.LowShelf -> "lowshelf=f=$f:t=q:w=$q:g=$g"
            EqFilterType.HighShelf -> "highshelf=f=$f:t=q:w=$q:g=$g"
            EqFilterType.LowPass -> "lowpass=f=$f:t=q:w=$q"
            EqFilterType.HighPass -> "highpass=f=$f:t=q:w=$q"
            EqFilterType.Notch -> "bandreject=f=$f:t=q:w=$q"
        }
    }

    companion object {
        const val MIN_HZ = 20.0
        const val MAX_HZ = 20_000.0
        const val MAX_GAIN = 24.0
        const val MIN_Q = 0.1
        const val MAX_Q = 18.0
    }
}

/** Parametric equalizer: preamp plus up to [MAX_BANDS] bands. */
data class ParametricEq(
    val enabled: Boolean = false,
    val preampDb: Double = 0.0,
    val bands: List<EqBand> = DEFAULT_BANDS,
) {
    fun sanitized() = copy(
        preampDb = preampDb.finiteOr(0.0).coerceIn(-EqBand.MAX_GAIN, EqBand.MAX_GAIN),
        bands = bands.take(MAX_BANDS).map { it.sanitized() },
    )

    /** Total response in dB at [hz] (preamp included). */
    fun responseDb(hz: Double): Double = preampDb + bands.sumOf { it.responseDb(hz) }

    /** Equalizer APO / AutoEQ text form, readable by [parseApo]. */
    fun toApo(): String = buildString {
        appendLine("Preamp: ${num(preampDb)} dB")
        bands.forEachIndexed { i, b ->
            val code = when (b.type) {
                EqFilterType.Peak -> "PK"; EqFilterType.LowShelf -> "LSC"; EqFilterType.HighShelf -> "HSC"
                EqFilterType.LowPass -> "LPQ"; EqFilterType.HighPass -> "HPQ"; EqFilterType.Notch -> "NO"
            }
            val gain = if (b.type.hasGain) " Gain ${num(b.gainDb)} dB" else ""
            appendLine("Filter ${i + 1}: ${if (b.enabled) "ON" else "OFF"} $code Fc ${num(b.frequencyHz)} Hz$gain Q ${num(b.q)}")
        }
    }

    /** Compact text form for the settings: `preamp|type,hz,gain,q,on;...`. */
    fun encode(): String = num(preampDb) + "|" + bands.joinToString(";") {
        listOf(it.type.key, num(it.frequencyHz), num(it.gainDb), num(it.q), if (it.enabled) "1" else "0").joinToString(",")
    }

    companion object {
        const val MAX_BANDS = 20
        val DEFAULT_BANDS = listOf(
            EqBand(EqFilterType.LowShelf, 105.0, 0.0, 0.7),
            EqBand(EqFilterType.Peak, 400.0, 0.0, 1.0),
            EqBand(EqFilterType.Peak, 2500.0, 0.0, 1.0),
            EqBand(EqFilterType.HighShelf, 8000.0, 0.0, 0.7),
        )

        /**
         * Reads an Equalizer APO / AutoEQ "ParametricEQ.txt" text (`Preamp: -6 dB`,
         * `Filter 1: ON PK Fc 105 Hz Gain 2.8 dB Q 0.70`). Unknown lines are ignored.
         */
        fun parseApo(text: String, enabled: Boolean = true): ParametricEq {
            var preamp = 0.0
            val bands = mutableListOf<EqBand>()
            val number = Regex("""[-+]?\d+(?:[.,]\d+)?""")
            fun value(line: String, key: String): Double? =
                Regex("""(?i)\b$key\s+([-+]?\d+(?:[.,]\d+)?)""").find(line)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
            text.withoutByteOrderMark().lineSequence().take(500).map { it.trim() }.forEach { line ->
                when {
                    line.startsWith("Preamp", ignoreCase = true) ->
                        number.find(line.substringAfter(':'))?.value?.replace(',', '.')?.toDoubleOrNull()?.let { preamp = it }
                    line.startsWith("Filter", ignoreCase = true) && bands.size < MAX_BANDS -> {
                        val body = line.substringAfter(':').trim()
                        val parts = body.split(Regex("\\s+"))
                        val on = parts.getOrNull(0).equals("ON", ignoreCase = true)
                        val type = when (parts.getOrNull(1)?.uppercase()) {
                            "PK", "PEQ", "MODAL" -> EqFilterType.Peak
                            "LS", "LSC", "LSQ" -> EqFilterType.LowShelf
                            "HS", "HSC", "HSQ" -> EqFilterType.HighShelf
                            "LP", "LPQ" -> EqFilterType.LowPass
                            "HP", "HPQ" -> EqFilterType.HighPass
                            "NO" -> EqFilterType.Notch
                            else -> null
                        } ?: return@forEach
                        val fc = value(body, "Fc") ?: return@forEach
                        bands += EqBand(type, fc, value(body, "Gain") ?: 0.0, value(body, "Q") ?: 0.707, on).sanitized()
                    }
                }
            }
            return ParametricEq(enabled, preamp, bands).sanitized()
        }

        /** Reads [encode]'s form; anything unreadable gives the default equalizer. */
        fun decode(text: String?, enabled: Boolean): ParametricEq {
            if (text.isNullOrBlank()) return ParametricEq(enabled)
            return runCatching {
                val (pre, list) = text.split("|", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                val bands = list.split(";").filter { it.isNotBlank() }.take(MAX_BANDS).map { b ->
                    val f = b.split(",")
                    EqBand(EqFilterType.from(f[0]), f[1].toDouble(), f[2].toDouble(), f[3].toDouble(), f.getOrElse(4) { "1" } == "1")
                }
                ParametricEq(enabled, pre.toDouble(), bands).sanitized()
            }.getOrElse { ParametricEq(enabled) }
        }
    }
}

private fun Double.finiteOr(default: Double) = if (isFinite()) this else default

private fun num(v: Double): String = String.format(Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.')
