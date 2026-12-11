package com.example.formcheck

enum class ExerciseCategory(val displayName: String) {
    SQUAT_LEGS("Squat & Legs"),
    GLUTES_UNILATERAL("Glutes & Unilateral Legs"),
    PUSH("Push"),
    PULL("Pull"),
    SHOULDERS_ARMS("Shoulders & Arms"),
    CORE("Core"),
}

enum class CameraView { SIDE, FRONT }

/** What the menu shows. How each exercise is judged lives in the JSON files in assets/criteria. */
data class ExerciseDefinition(
    val id: String,
    val displayName: String,
    val category: ExerciseCategory,
    val cameraAngleDescription: String,
    val description: String,
    val view: CameraView,
)

object ExerciseRepository {
    val all: List<ExerciseDefinition> = listOf(
        ExerciseDefinition(
            "pushup", "Push-up", ExerciseCategory.PUSH, "Place your phone to see you from the side.",
            "Push-up with full range of motion.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "pike_pushup", "Pike push-up", ExerciseCategory.SHOULDERS_ARMS, "Place your phone to see you from the side.",
            "Hips high, head travels down between the hands.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "archer_pushup", "Archer push-up", ExerciseCategory.PUSH, "Place your phone to see you from the front.",
            "Wide push-up, one arm bends while the other stays straight.", CameraView.FRONT,
        ),
        ExerciseDefinition(
            "handstand_pushup", "Handstand push-up", ExerciseCategory.SHOULDERS_ARMS, "Place your phone to see you from the side.",
            "Push-up upside down, against a wall or free standing.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "handstand", "Handstand", ExerciseCategory.SHOULDERS_ARMS, "Place your phone to see you from the side.",
            "Timed handstand hold.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "pullup", "Pull-up", ExerciseCategory.PULL, "Place your phone to see you from the side.",
            "Pull-up with full range of motion.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "dip", "Dip", ExerciseCategory.PUSH, "Place your phone to see you from the side.",
            "Dip with full range of motion.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "squat", "Squat", ExerciseCategory.SQUAT_LEGS, "Place your phone to see you from the side.",
            "Squat with full range of motion.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "bulgarian_split_squat", "Bulgarian split squat", ExerciseCategory.GLUTES_UNILATERAL, "Place your phone to see you from the side.",
            "Rear-foot-elevated single-leg squat.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "plank", "Plank", ExerciseCategory.CORE, "Place your phone to see you from the side.",
            "Forearm plank, body in a straight line. Timed while your form holds.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "hanging_leg_raise", "Hanging leg raise", ExerciseCategory.CORE, "Place your phone to see you from the side.",
            "Hang from a bar and raise your legs.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "front_lever", "Front lever", ExerciseCategory.PULL, "Place your phone to see you from the side.",
            "Timed front lever hold, tuck to full.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "planche", "Planche", ExerciseCategory.PUSH, "Place your phone to see you from the side.",
            "Timed planche hold, tuck to full.", CameraView.SIDE,
        ),
        ExerciseDefinition(
            "human_flag", "Human flag", ExerciseCategory.CORE, "Place your phone to see you from the front.",
            "Timed side hold on a vertical pole.", CameraView.FRONT,
        ),
    )

    fun byId(id: String) = all.first { it.id == id }

    /** Null for an exercise that has been removed from the app. */
    fun find(id: String?): ExerciseDefinition? = id?.let { wanted -> all.firstOrNull { it.id == wanted } }

    /** First exercise in the list, used when a saved or requested id no longer exists. */
    fun fallback(): ExerciseDefinition = all.first()

    /** Name for history and stats, also for retired exercises: "romanian_deadlift" -> "Romanian deadlift". */
    fun nameOf(id: String): String =
        find(id)?.displayName ?: id.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }
}
