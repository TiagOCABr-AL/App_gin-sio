package pt.bigorna.app.ui.tema

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/*
 * Formas e movimento (spec 04-design §4.1 e §6).
 * "Cantos quase retos": 2 dp em tudo, exceto círculos (séries, check, amostras de cor, dias do calendário)
 * e a folha de baixo (14 dp nos cantos de cima).
 */

/** 2 dp — botões, cartões, campos, etiquetas, barras. */
val Canto = RoundedCornerShape(2.dp)

/** Folha de baixo (bottom sheet): 14 dp nos cantos de cima. */
val CantoFolha = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)

/** Diálogo centrado (ecrãs ≥ 620 dp): 14 dp em todos os cantos. */
val CantoDialogo = RoundedCornerShape(14.dp)

/** Pílula (indicador da navegação ativa). */
val Pilula = RoundedCornerShape(percent = 50)

/** Círculos (séries, check, amostras de cor, dias, pontos vivos). */
val Circulo = CircleShape

val FormasBigorna = Shapes(
    extraSmall = Canto,
    small = Canto,
    medium = Canto,
    large = Canto,
    extraLarge = CantoFolha,
)

/** Curvas de animação da app web. */
object Curvas {
    /** `--curva` cubic-bezier(.2,.7,.2,1): geral (botões, aviso). */
    val Curva: Easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)
    /** SUAVE cubic-bezier(.22,.8,.3,1): folhas, barra de descanso, entrada de secção. */
    val Suave: Easing = CubicBezierEasing(0.22f, 0.8f, 0.3f, 1f)
    /** Saída acelerada cubic-bezier(.4,0,1,1). */
    val Acelera: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
    /** Ressalto do banner de recorde cubic-bezier(.2,1.3,.4,1). */
    val Ressalto: Easing = CubicBezierEasing(0.2f, 1.3f, 0.4f, 1f)
}

/** Durações (ms) da app web. */
object Duracoes {
    const val ESTADO = 150
    const val PILULA = 200
    const val PREMIR = 100
    const val FOLHA = 340
    const val VEU = 240
    const val ENTRADA_SECCAO = 320
    const val SAIDA_SECCAO = 200
    const val BARRA_DESCANSO = 320
    const val AVISO = 300
    const val AVISO_VISIVEL = 3200L
    const val RECORDE = 450
    const val RECORDE_VISIVEL = 5000L
}
