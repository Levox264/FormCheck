package com.example.formcheck

/** One step or key point of correct form, e.g. label "Setup" and what to do. */
data class FormPoint(val label: String, val text: String)

/** A variation of an exercise and how its correct form differs from the standard version. */
data class VariantGuide(val name: String, val text: String)

/** Plain-language description of how an exercise should look when done correctly. */
data class FormGuide(
    val points: List<FormPoint>,
    val variants: List<VariantGuide> = emptyList(),
)

private fun p(label: String, text: String) = FormPoint(label, text)
private fun v(name: String, text: String) = VariantGuide(name, text)

/**
 * Form guides keyed by exercise id. The ids match ExerciseRepository and the files in
 * assets/criteria, and the variants match the variants defined in those criteria files.
 */
object FormGuides {

    fun forExercise(id: String): FormGuide? = guides[id]

    private val guides: Map<String, FormGuide> = mapOf(

        // ---------------- Reps ----------------

        "pushup" to FormGuide(
            points = listOf(
                p("Setup", "Hands under your shoulders, arms straight, feet together or hip-width apart. Squeeze your glutes and brace your abs so your shoulders, hips and ankles form one straight line."),
                p("Lower", "Bend your elbows and lower as a single rigid plank. Keep your elbows about 45° from your body rather than flared out to the sides, and your neck in line with your spine."),
                p("Bottom", "Lower until your elbows reach about 90° and your chest is almost touching the floor. Your hips should neither sag toward the floor nor pike up."),
                p("Press", "Push the floor away until your arms are fully straight, keeping the same straight body line the whole way."),
            ),
            variants = listOf(
                v("Knee push-up", "Rest your knees on the floor. Your straight line now runs from your shoulders to your knees, so keep your hips extended instead of folding at the waist. Depth and lockout are the same as the standard push-up."),
                v("Wide push-up", "Place your hands clearly wider than your shoulders. Your elbows flare out a little more and the bottom position is judged slightly more forgiving, but you still lower your chest close to the floor, keep a straight body line and fully lock out."),
            ),
        ),

        "pullup" to FormGuide(
            points = listOf(
                p("Setup", "Take an overhand grip slightly wider than your shoulders and hang with your arms fully straight. Pull your shoulder blades gently down, keep your legs together and your feet off the floor."),
                p("Pull", "Drive your elbows down toward your ribs and your chest toward the bar. Keep your body in a tight, straight line without kicking or swinging."),
                p("Top", "Get your chin clearly over the bar without craning your neck forward."),
                p("Lower", "Lower under control until your arms are completely straight again before starting the next rep."),
            ),
            variants = listOf(
                v("Chin-up", "Use an underhand grip about shoulder-width apart. The standards stay the same: a full hang at the bottom, chin over the bar at the top and no swinging."),
                v("Neutral-grip pull-up", "Use parallel handles with your palms facing each other. The standards are the same as for the standard pull-up."),
                v("Assisted pull-up", "Use a band, machine or light foot support. Your feet may touch the floor or a band, and your chin only needs to reach bar height, but you still start from a full hang and pull with control."),
            ),
        ),

        "squat" to FormGuide(
            points = listOf(
                p("Setup", "Stand with your feet about shoulder-width apart and your toes turned out slightly. Stand tall with your chest up and core braced, arms out in front for balance."),
                p("Descend", "Sit your hips back and down together. Your knees follow the direction of your toes, your weight stays over the whole foot and your heels stay flat on the floor."),
                p("Bottom", "Lower until your hips reach at least knee height. Keep your chest up and your back flat, leaning your torso forward only as much as you need to balance."),
                p("Stand", "Drive up through your whole foot, extending your knees and hips together, until you are standing fully tall."),
            ),
            variants = listOf(
                v("Deep squat", "Go below parallel, so your hips drop clearly beneath your knees. Keep your heels down and your lower back from rounding at the bottom. If either one fails, stop at the depth where you can still hold the position."),
                v("Front-view squat", "Film from the front instead of the side. Your knees should track out over your toes and never cave inward, and your hips should stay level without shifting to one side. Stand all the way up at the top of each rep."),
            ),
        ),

        "dip" to FormGuide(
            points = listOf(
                p("Setup", "Support yourself on parallel bars with your arms straight and your feet off the floor. Press your shoulders down away from your ears and keep your chest tall."),
                p("Lower", "Bend your elbows and lower under control, with your elbows pointing back and staying close to your body. Do not swing or kick your legs."),
                p("Bottom", "Lower until your elbows reach about 90° and your shoulders are around elbow height. Going much deeper puts strain on the front of the shoulder."),
                p("Press", "Push up until your arms are fully locked out, with your shoulders still pressed down."),
            ),
            variants = listOf(
                v("Chest dip", "Lean your torso clearly forward at the bottom (at least about 15° from vertical) so more of the load moves onto your chest, and let your elbows flare slightly. Tuck your feet behind you and keep control of the lean."),
                v("Triceps dip", "Stay nearly upright, with your body vertical and your elbows tucked tightly back. Leaning forward more than a little is flagged in this version."),
                v("Assisted dip", "Use a band, machine or light foot support. Your feet may rest on a support, and the bottom position is judged slightly more forgiving. Keep the same straight-arm lockout and controlled lowering."),
            ),
        ),

        "bulgarian_split_squat" to FormGuide(
            points = listOf(
                p("Setup", "Stand about two feet in front of a bench and rest the top of your rear foot on it. Place your front foot far enough forward that your front shin stays almost vertical at the bottom, and stand tall."),
                p("Lower", "Bend your front knee and lower straight down, keeping your front heel flat and your front knee tracking over your middle toes. Your torso can lean slightly forward but stays controlled."),
                p("Bottom", "Lower until your front thigh is about parallel to the floor and your back knee is a few inches above it. Most of your weight stays on the front leg."),
                p("Stand", "Push through your whole front foot until your front leg is fully straight, with your hips level."),
            ),
            variants = listOf(
                v("Bodyweight", "No added load; keep your hands on your hips or crossed over your chest. This is the version to learn the balance and the depth."),
                v("Weighted", "Hold dumbbells at your sides, a weight at your chest or a barbell on your back. Torso control, depth and a flat front heel matter even more as the load goes up, so start light."),
            ),
        ),

        "archer_pushup" to FormGuide(
            points = listOf(
                p("Setup", "Start in a push-up position with your hands much wider than your shoulders (at least twice shoulder width) and your legs straight. Keep your body in one straight line with your hips square to the floor."),
                p("Lower", "Shift your weight toward one hand and bend only that elbow, lowering your chest toward that hand. Your other arm stays completely straight, reaching out to the side."),
                p("Bottom", "Lower until your working elbow reaches about 90° or deeper, while your hips stay level and do not rotate toward the working side."),
                p("Press", "Push back up through your working arm to the center until both arms are straight, then repeat on the other side."),
            ),
            variants = listOf(
                v("Assisted archer push-up", "Your straight arm may soften with a slight bend and help push, and the bottom position is judged slightly more forgiving. Keep your hips level and return to straight arms between reps."),
            ),
        ),

        "pike_pushup" to FormGuide(
            points = listOf(
                p("Setup", "Start in an inverted V with your hands about shoulder-width apart, your feet slightly wider than your hips and your legs straight. Keep your hips high and your arms in line with your back."),
                p("Lower", "Bend your elbows and lower your head forward and down in an arc toward a spot in front of your hands. Your elbows point back at about 45° and your hips stay high."),
                p("Bottom", "Lower until your elbows are at about 90° or deeper and your head has traveled past your hands, close to the floor. Do not let your hips drop into a regular push-up position."),
                p("Press", "Push back along the same arc until your arms are fully straight and your hips are high again."),
            ),
            variants = listOf(
                v("Elevated-feet pike push-up", "Put your feet on a bench or box so your hips rise and your torso gets steeper, closer to a handstand push-up. Keep your hips stacked high above your shoulders, with a tighter hip angle than the standard version."),
                v("Knees-bent pike push-up", "A slightly easier version: bend your knees a little if your hamstrings are tight. Your hips still stay clearly higher than your shoulders and your arms still reach full lockout."),
            ),
        ),

        "handstand_pushup" to FormGuide(
            points = listOf(
                p("Setup", "Kick up into a handstand with your hands about shoulder-width apart, fingers spread and arms locked. Push tall through your shoulders and keep your wrists, shoulders, hips and ankles roughly stacked in one line."),
                p("Lower", "Bend your elbows and lower your head slowly toward the floor, with your elbows angled back at about 45° rather than flared wide. Tuck your ribs in and squeeze your glutes so your back does not arch."),
                p("Bottom", "Lower until your head lightly touches the floor or a mat in front of your hands, with your elbows at about 90° or deeper."),
                p("Press", "Press back up until your arms are fully straight, keeping your body line without kicking or arching."),
            ),
            variants = listOf(
                v("Wall handstand push-up", "Rest your heels or chest against a wall for balance. Your body may lean a little more than in the freestanding version and a small back arch is tolerated, but keep your ribs tucked."),
                v("Freestanding handstand push-up", "No wall support. Keep your body stacked close to vertical through the whole rep and your ribs tucked. This is the hardest version because you have to hold your balance while pressing."),
            ),
        ),

        "hanging_leg_raise" to FormGuide(
            points = listOf(
                p("Setup", "Hang from a bar with an overhand grip about shoulder-width apart, your arms straight and your shoulders pulled gently down. Keep your legs together and still."),
                p("Raise", "Lift your straight legs by curling your pelvis up and using your abs, not by swinging. Your knees stay straight."),
                p("Top", "Raise your legs until they are at least horizontal, with your feet at or above hip height."),
                p("Lower", "Lower with control until your legs hang fully straight again, without letting your body swing before the next rep."),
            ),
            variants = listOf(
                v("Hanging knee raise", "Bend your knees and bring them toward your chest, curling your pelvis up at the top. Lower until your hips and legs hang straight. It is easier because the lever is shorter."),
                v("Strict toes-to-bar", "Keep your legs straight and raise them until your toes touch the bar. Your body should swing as little as possible: a small amount of movement is accepted, but kipping is not."),
            ),
        ),

        // ---------------- Holds ----------------

        "plank" to FormGuide(
            points = listOf(
                p("Setup", "Rest your forearms on the floor with your elbows directly under your shoulders and your forearms parallel. Rise onto your toes with your feet about hip-width apart."),
                p("Body line", "Hold one straight line from your head to your heels. Squeeze your glutes and brace your abs so your hips neither sag toward the floor nor rise into a pike."),
                p("Legs", "Keep your legs straight with your thighs tight."),
                p("Head and breathing", "Keep your neck neutral with your eyes on the floor just ahead of your hands, and breathe steadily."),
            ),
            variants = listOf(
                v("High plank", "Hold the top of a push-up with your arms straight and your hands directly under your shoulders. The body line is the same as in the forearm plank. Keep your arms straight and do not let your elbows bend."),
                v("Side plank", "Support yourself on one forearm with your elbow under your shoulder and your feet stacked or staggered. Lift your hips so your body makes a straight line from head to ankles, without letting your hips sink toward the floor or rotating your chest toward the floor or ceiling. Film from the front for this version."),
            ),
        ),

        "handstand" to FormGuide(
            points = listOf(
                p("Setup", "Place your hands about shoulder-width apart with your fingers spread, then kick up or walk up the wall with your arms locked."),
                p("Arms", "Keep your arms completely straight and push the floor away by shrugging your shoulders up toward your ears."),
                p("Body line", "Stack your wrists, shoulders, hips and ankles in one vertical line. Tuck your ribs in and squeeze your glutes so your back does not arch into a banana shape."),
                p("Legs", "Keep your legs straight and together with your toes pointed."),
                p("Head", "Look at the floor between or slightly past your hands, with your neck neutral."),
            ),
            variants = listOf(
                v("Wall handstand", "Your heels or chest rest against a wall, so a small lean is accepted (up to about 20° from vertical). Keep your arms straight and your ribs tucked. The wall should only be a light support."),
                v("Freestanding handstand", "No wall support. Your body has to stay close to vertical (within about 10°), and you balance with small corrections through your fingers and shoulders."),
                v("Tuck handstand", "Pull your knees in toward your chest while your hips stay stacked above your shoulders. Your arms stay straight and your knees stay bent, so a rounded back is fine here."),
            ),
        ),

        "human_flag" to FormGuide(
            points = listOf(
                p("Setup", "Grip a vertical pole with one hand high and one hand low, with your hands at least shoulder-width apart."),
                p("Arms", "Keep both arms completely straight. Your top arm pulls the pole toward you and your bottom arm pushes it away."),
                p("Body line", "Hold your body horizontal and straight from head to feet, parallel to the floor, with your hips lifted in line with your shoulders and not sagging toward the ground."),
                p("Legs", "Keep your legs together and straight with your toes pointed, and squeeze your glutes."),
            ),
            variants = listOf(
                v("Tuck flag", "Pull your knees toward your chest and keep your hips high. Your torso stays horizontal and your arms straight; the leg position is the only difference from the full flag."),
                v("Straddle flag", "Straighten and spread your legs apart. The wider the spread, the easier the lever. Your torso is still horizontal and your arms still straight."),
                v("Full flag", "Legs together and straight, so your whole body is one rigid horizontal line."),
            ),
        ),

        "front_lever" to FormGuide(
            points = listOf(
                p("Setup", "Hang from a bar with an overhand grip about shoulder-width apart and your arms completely straight. Pull your shoulder blades down and back before you lift."),
                p("Lift", "Raise your body until it is horizontal and facing up, driving the bar down toward your hips with your lats."),
                p("Body line", "Keep a straight line from your shoulders to your ankles, with your hips neither dropping nor piking. Squeeze your glutes and abs."),
                p("Arms and legs", "Your arms stay locked straight the whole time, and your legs stay together and straight with your toes pointed."),
            ),
            variants = listOf(
                v("Tuck front lever", "Pull your knees tightly to your chest. Your back and hips stay parallel to the floor and your arms stay straight. Holding the tuck shape matters more than a perfect line."),
                v("Advanced tuck front lever", "Keep your back flat and horizontal, but push your hips away from your chest so your knees open to about a right angle. Your hips stay level with your shoulders."),
                v("Straddle front lever", "Straighten your legs and spread them wide. The wider the spread, the easier it is. Your body stays horizontal and flat."),
                v("One-leg front lever", "Extend one leg straight in line with your body while the other knee stays tucked. Keep your hips level and alternate legs between holds."),
                v("Full front lever", "Legs together and straight, so your whole body is one horizontal line with no bend at the hips or knees."),
            ),
        ),

        "planche" to FormGuide(
            points = listOf(
                p("Setup", "Place your hands on the floor or parallettes at about shoulder-width, with your fingers pointing forward or slightly out. Lock your arms straight and push your shoulders forward past your hands."),
                p("Lean", "Lean your shoulders forward over and beyond your wrists. The lean is what lets your feet and hips leave the floor."),
                p("Body line", "Lift your body until it is horizontal. Keep a straight line from your shoulders to your ankles, with your hips level (not sagging and not piked), glutes squeezed and abs braced."),
                p("Arms and legs", "Your arms stay locked straight and your legs stay straight and together with your toes pointed. Keep your neck neutral."),
            ),
            variants = listOf(
                v("Tuck planche", "Pull your knees tightly to your chest, and your back may be slightly rounded. The forward lean is smaller than in the harder versions, but your arms stay locked straight."),
                v("Advanced tuck planche", "Flatten your back to horizontal and push your hips back so your knees open to about a right angle. Lean forward a little more than in the tuck."),
                v("Straddle planche", "Straighten your legs and spread them wide, with your body horizontal. You need a larger forward lean than in the tuck versions."),
                v("Full planche", "Legs together and straight, so your body is one horizontal line with a strong lean over your hands."),
            ),
        ),
    )
}
