package pt.bigorna.core.modelo

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Modelos de dados da BIGorna.
 *
 * Os nomes dos campos são EXATAMENTE os da app web (docs JSON guardados no servidor), para que as cópias
 * "treinos-v1"/"treinos-v2" e o servidor usem a mesma forma. Todos os campos têm valor por defeito para
 * ler documentos antigos ou incompletos sem falhar (ver Json em Formato.kt).
 *
 * Datas de documentos em milissegundos desde a época (como Date.now() em JS).
 */

/** Tipo de exercício: decide que campos uma série regista. */
@Serializable
enum class TipoEx(val cod: String) {
    @SerialName("kg") KG("kg"),        // peso e repetições
    @SerialName("pc") PC("pc"),        // peso corporal + carga extra opcional
    @SerialName("reps") REPS("reps"),  // só repetições
    @SerialName("tempo") TEMPO("tempo"), // tempo (seg)
    @SerialName("dist") DIST("dist");  // distância (km) e tempo (min)

    companion object {
        fun de(cod: String?): TipoEx = entries.firstOrNull { it.cod == cod } ?: KG
    }
}

/** Tipo de série: N normal, A aquecimento, F até à falha, D drop set. */
@Serializable
enum class TipoSerie {
    @SerialName("N") N,
    @SerialName("A") A,
    @SerialName("F") F,
    @SerialName("D") D,
}

/** Campo numérico de uma série. */
enum class CampoSerie(val chave: String) { KG("kg"), REPS("reps"), SEG("seg"), KM("km"), MIN("min") }

@Serializable
data class Exercicio(
    val id: String,
    val nome: String = "",
    val grupo: String = "Outro",
    val equip: String = "Outro",
    val tipo: TipoEx = TipoEx.KG,
    /** Fração do peso corporal levantada (0, 0.5, 0.65, 0.85, 1). */
    val pctCorp: Double = 0.0,
    /** Soft delete: escondido das listas mas resolvível por id (treinos antigos). */
    val apagado: Boolean = false,
    /** true nos exercícios da biblioteca embutida (ids "b-..."). Nunca é gravado. */
    @kotlinx.serialization.Transient val base: Boolean = false,
)

@Serializable
data class Serie(
    val tipo: TipoSerie = TipoSerie.N,
    /** null em documentos antigos: conta como feita (ver [feita]). */
    val feito: Boolean? = null,
    val kg: Double? = null,
    val reps: Double? = null,
    val seg: Double? = null,
    val km: Double? = null,
    val min: Double? = null,
    /** 6, 6.5 ... 10; null = sem RPE. */
    val rpe: Double? = null,
    val nota: String? = null,
) {
    val feita: Boolean get() = feito != false

    fun valor(c: CampoSerie): Double? = when (c) {
        CampoSerie.KG -> kg
        CampoSerie.REPS -> reps
        CampoSerie.SEG -> seg
        CampoSerie.KM -> km
        CampoSerie.MIN -> min
    }

    fun com(c: CampoSerie, v: Double?): Serie = when (c) {
        CampoSerie.KG -> copy(kg = v)
        CampoSerie.REPS -> copy(reps = v)
        CampoSerie.SEG -> copy(seg = v)
        CampoSerie.KM -> copy(km = v)
        CampoSerie.MIN -> copy(min = v)
    }
}

/** Objetivo vindo da rotina (só existe no treino em curso). reps é texto livre: "10", "8-12". */
@Serializable
data class Alvo(val reps: String = "", val kg: Double? = null)

@Serializable
data class ExTreino(
    val exId: String,
    /** Nota desta sessão (diferente da nota fixa do exercício). */
    val nota: String = "",
    /** Id de superset: exercícios consecutivos com o mesmo ss formam um superset. */
    val ss: String? = null,
    /** Descanso em segundos. */
    val descanso: Int? = null,
    val alvo: Alvo? = null,
    val sugKg: Double? = null,
    val semSug: Boolean? = null,
    val semAq: Boolean? = null,
    val series: List<Serie> = emptyList(),
)

/** Treino terminado (coleção "treinos") ou treino em curso ("ativo": sem fim/notas/prs, com alvo). */
@Serializable
data class Treino(
    val id: String,
    val nome: String = "",
    val rotinaId: String? = null,
    val inicio: Long = 0,
    val fim: Long? = null,
    val notas: String = "",
    /** Nº de exercícios com recorde, calculado ao gravar (cache). */
    val prs: Int? = null,
    /** "hevy" nos treinos importados do Hevy. */
    val importado: String? = null,
    val exercicios: List<ExTreino> = emptyList(),
)

@Serializable
data class ExRotina(
    val exId: String,
    val series: Int = 3,
    /** Objetivo em texto livre: "10", "8-12", "45" (segundos se tipo tempo). */
    val reps: String = "",
    val kg: Double? = null,
    val descanso: Int = 90,
    val ss: String? = null,
)

@Serializable
data class Rotina(
    val id: String,
    val nome: String = "",
    val notas: String = "",
    val ordem: Int = 0,
    val exercicios: List<ExRotina> = emptyList(),
)

@Serializable
data class Medida(
    val id: String,
    /** Data escolhida, às 12:00 locais (ms). */
    val data: Long = 0,
    val notas: String = "",
    val peso: Double? = null,
    val gordura: Double? = null,
    val cintura: Double? = null,
    val peito: Double? = null,
    val anca: Double? = null,
    val braco: Double? = null,
    val coxa: Double? = null,
    val gemeo: Double? = null,
)

/** Documento definicoes/geral. */
@Serializable
data class Definicoes(
    /** "" = laranja padrão; senão "#rrggbb". */
    val cor: String = "",
    /** "auto", "claro" ou "escuro". */
    val tema: String = "auto",
    /** Descanso por defeito em segundos. */
    val descanso: Int = 90,
    /** Incremento da sobrecarga progressiva (kg). */
    val incKg: Double = 2.5,
    val sugestoes: Boolean = true,
    val som: Boolean = true,
    val vibrar: Boolean = true,
    val ecra: Boolean = true,
    val notif: Boolean = true,
)

/** Perfil da conta (todas as chaves opcionais). */
@Serializable
data class Perfil(
    val nome: String? = null,
    val sexo: String? = null,
    /** "YYYY-MM-DD". */
    val nascimento: String? = null,
    val objetivo: String? = null,
    val experiencia: String? = null,
    /** cm, 50..260. */
    val altura: Double? = null,
)

/** Conta autenticada. */
data class Conta(
    val uid: String,
    val nome: String,
    val admin: Boolean,
    /** ms */
    val criado: Long,
    val perfil: Perfil = Perfil(),
    /** As outras contas veem os treinos desta? null = o servidor ainda não tem a partilha. */
    val partilha: Boolean? = null,
)

/** Linha da lista de contas (Definições → Contas, só admin). */
data class ResumoConta(
    val uid: String,
    val nome: String,
    val admin: Boolean,
    /** ms */
    val criado: Long,
    /** Nº de treinos guardados. */
    val treinos: Int,
    /** Última utilização (ms), ou null. */
    val visto: Long?,
)

/**
 * Tudo o que a app sabe do utilizador, num só valor imutável.
 * - [exercicios]: só os exercícios criados pelo utilizador (a biblioteca está em Biblioteca.kt).
 * - [treinos]: ordenados por inicio DESCENDENTE.
 * - [medidas]: ordenadas por data ASCENDENTE.
 * - [rotinas]: ordenadas por (ordem, nome).
 */
data class Estado(
    val carregado: Boolean = false,
    val exercicios: List<Exercicio> = emptyList(),
    val rotinas: List<Rotina> = emptyList(),
    val treinos: List<Treino> = emptyList(),
    val medidas: List<Medida> = emptyList(),
    val def: Definicoes = Definicoes(),
    /** exId → nota fixa. */
    val notasEx: Map<String, String> = emptyMap(),
    val ativo: Treino? = null,
)
