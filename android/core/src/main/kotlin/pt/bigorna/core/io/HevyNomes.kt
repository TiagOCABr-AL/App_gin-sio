package pt.bigorna.core.io

/*
 * GERADO mecanicamente a partir de static/biblioteca.js (constante HEVY) com node. Não editar à mão.
 */

/**
 * Nomes de exercícios do Hevy (em inglês, correspondência exata, sensível a maiúsculas) e o slug do
 * exercício correspondente na biblioteca (o id é "b-" + slug).
 *
 * Elevações e flexões com peso são exercícios à parte; nos restantes, a versão "(Weighted)" junta-se à
 * versão sem carga e a carga fica no campo +kg.
 */
object HevyNomes {
    /** 87 entradas, pela ordem da app web. */
    val MAPA: Map<String, String> = linkedMapOf(
        "Assisted Pistol Squats" to "pistol-assistido",
        "Behind The Head Pull Up" to "elevacoes-atras",
        "Bent Over Row (Barbell)" to "remada-curvada-barra",
        "Bent Over Row (Dumbbell)" to "remada-curvada-halteres",
        "Bicep Curl (Barbell)" to "curl-barra",
        "Bicep Curl (Dumbbell)" to "curl-halteres",
        "Bicep Curl (Band)" to "curl-elastico",
        "Bulgarian Split Squat (Dumbbell)" to "agachamento-bulgaro",
        "Bulgarian Split Squat" to "agachamento-bulgaro",
        "Chest Fly (Dumbbell)" to "aberturas-halteres",
        "Chin Up" to "elevacoes-supinadas",
        "Chin Up (Weighted)" to "elevacoes-supinadas-peso",
        "Concentration Curl" to "curl-concentrado",
        "Crunch" to "abdominal-crunch",
        "Dead Hang" to "suspensao-barra",
        "Decline Push Up" to "flexoes-declinadas",
        "Diamond Push Up" to "flexoes-diamante",
        "Weighted Diamond Push Up" to "flexoes-diamante-peso",
        "Dumbbell Row" to "remada-halter",
        "Good Morning (Barbell)" to "good-morning-barra",
        "Hammer Curl (Dumbbell)" to "curl-martelo",
        "Inverted Row" to "remada-invertida",
        "Lateral Raise (Dumbbell)" to "elevacao-lateral",
        "Lateral Raise (Band)" to "elevacao-lateral-elastico",
        "Low Row (Suspension)" to "remada-suspensao",
        "Lying Neck Curls" to "pescoco-flexao",
        "Lying Neck Curls (Weighted)" to "pescoco-flexao",
        "Lying Neck Extension" to "pescoco-extensao",
        "Lying Neck Extension (Weighted)" to "pescoco-extensao",
        "Overhead Press (Dumbbell)" to "press-ombros-halteres",
        "Overhead Press (Barbell)" to "press-militar-barra",
        "Arnold Press (Dumbbell)" to "press-arnold",
        "Pike Pushup" to "flexoes-pike",
        "Plank" to "prancha",
        "Pull Up" to "elevacoes",
        "Pull Up (Weighted)" to "elevacoes-peso",
        "Pull Up (Assisted)" to "elevacoes-assistidas",
        "Push Up" to "flexoes",
        "Push Up (Weighted)" to "flexoes-peso",
        "Push Up (Knees)" to "flexoes-joelhos",
        "Rear Delt Reverse Fly (Dumbbell)" to "aberturas-invertidas",
        "Ring Dips" to "fundos-argolas",
        "Chest Dip" to "fundos-paralelas",
        "Bench Dip" to "fundos-banco",
        "Romanian Deadlift (Barbell)" to "peso-morto-romeno-barra",
        "Romanian Deadlift (Dumbbell)" to "peso-morto-romeno-halteres",
        "Deadlift (Barbell)" to "peso-morto-barra",
        "Russian Twist (Weighted)" to "russian-twist",
        "Russian Twist (Bodyweight)" to "russian-twist",
        "Scapular Pull Ups" to "elevacoes-escapulares",
        "Seated Palms Up Wrist Curl" to "curl-pulso",
        "Seated Wrist Extension (Barbell)" to "extensao-pulso-barra",
        "Shrug (Dumbbell)" to "encolhimento-halteres",
        "Side Plank" to "prancha-lateral",
        "Single Arm Leaning Lateral Raise" to "elevacao-lateral-inclinada",
        "Single Arm Tricep Extension (Dumbbell)" to "extensao-triceps-um-braco",
        "Sissy Squat (Weighted)" to "sissy-squat",
        "Sissy Squat" to "sissy-squat",
        "Sit Up (Weighted)" to "sit-up",
        "Sit Up" to "sit-up",
        "Skullcrusher (Barbell)" to "testa-barra",
        "Skullcrusher (Dumbbell)" to "testa-halteres",
        "Squat (Barbell)" to "agachamento-barra",
        "Squat (Bodyweight)" to "agachamento-livre",
        "Goblet Squat" to "agachamento-goblet",
        "Standing Calf Raise (Barbell)" to "gemeos-barra",
        "Standing Calf Raise (Dumbbell)" to "gemeos-pe",
        "Superman" to "superman",
        "Triceps Extension (Dumbbell)" to "extensao-triceps-halter",
        "Triceps Kickback (Dumbbell)" to "kickback",
        "Zottman Curl (Dumbbell)" to "curl-zottman",
        "Hip Thrust (Barbell)" to "hip-thrust-barra",
        "Glute Bridge" to "ponte-gluteos",
        "Lunge (Dumbbell)" to "lunge-halteres",
        "Lunge" to "lunge-livre",
        "Bench Press (Dumbbell)" to "supino-halteres",
        "Bench Press (Barbell)" to "supino-barra",
        "Incline Bench Press (Dumbbell)" to "supino-inclinado-halteres",
        "Kettlebell Swing" to "kettlebell-swing",
        "Leg Raise Parallel Bars" to "elevacao-pernas",
        "Lying Leg Raise" to "elevacao-pernas",
        "Mountain Climber" to "mountain-climbers",
        "Burpee" to "burpees",
        "Jumping Jack" to "polichinelos",
        "Jump Rope" to "saltar-corda",
        "Running" to "corrida",
        "Walking" to "caminhada",
    )

    /** Id do exercício da biblioteca para um nome do Hevy (já sem espaços à volta), ou null se não estiver na tabela. */
    fun id(titulo: String): String? = MAPA[titulo]?.let { "b-" + it }
}
