package pt.bigorna.app.ui.comp

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Ícones desenhados à mão da app web (copiados de `index.html` / `app.js`), como ImageVector.
 * Todos são pintados a preto e devem ser usados com `Icon(..., tint = cor)` (o tint substitui a cor).
 *
 * Os ícones genéricos (definições, mais, chevron, olho…) vêm de `Icons.*` do material-icons-extended.
 */
object IconesBigorna {

    private fun preenchido(nome: String, d: String, lado: Float = 24f, regra: PathFillType = PathFillType.NonZero) =
        ImageVector.Builder(name = nome, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = lado, viewportHeight = lado)
            .addPath(pathData = addPathNodes(d), pathFillType = regra, fill = SolidColor(Color.Black))
            .build()

    private fun traco(nome: String, d: String, espessura: Float) =
        ImageVector.Builder(name = nome, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(d),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = espessura,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    /** Separador Treinos (os de toda a gente): duas pessoas. */
    val Treinos: ImageVector by lazy {
        preenchido(
            "Treinos",
            "M9 5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7zM2.5 19v-1.5c0-2.3 3.2-3.8 6.5-3.8s6.5 1.500 6.5 3.800V19zM16 5.300a3.300 3.300 0 1 1 0 6.400 5 5 0 0 0 0-6.400zM17.300 14c2.400.4 4.200 1.600 4.200 3.500V19h-4v-1.500c0-1.400-.4-2.600-1.300-3.500z",
        )
    }

    /** Separador Rotinas: 4 barras de comprimento decrescente. */
    val Rotinas: ImageVector by lazy {
        preenchido("Rotinas", "M5 4h14v2H5zM5 9h14v2H5zM5 14h9v2H5zM5 19h6v1H5z")
    }

    /** Separador Histórico: relógio com seta circular. */
    val Historico: ImageVector by lazy {
        preenchido(
            "Historico",
            "M12 3a9 9 0 1 0 9 9h-2a7 7 0 1 1-2.05-4.95L14 10h7V3l-2.64 2.64A9 9 0 0 0 12 3zm-1 4h2v5.6l3.7 2.2-1 1.7L11 13.7z",
        )
    }

    /** Separador Progresso: linha de base + 3 barras. */
    val Progresso: ImageVector by lazy {
        preenchido("Progresso", "M3 19h18v2H3zM5 11h3v7H5zM10.5 6h3v12h-3zM16 13h3v5h-3z")
    }

    /** Separador Exercícios: 3 barras grossas, a última mais curta. */
    val Exercicios: ImageVector by lazy {
        preenchido("Exercicios", "M4 5h16v3H4zM4 10.5h16v3H4zM4 16h10v3H4z")
    }

    /** Visto do círculo de check (traço 2,5 com pontas redondas). */
    val Visto: ImageVector by lazy { traco("Visto", "M5 12.5l4.5 4.5L19 7.5", 2.5f) }

    /** Troféu do banner de recorde (traço 1,8). */
    val Trofeu: ImageVector by lazy {
        traco("Trofeu", "M7 4h10v3a5 5 0 0 1-10 0V4zM7 6H4v1a3 3 0 0 0 3 3M17 6h3v1a3 3 0 0 1-3 3M12 12v4M8 20h8M9.5 16h5l.5 4h-6z", 1.8f)
    }

    /** Pionés da nota fixa (traço 2). */
    val Piones: ImageVector by lazy { traco("Piones", "M9 4h6l-1 6 3 3H7l3-3-1-6zM12 13v7", 2f) }

    /** Chevron "Voltar" (traço 1,75). */
    val Voltar: ImageVector by lazy { traco("Voltar", "M15 5l-7 7 7 7", 1.75f) }

    /** Símbolo da marca: bigorna com dois braços (viewport 64 × 64, centrado). Pintar com `acc`. */
    val Bigorna: ImageVector by lazy {
        ImageVector.Builder(name = "Bigorna", defaultWidth = 64.dp, defaultHeight = 64.dp, viewportWidth = 64f, viewportHeight = 64f)
            .addGroup(translationY = 7.45f)
            .addPath(pathData = addPathNodes(CAMINHO_BIGORNA), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
            .clearGroup()
            .build()
    }
}

/** Caminho SVG do símbolo (icone.svg, viewBox 64 × 64; caixa ≈ x 0,72–63,28, y 0,72–48,38). */
internal const val CAMINHO_BIGORNA =
    "M18.12 0.76 L18.84 0.72 L19.29 0.95 L19.56 1.21 L21.90 4.61 L22.13 5.07 L22.13 5.45 L21.71 6.01 L21.33 6.17 L20.24 4.16 L19.63 3.25 L19.37 3.06 L19.48 3.56 L20.77 6.13 L20.77 6.51 L20.61 6.81 L20.20 7.15 L19.74 7.30 L19.56 7.11 L19.56 6.73 L19.40 6.35 L18.27 4.09 L17.93 3.74 L17.89 3.86 L18.19 4.77 L19.10 7.04 L19.10 7.41 L18.76 7.83 L18.31 8.06 L17.93 8.06 L17.82 7.94 L17.74 7.26 L17.44 6.51 L16.61 4.77 L16.42 4.65 L16.53 5.37 L16.83 6.05 L17.13 7.19 L17.29 7.41 L17.29 7.94 L16.87 8.43 L15.96 8.81 L15.36 8.81 L14.71 8.25 L14.56 7.94 L14.56 7.57 L14.75 7.38 L14.98 7.38 L15.36 7.60 L15.55 7.49 L15.55 7.34 L15.09 6.81 L14.83 6.24 L14.71 6.28 L14.71 6.66 L14.18 6.96 L14.11 7.49 L13.96 7.79 L13.47 8.28 L13.01 8.51 L12.48 8.66 L11.80 8.66 L10.97 8.36 L10.52 7.98 L10.33 8.02 L10.93 9.08 L10.33 10.21 L9.72 11.73 L9.72 11.95 L9.57 12.18 L9.57 12.41 L9.27 13.16 L9.27 13.47 L9.12 13.84 L9.15 14.26 L10.78 10.97 L11.23 10.29 L11.88 9.65 L12.03 9.57 L12.14 9.76 L11.84 10.44 L11.84 10.67 L11.69 10.89 L11.69 11.12 L11.23 12.48 L11.23 12.78 L10.93 13.92 L10.93 14.52 L10.86 14.60 L10.86 15.81 L10.93 15.89 L11.08 18.16 L11.16 18.23 L11.08 19.82 L10.78 20.88 L10.40 21.71 L9.80 22.62 L8.93 23.64 L9.15 23.64 L10.21 23.04 L10.93 22.39 L11.95 21.22 L12.56 20.77 L13.47 20.31 L14.45 20.01 L16.11 20.01 L17.25 20.31 L18.76 21.14 L20.43 22.66 L20.46 22.32 L20.31 21.94 L19.93 21.18 L19.40 20.43 L19.40 20.27 L20.20 19.56 L43.80 19.56 L44.52 20.27 L44.52 20.43 L43.84 21.56 L43.54 22.39 L43.57 22.66 L45.01 21.30 L45.77 20.77 L46.52 20.39 L47.81 20.01 L48.49 20.01 L48.57 19.93 L49.55 20.01 L50.61 20.31 L51.22 20.61 L51.97 21.14 L53.71 22.96 L54.54 23.49 L55.00 23.64 L55.04 23.53 L54.20 22.62 L53.67 21.86 L53.22 20.88 L52.99 20.12 L52.92 19.29 L52.84 19.22 L52.84 18.08 L52.92 18.00 L52.99 16.57 L53.14 15.96 L53.14 14.45 L52.54 11.65 L51.86 9.76 L51.90 9.57 L52.20 9.65 L52.54 9.99 L53.37 11.20 L54.28 13.01 L54.66 14.07 L54.81 14.37 L54.92 14.41 L54.81 13.54 L54.20 11.50 L53.14 9.23 L53.14 8.85 L53.37 8.62 L53.67 7.94 L53.56 7.91 L52.65 8.51 L52.05 8.66 L51.52 8.66 L50.91 8.51 L50.19 8.02 L49.89 7.49 L49.82 7.04 L49.55 6.77 L49.29 6.66 L49.29 6.35 L49.17 6.24 L48.45 7.49 L48.57 7.60 L48.95 7.38 L49.25 7.38 L49.36 7.49 L49.29 8.25 L48.64 8.81 L48.04 8.81 L47.28 8.51 L46.79 8.09 L46.71 7.49 L47.39 5.60 L47.39 5.37 L47.55 5.14 L47.58 4.65 L47.39 4.77 L46.49 6.73 L46.18 7.64 L46.18 8.02 L46.00 8.13 L45.31 7.91 L45.05 7.72 L44.90 7.41 L44.90 6.96 L46.03 4.09 L46.00 3.74 L45.73 4.09 L44.52 6.51 L44.37 7.19 L43.95 7.22 L43.65 7.07 L43.31 6.73 L43.23 6.20 L43.31 5.90 L44.52 3.56 L44.56 3.14 L44.37 3.25 L43.69 4.24 L42.67 6.17 L42.36 6.09 L41.95 5.67 L41.87 5.07 L41.95 4.84 L44.29 1.36 L44.78 0.87 L45.09 0.72 L45.77 0.72 L46.68 1.25 L46.75 1.17 L47.66 1.25 L48.26 1.70 L52.20 3.59 L54.54 4.96 L54.96 5.30 L55.41 5.90 L57.08 9.23 L58.52 11.73 L60.26 14.37 L61.84 17.48 L62.37 19.06 L62.68 20.58 L62.83 23.98 L63.21 25.34 L63.28 26.25 L62.90 26.93 L61.96 27.88 L61.28 28.33 L59.84 28.94 L59.08 29.01 L59.01 29.09 L58.33 29.09 L58.25 29.16 L57.34 29.16 L57.27 29.24 L54.92 29.24 L54.85 29.16 L53.11 29.09 L53.18 29.24 L53.94 29.54 L55.07 29.84 L56.43 30.00 L56.47 30.18 L54.54 31.21 L53.41 31.66 L53.18 31.66 L52.96 31.81 L51.82 32.11 L50.16 32.34 L50.08 32.42 L47.58 32.42 L47.51 32.34 L45.77 32.11 L44.33 31.66 L43.73 31.66 L42.89 31.89 L41.68 32.57 L41.49 32.45 L42.25 30.79 L42.93 29.73 L44.26 28.33 L46.60 28.41 L46.68 28.33 L47.36 28.33 L48.64 28.03 L48.87 27.88 L49.48 27.73 L50.76 26.97 L51.78 26.02 L51.74 25.91 L49.63 26.82 L48.42 27.04 L47.58 27.04 L47.51 27.12 L45.84 26.97 L44.78 26.67 L43.73 26.21 L42.55 27.31 L41.57 28.52 L40.74 29.81 L40.21 30.87 L39.53 32.98 L39.53 33.36 L39.38 33.82 L39.38 35.86 L39.68 37.22 L39.91 37.90 L40.51 39.11 L41.27 40.17 L42.21 41.12 L44.03 42.40 L45.62 43.16 L45.84 43.16 L46.03 43.35 L45.92 43.46 L44.86 43.46 L44.26 43.61 L43.57 43.61 L43.04 43.76 L42.59 43.76 L42.52 43.84 L41.76 43.91 L41.72 44.03 L47.81 44.07 L47.96 44.14 L48.15 44.41 L48.15 48.11 L47.96 48.30 L47.81 48.38 L40.09 48.38 L39.94 48.30 L39.83 48.19 L39.83 44.26 L39.68 44.03 L38.35 42.63 L37.30 41.80 L35.40 40.81 L35.03 40.74 L34.80 40.59 L34.12 40.51 L34.12 40.59 L35.25 41.19 L36.16 41.87 L37.03 42.74 L37.86 43.88 L38.32 44.78 L38.62 45.69 L38.70 46.90 L38.77 46.98 L38.77 47.28 L38.66 47.39 L36.39 46.34 L34.65 45.88 L34.19 45.88 L33.66 45.73 L32.83 45.73 L32.76 45.65 L30.26 45.73 L28.67 46.03 L27.16 46.49 L25.87 47.09 L25.57 47.32 L25.34 47.32 L25.30 46.30 L25.38 46.22 L25.38 45.84 L25.61 44.94 L25.99 44.10 L26.82 42.89 L27.99 41.72 L29.69 40.62 L29.28 40.59 L28.37 40.89 L26.48 41.95 L25.87 42.40 L24.25 44.10 L24.17 44.26 L24.17 48.11 L24.06 48.30 L23.91 48.38 L16.11 48.38 L15.85 48.19 L15.85 44.33 L16.04 44.14 L16.19 44.07 L22.28 44.03 L22.17 43.91 L21.41 43.76 L20.88 43.76 L20.35 43.61 L19.67 43.61 L19.06 43.46 L18.00 43.46 L17.97 43.27 L19.06 42.86 L20.20 42.25 L22.01 40.89 L23.34 39.34 L24.25 37.52 L24.62 35.78 L24.55 33.29 L24.25 32.08 L23.79 30.87 L22.73 28.97 L21.75 27.69 L20.20 26.21 L19.67 26.52 L18.76 26.82 L18.16 26.97 L16.57 27.12 L16.49 27.04 L15.58 27.04 L14.45 26.82 L13.54 26.52 L12.33 25.91 L12.29 26.10 L13.39 27.04 L13.84 27.35 L15.36 28.03 L16.72 28.33 L17.32 28.33 L17.40 28.41 L19.29 28.41 L19.37 28.33 L19.74 28.33 L21.14 29.81 L21.83 30.87 L22.43 32.30 L22.43 32.53 L22.32 32.57 L21.48 32.04 L21.11 31.96 L20.88 31.81 L19.74 31.66 L18.31 32.11 L17.10 32.34 L16.64 32.34 L16.57 32.42 L13.84 32.42 L13.77 32.34 L12.18 32.11 L10.21 31.51 L9.15 31.05 L7.53 30.18 L7.57 30.00 L9.00 29.84 L10.14 29.54 L10.89 29.24 L10.89 29.09 L9.30 29.16 L9.23 29.24 L6.73 29.24 L6.66 29.16 L5.90 29.16 L5.83 29.09 L5.07 29.09 L4.99 29.01 L4.16 28.94 L3.48 28.71 L2.12 27.95 L1.48 27.39 L0.87 26.63 L0.72 26.25 L0.72 25.72 L1.17 23.83 L1.25 21.03 L1.32 20.96 L1.40 19.97 L1.85 18.23 L2.31 17.10 L3.22 15.28 L4.73 12.78 L6.01 10.89 L7.00 9.15 L8.66 5.83 L9.61 4.88 L11.50 3.74 L15.81 1.63 L16.49 1.17 L17.48 1.17Z M21.22 7.19 L21.41 7.15 L21.52 7.26 L21.83 7.87 L21.83 8.55 L21.75 8.70 L21.26 9.12 L19.97 9.57 L19.52 9.57 L19.22 9.42 L18.95 9.08 L19.03 8.47 L19.44 8.06 L19.97 7.91Z M42.55 7.19 L42.82 7.15 L43.42 7.60 L44.71 8.13 L45.05 8.62 L44.97 9.23 L44.63 9.49 L44.10 9.57 L43.12 9.27 L42.52 8.96 L42.17 8.55 L42.17 7.87Z M17.59 8.85 L17.78 8.81 L18.23 8.96 L18.27 9.08 L18.08 9.27 L17.17 9.72 L16.19 9.95 L14.90 9.87 L14.22 9.57 L13.88 9.30 L13.88 9.15 L14.07 8.96 L14.37 8.89 L15.28 9.42 L16.04 9.42 L16.34 9.27 L16.64 9.27Z M45.88 8.93 L46.52 8.89 L46.75 9.04 L47.96 9.42 L48.72 9.42 L49.25 9.19 L49.63 8.89 L50.08 9.04 L50.19 9.23 L49.78 9.57 L49.10 9.87 L47.81 9.95 L46.83 9.72 L46.15 9.42 L45.73 9.08Z M59.08 16.38 L59.50 17.70 L59.65 17.93 L59.65 18.16 L59.80 18.38 L60.18 20.05 L60.26 21.26 L60.33 21.33 L60.26 23.15 L59.80 24.51 L59.50 24.96 L59.61 25.15 L59.84 25.15 L60.67 24.85 L61.09 24.43 L61.31 23.60 L61.31 21.56 L61.01 20.12 L60.56 18.84 L59.80 17.32 L59.27 16.49Z M4.77 16.53 L4.20 17.32 L3.52 18.69 L2.91 20.43 L2.69 21.64 L2.69 22.17 L2.61 22.24 L2.61 23.15 L2.69 23.22 L2.76 24.06 L2.91 24.43 L3.40 24.93 L4.24 25.15 L4.39 25.15 L4.50 24.96 L4.12 24.36 L3.74 23.15 L3.67 20.96 L4.12 18.69 L4.27 18.46 L4.27 18.23 L4.73 16.87 L4.88 16.64Z"
