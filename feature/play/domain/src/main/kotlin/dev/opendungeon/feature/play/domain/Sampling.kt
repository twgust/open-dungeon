package dev.opendungeon.feature.play.domain

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelParameter.Known
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.core.model.TuningRanges
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.TuneModel
import kotlin.math.abs
import kotlin.math.roundToInt

/** A sampling parameter the story's settings offer, for a model that lists it. */
public enum class Sampler { Temperature, TopP, TopK }

/**
 * One sampler as the settings show it: its [range], its [value] when the player set one, and where it sits while
 * unset, [start], the model's own default when it states one. [whole] samplers take whole numbers only.
 */
public data class SamplerLine(
    val sampler: Sampler,
    val range: ClosedFloatingPointRange<Double>,
    val value: Double?,
    val start: Double,
    val whole: Boolean,
) {
    /** True when the player set a value, so requests carry it; unset leaves the choice to the provider. */
    val isSet: Boolean get() = value != null

    /** Where the control sits. */
    val shown: Double get() = value ?: start
}

/** The samplers [model] lists, in a fixed order, with values from [tuning]. */
internal fun samplersOf(model: AiModel, tuning: Tuning): List<SamplerLine> = Sampler.entries.mapNotNull { sampler ->
    val spec = specs.getValue(sampler)
    if (spec.parameter !in model.supportedParameters) return@mapNotNull null
    SamplerLine(
        sampler = sampler,
        range = spec.range,
        value = spec.read(tuning),
        start = (spec.modelDefault(model) ?: spec.conventional).coerceIn(spec.range),
        whole = spec.whole,
    )
}

/**
 * [tuning] with [sampler] at [value], kept within its range and rounded to what it takes. A value let go near where
 * the sampler sits unset, [SamplerLine.start], unsets it again: the way back to the provider's choice.
 */
internal fun SamplerLine.tuned(tuning: Tuning, value: Double): Tuning {
    val spec = specs.getValue(sampler)
    val span = range.endInclusive - range.start
    val within = value.coerceIn(range)
    val kept = if (whole) within.roundToInt().toDouble() else (within * STEPS).roundToInt() / STEPS
    return spec.write(tuning, kept.takeUnless { abs(it - start) <= span * SNAP_TO_UNSET })
}

/**
 * Keeps [writer]'s tuning with [sampler] let go at [value]: nothing for a sampler it does not take or a value it
 * already has, else the failure when it could not be kept.
 */
internal suspend fun TuneModel.tune(writer: DraftingModel, sampler: Sampler, value: Double): PlayFailure? {
    val line = samplersOf(writer.model, writer.tuning).find { it.sampler == sampler } ?: return null
    val tuning = line.tuned(writer.tuning, value).takeIf { it != writer.tuning } ?: return null
    return when (val kept = this(writer.model.id, tuning)) {
        is Outcome.Success -> null
        // Tunings are only ever stored on the device, so any other failure is one no rule expects.
        is Outcome.Failure -> when (val error = kept.error) {
            is DataError.Storage -> PlayFailure.Storage(error.error)
            else -> PlayFailure.Unexpected(IllegalStateException("A tuning failed to keep: $error"))
        }
    }
}

/** How close to unset counts as unset, as a share of the range. */
private const val SNAP_TO_UNSET = 0.02

/** Fractional samplers move in hundredths. */
private const val STEPS = 100.0

/** Top-k has no documented ceiling; this reach holds the values people use, a few hundred among them. */
private const val TOP_K_REACH = 500.0

private class SamplerSpec(
    val parameter: Known,
    val range: ClosedFloatingPointRange<Double>,
    val conventional: Double,
    val whole: Boolean,
    val read: (Tuning) -> Double?,
    val write: (Tuning, Double?) -> Tuning,
    val modelDefault: (AiModel) -> Double?,
)

private val specs: Map<Sampler, SamplerSpec> = mapOf(
    Sampler.Temperature to SamplerSpec(
        Known.Temperature,
        TuningRanges.Temperature,
        conventional = 1.0,
        whole = false,
        read = Tuning::temperature,
        write = { tuning, value -> tuning.copy(temperature = value) },
        modelDefault = { it.defaultParameters.temperature },
    ),
    Sampler.TopP to SamplerSpec(
        Known.TopP,
        TuningRanges.Probability,
        conventional = 1.0,
        whole = false,
        read = Tuning::topP,
        write = { tuning, value -> tuning.copy(topP = value) },
        modelDefault = { it.defaultParameters.topP },
    ),
    // 0 turns top-k off, the same as leaving it unset.
    Sampler.TopK to SamplerSpec(
        Known.TopK,
        0.0..TOP_K_REACH,
        conventional = 0.0,
        whole = true,
        read = { it.topK?.toDouble() },
        write = { tuning, value -> tuning.copy(topK = value?.roundToInt()) },
        modelDefault = { it.defaultParameters.topK?.toDouble() },
    ),
)
