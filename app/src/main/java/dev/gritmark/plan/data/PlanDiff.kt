package dev.gritmark.plan.data

/** Compares a plan file with the stored plan of the same name (#16). */
object PlanDiff {
    /** A session as compared: where it falls, what it is, and its free text. */
    data class Sig(val week: Int?, val weekday: Int, val kind: SessionKind, val label: String, val workout: String?, val title: String, val description: String, val length: String = "") {
        val key get() = listOf(week?.toString() ?: "*", weekday.toString(), kind.name, PlanTransfer.key(label), workout?.let(PlanTransfer::key).orEmpty())
        val what get() = PlanTransfer.key(label) + "|" + kind.name
        fun describe() = "${PlanTransfer.dayName(weekday)} ${kind.title.lowercase()} $label" + (week?.let { " (week $it)" } ?: "")
    }

    private fun length(seconds: Double?, meters: Double?) = seconds?.let { "${Math.round(it)} s" } ?: meters?.let { "${Math.round(it)} m" }.orEmpty()
    fun ofDraft(s: PlanTransfer.SessionDraft) = Sig(s.week, s.weekday, s.kind, s.routine ?: s.title, s.workout, s.title.ifBlank { s.routine.orEmpty() }, s.description, length(s.seconds, s.meters))

    fun ofStored(s: PlanSession, routineName: (Long) -> String?, workoutName: (Long) -> String?): Sig {
        val routine = s.routineId?.let(routineName)
        return Sig(s.week, s.weekday, s.kind, routine ?: s.title, s.runWorkoutId?.let(workoutName), s.title, s.description, length(s.targetSeconds, s.targetMeters))
    }

    fun changes(old: TrainingPlan, oldSessions: List<Sig>, new: PlanTransfer.PlanDraft, newSessions: List<Sig>): List<String> {
        val out = mutableListOf<String>()
        if (old.name != new.name) out += "renamed to \"${new.name}\""
        if (old.startDate != new.start) out += "start ${old.startDate} → ${new.start}"
        if (old.weeks != new.weeks) out += "${old.weeks} → ${new.weeks} weeks"
        if (old.notes.trim() != new.notes.trim()) out += "notes"
        val removed = oldSessions.toMutableList()
        val added = mutableListOf<Sig>()
        newSessions.forEach { n ->
            val i = removed.indexOfFirst { it.key == n.key }
            if (i >= 0) {
                val o = removed.removeAt(i)
                if (o.description.trim() != n.description.trim() || (o.title != n.title && n.title.isNotBlank()) || o.length != n.length) out += "${n.describe()}: details"
            } else added += n
        }
        // Same session on another day or in other weeks reads as a move.
        added.toList().forEach { n ->
            val i = removed.indexOfFirst { it.what == n.what }
            if (i >= 0) {
                val o = removed.removeAt(i); added.remove(n)
                out += "moved ${o.describe()} → ${PlanTransfer.dayName(n.weekday)}" + (n.week?.let { " (week $it)" } ?: " (every week)")
            }
        }
        added.forEach { out += "+ ${it.describe()}" }
        removed.forEach { out += "− ${it.describe()}" }
        return out
    }
}
