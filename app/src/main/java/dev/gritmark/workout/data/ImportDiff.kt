package dev.gritmark.workout.data

import kotlin.math.abs

/** How an imported item relates to what's already in the app (#16). */
enum class ImportStatus(val title: String) { NEW("New"), UPDATE("Update"), UNCHANGED("Unchanged") }

/** Update the same-named item in place (default), or add the file's version as a separate copy. */
enum class ImportMode { UPDATE, COPY }

data class ItemPreview(val name: String, val status: ImportStatus, val changes: List<String> = emptyList())

/** Compares routines as files describe them; used for the import preview and to skip no-op updates. */
object ImportDiff {
    /** One exercise reduced to what matters for comparing; [key] identifies the exercise. */
    data class ExSig(
        val key: String, val name: String, val sets: Int, val repsMin: Int, val repsMax: Int, val rest: Int,
        val perSet: List<SetTarget>, val progression: ProgressionRule, val incrementKg: Double?, val linkedNext: Boolean,
        val weightKg: Double?, val pct1Rm: Double?, val warmups: String? = null,
    )

    /** [keyOf] maps a name to the library exercise it means (so "Barbell Bench Press" = "Bench Press"). */
    fun signature(r: PlannedRoutine, keyOf: (PlannedExercise) -> String): List<ExSig> = r.exercises.mapIndexed { i, e ->
        val next = r.exercises.getOrNull(i + 1)
        ExSig(
            keyOf(e), e.name, e.sets, e.repsMin, e.repsMax, e.restSeconds, e.perSet, e.progression, e.incrementKg,
            e.superset != null && next?.superset == e.superset, e.weight?.kg, e.weight?.pct1Rm, e.warmups,
        )
    }

    private fun near(a: Double?, b: Double?, tol: Double = 0.01) = (a == null && b == null) || (a != null && b != null && abs(a - b) <= tol)

    private fun sameSets(a: List<SetTarget>, b: List<SetTarget>) = a.size == b.size && a.zip(b).all { (x, y) ->
        x.repsMin == y.repsMin && x.repsMax == y.repsMax && near(x.rpeMin, y.rpeMin) && near(x.rpeMax, y.rpeMax) &&
            x.amrap == y.amrap && near(x.percentOfFirst, y.percentOfFirst, 0.001) && near(x.weightKg, y.weightKg) && near(x.pct1Rm, y.pct1Rm, 0.001)
    }

    private fun warm(w: String?) = when (w) { null -> "off"; Warmups.DEFAULT -> "default"; else -> w }

    private fun reps(a: Int, b: Int) = if (a == b) "$a" else "$a–$b"

    /** What differs between two versions of one exercise, in words ("sets 3 → 4"). */
    fun exerciseChanges(o: ExSig, n: ExSig, show: (Double) -> String): List<String> = buildList {
        if (o.perSet.isEmpty() && n.perSet.isEmpty()) {
            if (o.sets != n.sets || o.repsMin != n.repsMin || o.repsMax != n.repsMax) add("${o.sets} × ${reps(o.repsMin, o.repsMax)} → ${n.sets} × ${reps(n.repsMin, n.repsMax)}")
        } else if (!sameSets(o.perSet, n.perSet) || o.sets != n.sets) add("set targets")
        if (o.rest != n.rest) add("rest ${o.rest} → ${n.rest} s")
        if (!near(o.weightKg, n.weightKg) || !near(o.pct1Rm, n.pct1Rm, 0.001)) add(
            "weight " + (TargetWeights.describe(o.weightKg, o.pct1Rm, show) ?: "none") + " → " + (TargetWeights.describe(n.weightKg, n.pct1Rm, show) ?: "none")
        )
        if (o.progression != n.progression) add("progression ${o.progression.title.lowercase()} → ${n.progression.title.lowercase()}")
        if (!near(o.incrementKg, n.incrementKg)) add("increment")
        if (o.linkedNext != n.linkedNext) add(if (n.linkedNext) "now in a superset" else "no longer in a superset")
        if (o.warmups != n.warmups) add("warm-ups ${warm(o.warmups)} → ${warm(n.warmups)}")
    }

    /** Changes from [old] to [new]; empty means unchanged. */
    fun routineChanges(old: List<ExSig>, new: List<ExSig>, oldNotes: String, newNotes: String, show: (Double) -> String): List<String> {
        val out = mutableListOf<String>()
        val oldKeys = old.map { it.key }; val newKeys = new.map { it.key }
        new.filter { it.key !in oldKeys }.forEach { out += "+ ${it.name}" }
        old.filter { it.key !in newKeys }.forEach { out += "− ${it.name}" }
        new.forEach { n -> old.firstOrNull { it.key == n.key }?.let { o -> exerciseChanges(o, n, show).takeIf { it.isNotEmpty() }?.let { out += "${n.name}: ${it.joinToString(", ")}" } } }
        if (oldKeys.filter { it in newKeys } != newKeys.filter { it in oldKeys }) out += "new exercise order"
        if (oldNotes.trim() != newNotes.trim()) out += "notes"
        return out
    }
}
