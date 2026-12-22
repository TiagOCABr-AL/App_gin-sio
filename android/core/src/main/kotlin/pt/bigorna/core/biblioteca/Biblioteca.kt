package pt.bigorna.core.biblioteca

import pt.bigorna.core.modelo.ExRotina
import pt.bigorna.core.modelo.Exercicio
import pt.bigorna.core.modelo.Rotina
import pt.bigorna.core.modelo.TipoEx

// FICHEIRO GERADO mecanicamente a partir de static/biblioteca.js (avaliado com node). Não editar à mão:
// os testes (BibliotecaTest) comparam-no com o ficheiro original.

/**
 * Biblioteca de exercícios embutida na aplicação (cópia exata de `static/biblioteca.js`).
 *
 * Os ids são `"b-" + slug` e ficam gravados nos treinos, rotinas e notas: nunca os mudar.
 * A ordem de [EXERCICIOS] é a do ficheiro original (as listas ordenam por nome ao mostrar).
 */
object Biblioteca {
    /** Grupos musculares, por esta ordem (seletores e filtros). */
    val GRUPOS: List<String> = listOf("Peito", "Costas", "Ombros", "Bíceps", "Tríceps", "Antebraço", "Quadríceps", "Posteriores", "Glúteos", "Gémeos", "Abdominais", "Pescoço", "Cardio", "Corpo inteiro", "Outro")

    /** Equipamentos, por esta ordem. */
    val EQUIPAMENTOS: List<String> = listOf("Halteres", "Barra", "Kettlebell", "Elástico", "Peso corporal", "Banco", "Suspensão", "Máquina", "Polia", "Outro")

    /**
     * Parte aproximada do peso corporal que cada exercício levanta, para o volume do treino (slug sem `b-` → fração).
     * Exercícios fora desta lista não contam o peso corporal.
     */
    val PCT_CORPORAL: Map<String, Double> = linkedMapOf(
        "flexoes" to 0.65,
        "flexoes-peso" to 0.65,
        "flexoes-joelhos" to 0.5,
        "flexoes-inclinadas" to 0.55,
        "flexoes-declinadas" to 0.7,
        "flexoes-diamante" to 0.65,
        "flexoes-diamante-peso" to 0.65,
        "flexoes-pike" to 0.7,
        "elevacoes" to 1.0,
        "elevacoes-peso" to 1.0,
        "elevacoes-supinadas" to 1.0,
        "elevacoes-supinadas-peso" to 1.0,
        "elevacoes-atras" to 1.0,
        "elevacoes-assistidas" to 0.7,
        "elevacoes-escapulares" to 1.0,
        "fundos-paralelas" to 1.0,
        "fundos-argolas" to 1.0,
        "fundos-banco" to 0.7,
        "remada-invertida" to 0.6,
        "remada-suspensao" to 0.6,
        "agachamento-livre" to 0.85,
        "agachamento-salto" to 0.85,
        "lunge-livre" to 0.85,
        "pistol-assistido" to 0.85,
        "sissy-squat" to 0.85,
        "gemeos-uma-perna" to 1.0,
    )

    /** Os 126 exercícios da biblioteca (base = true). */
    val EXERCICIOS: List<Exercicio> = listOf(
        ex("supino-halteres", "Supino com halteres", "Peito", "Halteres", TipoEx.KG),
        ex("supino-inclinado-halteres", "Supino inclinado com halteres", "Peito", "Halteres", TipoEx.KG),
        ex("aberturas-halteres", "Aberturas com halteres", "Peito", "Halteres", TipoEx.KG),
        ex("supino-barra", "Supino com barra", "Peito", "Barra", TipoEx.KG),
        ex("supino-inclinado-barra", "Supino inclinado com barra", "Peito", "Barra", TipoEx.KG),
        ex("flexoes", "Flexões", "Peito", "Peso corporal", TipoEx.REPS),
        ex("flexoes-peso", "Flexões com peso", "Peito", "Peso corporal", TipoEx.KG),
        ex("flexoes-joelhos", "Flexões com joelhos no chão", "Peito", "Peso corporal", TipoEx.PC),
        ex("flexoes-inclinadas", "Flexões inclinadas (mãos elevadas)", "Peito", "Peso corporal", TipoEx.PC),
        ex("pullover-halter", "Pullover com halter", "Peito", "Halteres", TipoEx.KG),
        ex("press-peito-elastico", "Press de peito com elástico", "Peito", "Elástico", TipoEx.REPS),
        ex("aberturas-elastico", "Aberturas com elástico", "Peito", "Elástico", TipoEx.REPS),
        ex("fundos-paralelas", "Fundos nas paralelas", "Peito", "Peso corporal", TipoEx.PC),
        ex("remada-halter", "Remada unilateral com halter", "Costas", "Halteres", TipoEx.KG),
        ex("remada-curvada-halteres", "Remada curvada com halteres", "Costas", "Halteres", TipoEx.KG),
        ex("remada-curvada-barra", "Remada curvada com barra", "Costas", "Barra", TipoEx.KG),
        ex("elevacoes", "Elevações na barra", "Costas", "Peso corporal", TipoEx.REPS),
        ex("elevacoes-peso", "Elevações na barra com peso", "Costas", "Peso corporal", TipoEx.KG),
        ex("elevacoes-assistidas", "Elevações assistidas com elástico", "Costas", "Elástico", TipoEx.REPS),
        ex("remada-invertida", "Remada invertida", "Costas", "Peso corporal", TipoEx.PC),
        ex("puxada-elastico", "Puxada com elástico", "Costas", "Elástico", TipoEx.REPS),
        ex("remada-elastico", "Remada com elástico", "Costas", "Elástico", TipoEx.REPS),
        ex("peso-morto-barra", "Peso morto com barra", "Costas", "Barra", TipoEx.KG),
        ex("superman", "Superman", "Costas", "Peso corporal", TipoEx.PC),
        ex("remada-kettlebell", "Remada com kettlebell", "Costas", "Kettlebell", TipoEx.KG),
        ex("puxada-polia", "Puxada na polia alta", "Costas", "Polia", TipoEx.KG),
        ex("press-ombros-halteres", "Press de ombros com halteres", "Ombros", "Halteres", TipoEx.KG),
        ex("press-arnold", "Press Arnold", "Ombros", "Halteres", TipoEx.KG),
        ex("elevacao-lateral", "Elevação lateral com halteres", "Ombros", "Halteres", TipoEx.KG),
        ex("elevacao-frontal", "Elevação frontal com halteres", "Ombros", "Halteres", TipoEx.KG),
        ex("aberturas-invertidas", "Aberturas invertidas com halteres", "Ombros", "Halteres", TipoEx.KG),
        ex("press-militar-barra", "Press militar com barra", "Ombros", "Barra", TipoEx.KG),
        ex("elevacao-lateral-elastico", "Elevação lateral com elástico", "Ombros", "Elástico", TipoEx.REPS),
        ex("face-pull-elastico", "Face pull com elástico", "Ombros", "Elástico", TipoEx.REPS),
        ex("pull-apart-elastico", "Afastamento com elástico (pull-apart)", "Ombros", "Elástico", TipoEx.REPS),
        ex("flexoes-pike", "Flexões pike", "Ombros", "Peso corporal", TipoEx.PC),
        ex("press-kettlebell", "Press com kettlebell", "Ombros", "Kettlebell", TipoEx.KG),
        ex("curl-halteres", "Curl de bíceps com halteres", "Bíceps", "Halteres", TipoEx.KG),
        ex("curl-martelo", "Curl martelo", "Bíceps", "Halteres", TipoEx.KG),
        ex("curl-concentrado", "Curl concentrado", "Bíceps", "Halteres", TipoEx.KG),
        ex("curl-inclinado", "Curl inclinado com halteres", "Bíceps", "Halteres", TipoEx.KG),
        ex("curl-barra", "Curl com barra", "Bíceps", "Barra", TipoEx.KG),
        ex("curl-elastico", "Curl com elástico", "Bíceps", "Elástico", TipoEx.REPS),
        ex("extensao-triceps-halter", "Extensão de tríceps acima da cabeça", "Tríceps", "Halteres", TipoEx.KG),
        ex("kickback", "Coice de tríceps (kickback)", "Tríceps", "Halteres", TipoEx.KG),
        ex("testa-halteres", "Extensão deitada (testa) com halteres", "Tríceps", "Halteres", TipoEx.KG),
        ex("fundos-banco", "Fundos no banco", "Tríceps", "Banco", TipoEx.PC),
        ex("flexoes-diamante", "Flexões diamante", "Tríceps", "Peso corporal", TipoEx.REPS),
        ex("flexoes-diamante-peso", "Flexões diamante com peso", "Tríceps", "Peso corporal", TipoEx.KG),
        ex("extensao-triceps-elastico", "Extensão de tríceps com elástico", "Tríceps", "Elástico", TipoEx.REPS),
        ex("supino-fechado", "Supino pega fechada", "Tríceps", "Barra", TipoEx.KG),
        ex("curl-pulso", "Flexão de pulso com halter", "Antebraço", "Halteres", TipoEx.KG),
        ex("farmer-walk", "Caminhada do agricultor", "Antebraço", "Halteres", TipoEx.TEMPO),
        ex("agachamento-goblet", "Agachamento goblet", "Quadríceps", "Halteres", TipoEx.KG),
        ex("agachamento-barra", "Agachamento com barra", "Quadríceps", "Barra", TipoEx.KG),
        ex("agachamento-livre", "Agachamento livre", "Quadríceps", "Peso corporal", TipoEx.PC),
        ex("agachamento-bulgaro", "Agachamento búlgaro", "Quadríceps", "Halteres", TipoEx.KG),
        ex("lunge-halteres", "Afundos com halteres", "Quadríceps", "Halteres", TipoEx.KG),
        ex("lunge-livre", "Afundos", "Quadríceps", "Peso corporal", TipoEx.PC),
        ex("lunge-caminhar", "Afundos a caminhar", "Quadríceps", "Halteres", TipoEx.KG),
        ex("step-up", "Subida ao banco (step-up)", "Quadríceps", "Halteres", TipoEx.KG),
        ex("wall-sit", "Cadeira na parede", "Quadríceps", "Peso corporal", TipoEx.TEMPO),
        ex("agachamento-salto", "Agachamento com salto", "Quadríceps", "Peso corporal", TipoEx.PC),
        ex("agachamento-elastico", "Agachamento com elástico", "Quadríceps", "Elástico", TipoEx.REPS),
        ex("leg-press", "Leg press", "Quadríceps", "Máquina", TipoEx.KG),
        ex("extensao-pernas", "Extensão de pernas", "Quadríceps", "Máquina", TipoEx.KG),
        ex("peso-morto-romeno-halteres", "Peso morto romeno com halteres", "Posteriores", "Halteres", TipoEx.KG),
        ex("peso-morto-romeno-barra", "Peso morto romeno com barra", "Posteriores", "Barra", TipoEx.KG),
        ex("peso-morto-uma-perna", "Peso morto a uma perna", "Posteriores", "Halteres", TipoEx.KG),
        ex("good-morning-elastico", "Good morning com elástico", "Posteriores", "Elástico", TipoEx.REPS),
        ex("curl-femoral-bola", "Curl femoral na bola", "Posteriores", "Outro", TipoEx.PC),
        ex("curl-femoral-maquina", "Curl femoral", "Posteriores", "Máquina", TipoEx.KG),
        ex("hip-thrust-halter", "Hip thrust com halter", "Glúteos", "Halteres", TipoEx.KG),
        ex("hip-thrust-barra", "Hip thrust com barra", "Glúteos", "Barra", TipoEx.KG),
        ex("ponte-gluteos", "Ponte de glúteos", "Glúteos", "Peso corporal", TipoEx.PC),
        ex("ponte-uma-perna", "Ponte de glúteos a uma perna", "Glúteos", "Peso corporal", TipoEx.PC),
        ex("kettlebell-swing", "Swing com kettlebell", "Glúteos", "Kettlebell", TipoEx.KG),
        ex("abducao-elastico", "Abdução com elástico", "Glúteos", "Elástico", TipoEx.REPS),
        ex("passada-lateral-elastico", "Passada lateral com elástico", "Glúteos", "Elástico", TipoEx.REPS),
        ex("coice-gluteo", "Coice de glúteo (4 apoios)", "Glúteos", "Elástico", TipoEx.REPS),
        ex("agachamento-sumo", "Agachamento sumo", "Glúteos", "Halteres", TipoEx.KG),
        ex("gemeos-pe", "Elevação de gémeos em pé", "Gémeos", "Halteres", TipoEx.KG),
        ex("gemeos-uma-perna", "Elevação de gémeos a uma perna", "Gémeos", "Peso corporal", TipoEx.PC),
        ex("prancha", "Prancha", "Abdominais", "Peso corporal", TipoEx.TEMPO),
        ex("prancha-lateral", "Prancha lateral", "Abdominais", "Peso corporal", TipoEx.TEMPO),
        ex("abdominal-crunch", "Abdominal (crunch)", "Abdominais", "Peso corporal", TipoEx.PC),
        ex("elevacao-pernas", "Elevação de pernas deitada", "Abdominais", "Peso corporal", TipoEx.PC),
        ex("bicicleta", "Abdominal bicicleta", "Abdominais", "Peso corporal", TipoEx.PC),
        ex("russian-twist", "Russian twist", "Abdominais", "Halteres", TipoEx.KG),
        ex("dead-bug", "Dead bug", "Abdominais", "Peso corporal", TipoEx.PC),
        ex("hollow-hold", "Hollow hold", "Abdominais", "Peso corporal", TipoEx.TEMPO),
        ex("mountain-climbers", "Mountain climbers", "Abdominais", "Peso corporal", TipoEx.PC),
        ex("pallof-elastico", "Pallof press com elástico", "Abdominais", "Elástico", TipoEx.REPS),
        ex("corrida", "Corrida", "Cardio", "Outro", TipoEx.DIST),
        ex("caminhada", "Caminhada", "Cardio", "Outro", TipoEx.DIST),
        ex("bicicleta-estatica", "Bicicleta estática", "Cardio", "Máquina", TipoEx.DIST),
        ex("passadeira", "Passadeira", "Cardio", "Máquina", TipoEx.DIST),
        ex("remo-maquina", "Remo (máquina)", "Cardio", "Máquina", TipoEx.DIST),
        ex("saltar-corda", "Saltar à corda", "Cardio", "Outro", TipoEx.TEMPO),
        ex("polichinelos", "Polichinelos", "Cardio", "Peso corporal", TipoEx.PC),
        ex("burpees", "Burpees", "Corpo inteiro", "Peso corporal", TipoEx.PC),
        ex("thruster-halteres", "Thruster com halteres", "Corpo inteiro", "Halteres", TipoEx.KG),
        ex("clean-press-kettlebell", "Clean and press com kettlebell", "Corpo inteiro", "Kettlebell", TipoEx.KG),
        ex("turkish-get-up", "Turkish get-up", "Corpo inteiro", "Kettlebell", TipoEx.KG),
        ex("man-maker", "Man maker com halteres", "Corpo inteiro", "Halteres", TipoEx.KG),
        ex("elevacoes-supinadas", "Elevações supinadas (chin-up)", "Costas", "Peso corporal", TipoEx.REPS),
        ex("elevacoes-supinadas-peso", "Elevações supinadas com peso", "Costas", "Peso corporal", TipoEx.KG),
        ex("elevacoes-atras", "Elevações atrás da cabeça", "Costas", "Peso corporal", TipoEx.PC),
        ex("elevacoes-escapulares", "Elevações escapulares", "Costas", "Peso corporal", TipoEx.PC),
        ex("remada-suspensao", "Remada baixa em suspensão", "Costas", "Suspensão", TipoEx.PC),
        ex("encolhimento-halteres", "Encolhimento de ombros com halteres", "Costas", "Halteres", TipoEx.KG),
        ex("good-morning-barra", "Good morning com barra", "Posteriores", "Barra", TipoEx.KG),
        ex("flexoes-declinadas", "Flexões declinadas (pés elevados)", "Peito", "Peso corporal", TipoEx.PC),
        ex("fundos-argolas", "Fundos nas argolas", "Peito", "Suspensão", TipoEx.PC),
        ex("elevacao-lateral-inclinada", "Elevação lateral inclinada a um braço", "Ombros", "Halteres", TipoEx.KG),
        ex("extensao-triceps-um-braco", "Extensão de tríceps a um braço com halter", "Tríceps", "Halteres", TipoEx.KG),
        ex("testa-barra", "Extensão deitada (testa) com barra", "Tríceps", "Barra", TipoEx.KG),
        ex("curl-zottman", "Curl Zottman", "Bíceps", "Halteres", TipoEx.KG),
        ex("extensao-pulso-barra", "Extensão de pulso com barra", "Antebraço", "Barra", TipoEx.KG),
        ex("suspensao-barra", "Suspensão na barra (dead hang)", "Antebraço", "Peso corporal", TipoEx.TEMPO),
        ex("pistol-assistido", "Pistol squat assistido", "Quadríceps", "Peso corporal", TipoEx.PC),
        ex("sissy-squat", "Sissy squat", "Quadríceps", "Peso corporal", TipoEx.PC),
        ex("gemeos-barra", "Elevação de gémeos com barra", "Gémeos", "Barra", TipoEx.KG),
        ex("sit-up", "Abdominal completo (sit-up)", "Abdominais", "Peso corporal", TipoEx.PC),
        ex("pescoco-flexao", "Flexão do pescoço deitada", "Pescoço", "Peso corporal", TipoEx.PC),
        ex("pescoco-extensao", "Extensão do pescoço deitada", "Pescoço", "Peso corporal", TipoEx.PC),
    )

    /**
     * As 4 rotinas de exemplo ("Usar 4 rotinas de exemplo"). São modelos: `id` vazio, `ordem` 0 e notas vazias;
     * usar `Rotinas.exemplos(...)` para criar as rotinas a gravar (com id, notas e ordem).
     */
    val ROTINAS_EXEMPLO: List<Rotina> = listOf(
        Rotina(id = "", nome = "Corpo inteiro A", exercicios = listOf(
            ExRotina(exId = "b-agachamento-goblet", series = 3, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-supino-halteres", series = 3, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-remada-halter", series = 3, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-hip-thrust-halter", series = 3, reps = "12", kg = null, descanso = 90),
            ExRotina(exId = "b-prancha", series = 3, reps = "40", kg = null, descanso = 90),
        )),
        Rotina(id = "", nome = "Corpo inteiro B", exercicios = listOf(
            ExRotina(exId = "b-peso-morto-romeno-halteres", series = 3, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-press-ombros-halteres", series = 3, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-agachamento-bulgaro", series = 3, reps = "8", kg = null, descanso = 90),
            ExRotina(exId = "b-puxada-elastico", series = 3, reps = "12", kg = null, descanso = 90),
            ExRotina(exId = "b-elevacao-pernas", series = 3, reps = "12", kg = null, descanso = 90),
        )),
        Rotina(id = "", nome = "Superior", exercicios = listOf(
            ExRotina(exId = "b-supino-halteres", series = 4, reps = "8", kg = null, descanso = 90),
            ExRotina(exId = "b-remada-curvada-halteres", series = 4, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-press-ombros-halteres", series = 3, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-elevacao-lateral", series = 3, reps = "12", kg = null, descanso = 90),
            ExRotina(exId = "b-curl-halteres", series = 3, reps = "12", kg = null, descanso = 90),
            ExRotina(exId = "b-extensao-triceps-halter", series = 3, reps = "12", kg = null, descanso = 90),
        )),
        Rotina(id = "", nome = "Inferior", exercicios = listOf(
            ExRotina(exId = "b-agachamento-goblet", series = 4, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-peso-morto-romeno-halteres", series = 4, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-lunge-halteres", series = 3, reps = "10", kg = null, descanso = 90),
            ExRotina(exId = "b-hip-thrust-halter", series = 3, reps = "12", kg = null, descanso = 90),
            ExRotina(exId = "b-gemeos-pe", series = 3, reps = "15", kg = null, descanso = 90),
            ExRotina(exId = "b-prancha", series = 3, reps = "45", kg = null, descanso = 90),
        )),
    )

    private fun ex(slug: String, nome: String, grupo: String, equip: String, tipo: TipoEx) =
        Exercicio(id = "b-$slug", nome = nome, grupo = grupo, equip = equip, tipo = tipo, pctCorp = PCT_CORPORAL[slug] ?: 0.0, base = true)
}
