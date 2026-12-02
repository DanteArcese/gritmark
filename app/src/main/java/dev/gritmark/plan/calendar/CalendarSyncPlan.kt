package dev.gritmark.plan.calendar

/** An event Gritmark wrote earlier, as remembered in the mapping table or found in the calendar by its marker. */
data class KnownEvent(val key: String, val eventId: Long, val calendarId: Long, val hash: String)

/** What one sync does to the calendar. */
data class SyncOps(
    val insert: List<PlanEvent>,
    /** Rewrite an event in place (same calendar), with its id. */
    val update: List<Pair<Long, PlanEvent>>,
    val delete: List<Long>,
    /** Event ids already right: just remember them. */
    val keep: List<Pair<Long, PlanEvent>>,
) {
    val changes get() = insert.size + update.size + delete.size
}

/**
 * Pure reconciliation: [wanted] events versus the ones Gritmark already wrote ([known]). An event is
 * reused when its key matches and it's in the target calendar; duplicates of a key are deleted;
 * anything not wanted any more is deleted. Never touches events outside [known].
 */
object CalendarSyncPlan {
    fun plan(wanted: List<PlanEvent>, known: List<KnownEvent>, calendarId: Long, zone: String): SyncOps {
        val byKey = known.groupBy { it.key }
        val insert = ArrayList<PlanEvent>()
        val update = ArrayList<Pair<Long, PlanEvent>>()
        val keep = ArrayList<Pair<Long, PlanEvent>>()
        val used = HashSet<Long>()
        for (e in wanted) {
            val existing = byKey[e.key].orEmpty().filter { it.calendarId == calendarId && it.eventId !in used }
            // Prefer one that is already up to date.
            val hash = e.hash(calendarId, zone)
            val match = existing.firstOrNull { it.hash == hash } ?: existing.firstOrNull()
            when {
                match == null -> insert += e
                match.hash == hash -> { keep += match.eventId to e; used += match.eventId }
                else -> { update += match.eventId to e; used += match.eventId }
            }
        }
        val delete = known.map { it.eventId }.distinct().filter { it !in used }
        return SyncOps(insert, update, delete, keep)
    }
}
