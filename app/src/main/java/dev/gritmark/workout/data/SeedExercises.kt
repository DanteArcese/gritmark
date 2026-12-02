package dev.gritmark.workout.data

object Muscles {
    val ALL = listOf(
        "Chest", "Back", "Shoulders", "Biceps", "Triceps", "Forearms",
        "Quads", "Hamstrings", "Glutes", "Calves", "Core", "Full body",
    )
}

object Equipment {
    val ALL = listOf("Barbell", "Dumbbell", "Machine", "Cable", "Bodyweight", "Kettlebell", "Band", "Other")
}

/** Starter library inserted on first launch. Format: name | primary | secondary (comma) | equipment. */
object SeedExercises {
    private val raw = """
        Bench Press|Chest|Triceps,Shoulders|Barbell
        Incline Bench Press|Chest|Shoulders,Triceps|Barbell
        Decline Bench Press|Chest|Triceps|Barbell
        Close-Grip Bench Press|Triceps|Chest|Barbell
        Dumbbell Bench Press|Chest|Triceps,Shoulders|Dumbbell
        Incline Dumbbell Press|Chest|Shoulders|Dumbbell
        Dumbbell Fly|Chest||Dumbbell
        Cable Crossover|Chest||Cable
        Chest Press Machine|Chest|Triceps|Machine
        Pec Deck|Chest||Machine
        Push-Up|Chest|Triceps,Core|Bodyweight
        Dip|Chest|Triceps|Bodyweight
        Deadlift|Back|Hamstrings,Glutes|Barbell
        Sumo Deadlift|Glutes|Back,Quads|Barbell
        Barbell Row|Back|Biceps|Barbell
        Pendlay Row|Back|Biceps|Barbell
        T-Bar Row|Back|Biceps|Barbell
        Dumbbell Row|Back|Biceps|Dumbbell
        Seated Cable Row|Back|Biceps|Cable
        Lat Pulldown|Back|Biceps|Cable
        Close-Grip Pulldown|Back|Biceps|Cable
        Straight-Arm Pulldown|Back||Cable
        Pull-Up|Back|Biceps|Bodyweight
        Chin-Up|Back|Biceps|Bodyweight
        Inverted Row|Back|Biceps|Bodyweight
        Machine Row|Back|Biceps|Machine
        Rack Pull|Back|Glutes|Barbell
        Good Morning|Hamstrings|Back|Barbell
        Back Extension|Back|Glutes,Hamstrings|Bodyweight
        Shrug|Back||Barbell
        Dumbbell Shrug|Back||Dumbbell
        Overhead Press|Shoulders|Triceps|Barbell
        Push Press|Shoulders|Triceps,Quads|Barbell
        Seated Dumbbell Press|Shoulders|Triceps|Dumbbell
        Arnold Press|Shoulders|Triceps|Dumbbell
        Lateral Raise|Shoulders||Dumbbell
        Cable Lateral Raise|Shoulders||Cable
        Front Raise|Shoulders||Dumbbell
        Rear Delt Fly|Shoulders|Back|Dumbbell
        Reverse Pec Deck|Shoulders|Back|Machine
        Face Pull|Shoulders|Back|Cable
        Upright Row|Shoulders|Back|Barbell
        Shoulder Press Machine|Shoulders|Triceps|Machine
        Barbell Curl|Biceps|Forearms|Barbell
        EZ-Bar Curl|Biceps|Forearms|Barbell
        Dumbbell Curl|Biceps|Forearms|Dumbbell
        Hammer Curl|Biceps|Forearms|Dumbbell
        Incline Dumbbell Curl|Biceps||Dumbbell
        Preacher Curl|Biceps||Barbell
        Concentration Curl|Biceps||Dumbbell
        Cable Curl|Biceps||Cable
        Machine Curl|Biceps||Machine
        Triceps Pushdown|Triceps||Cable
        Rope Pushdown|Triceps||Cable
        Overhead Triceps Extension|Triceps||Dumbbell
        Cable Overhead Extension|Triceps||Cable
        Skull Crusher|Triceps||Barbell
        Triceps Kickback|Triceps||Dumbbell
        Bench Dip|Triceps|Chest|Bodyweight
        Wrist Curl|Forearms||Dumbbell
        Reverse Curl|Forearms|Biceps|Barbell
        Farmer's Carry|Forearms|Full body|Dumbbell
        Back Squat|Quads|Glutes,Hamstrings|Barbell
        Front Squat|Quads|Glutes,Core|Barbell
        Goblet Squat|Quads|Glutes|Dumbbell
        Hack Squat|Quads|Glutes|Machine
        Leg Press|Quads|Glutes|Machine
        Leg Extension|Quads||Machine
        Bulgarian Split Squat|Quads|Glutes|Dumbbell
        Walking Lunge|Quads|Glutes|Dumbbell
        Reverse Lunge|Quads|Glutes|Dumbbell
        Step-Up|Quads|Glutes|Dumbbell
        Box Squat|Quads|Glutes|Barbell
        Pistol Squat|Quads|Glutes|Bodyweight
        Romanian Deadlift|Hamstrings|Glutes,Back|Barbell
        Dumbbell Romanian Deadlift|Hamstrings|Glutes|Dumbbell
        Stiff-Leg Deadlift|Hamstrings|Back|Barbell
        Lying Leg Curl|Hamstrings||Machine
        Seated Leg Curl|Hamstrings||Machine
        Nordic Curl|Hamstrings||Bodyweight
        Hip Thrust|Glutes|Hamstrings|Barbell
        Glute Bridge|Glutes|Hamstrings|Bodyweight
        Cable Kickback|Glutes||Cable
        Hip Abduction Machine|Glutes||Machine
        Hip Adduction Machine|Quads||Machine
        Standing Calf Raise|Calves||Machine
        Seated Calf Raise|Calves||Machine
        Dumbbell Calf Raise|Calves||Dumbbell
        Plank|Core||Bodyweight
        Side Plank|Core||Bodyweight
        Hanging Leg Raise|Core||Bodyweight
        Cable Crunch|Core||Cable
        Crunch|Core||Bodyweight
        Ab Wheel Rollout|Core||Other
        Russian Twist|Core||Bodyweight
        Pallof Press|Core||Cable
        Dead Bug|Core||Bodyweight
        Kettlebell Swing|Glutes|Hamstrings,Back|Kettlebell
        Kettlebell Goblet Squat|Quads|Glutes|Kettlebell
        Turkish Get-Up|Full body|Shoulders,Core|Kettlebell
        Power Clean|Full body|Back,Quads|Barbell
        Clean and Jerk|Full body|Shoulders,Quads|Barbell
        Snatch|Full body|Shoulders,Back|Barbell
        Thruster|Full body|Quads,Shoulders|Barbell
        Burpee|Full body||Bodyweight
        Band Pull-Apart|Shoulders|Back|Band
        Smith Machine Squat|Quads|Glutes,Hamstrings|Machine
        Smith Machine Bench Press|Chest|Triceps,Shoulders|Machine
        Smith Machine Romanian Deadlift|Hamstrings|Glutes,Back|Machine
        Smith Machine Calf Raise|Calves||Machine
    """.trimIndent()

    val all: List<Exercise> = raw.lines().filter { it.isNotBlank() }.map { line ->
        val (name, primary, secondary, equipment) = line.split("|")
        Exercise(
            name = name,
            primaryMuscle = primary,
            secondaryMuscles = secondary.split(",").filter { it.isNotBlank() },
            equipment = equipment,
            usesBar = name.startsWith("Smith"),
        )
    }

    /** Added after the first release; inserted into existing libraries that don't have them yet. */
    val addedLater = all.filter { it.name.startsWith("Smith Machine") }
}
