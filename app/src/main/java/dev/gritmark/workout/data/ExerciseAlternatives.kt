package dev.gritmark.workout.data

/** Ranks library exercises as stand-ins for [current] (equipment taken, "pull-up or lat pulldown"). */
object ExerciseAlternatives {
    /** Movement patterns by name phrases; the first matching group wins. */
    private val groups = listOf(
        "leg curl" to listOf("leg curl", "nordic"),
        "leg extension" to listOf("leg extension"),
        "squat" to listOf("squat", "leg press", "lunge", "split", "step up", "pistol"),
        "hinge" to listOf("deadlift", "good morning", "hip thrust", "glute bridge", "back extension", "rack pull", "swing"),
        "vertical pull" to listOf("pull up", "chin up", "pulldown"),
        "horizontal pull" to listOf("row", "face pull", "rear delt", "reverse pec"),
        "vertical push" to listOf("overhead press", "shoulder press", "push press", "dumbbell press", "arnold"),
        "horizontal push" to listOf("bench", "push up", "chest press", "fly", "crossover", "pec deck", "dip"),
        "raise" to listOf("lateral raise", "front raise", "upright row"),
        "curl" to listOf("curl"),
        "triceps" to listOf("pushdown", "triceps", "tricep", "skull", "kickback", "close grip bench"),
        "calf" to listOf("calf"),
        "core" to listOf("plank", "crunch", "leg raise", "rollout", "twist", "dead bug", "pallof"),
    )

    /** Movement group of a name ("Incline Dumbbell Press" → horizontal push). */
    fun movementOf(name: String): String? {
        val n = " " + ExerciseMatcher.normalize(name) + " "
        if ("seated dumbbell press" in n || "overhead" in n) return "vertical push"
        return groups.firstOrNull { (_, phrases) -> phrases.any { " $it" in n } }?.first
    }

    fun score(current: Exercise, e: Exercise): Int {
        var s = 0
        val m = movementOf(current.name)
        if (m != null && m == movementOf(e.name)) s += 3
        if (e.primaryMuscle == current.primaryMuscle) s += 3
        if (current.primaryMuscle in e.secondaryMuscles || e.primaryMuscle in current.secondaryMuscles) s += 1
        if (current.secondaryMuscles.intersect(e.secondaryMuscles.toSet()).isNotEmpty()) s += 1
        // Same kind of kit is the closest feel (leg press → hack squat), but any match beats none.
        if (s > 0 && e.equipment == current.equipment) s += 1
        return s
    }

    /** Best matches first (same movement and muscle), then the rest of the library by name. */
    fun rank(current: Exercise, library: List<Exercise>): List<Pair<Exercise, Int>> =
        library.filter { it.id != current.id && !it.archived }
            .map { it to score(current, it) }
            .sortedWith(compareByDescending<Pair<Exercise, Int>> { it.second }.thenBy { it.first.name.lowercase() })
}
