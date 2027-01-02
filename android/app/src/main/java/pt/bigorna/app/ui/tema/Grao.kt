package pt.bigorna.app.ui.tema

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.vectorResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.bigorna.app.R
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Textura de grão do fundo (spec 04-design §4.4).
 *
 * A web usa um ladrilho de 160 × 160 px CSS com feTurbulence (fractalNoise, baseFrequency .9, 3 oitavas) em
 * cinzento médio com alfa = 0,14 × ruído (≈ 7 % em média). Aqui gera-se uma vez, por código, um ladrilho
 * equivalente em píxeis do dispositivo (160 dp, ruído de valor com 3 oitavas, periódico para repetir sem
 * costuras) e desenha-se com um ImageShader em TileMode.Repeated. Nada de recursos extra.
 *
 * Aplicar só ao fundo do ecrã (não a cartões) e numa camada que não faz scroll ("fixed").
 */

/** Cache do ladrilho por densidade (só há uma na prática). */
private object CacheGrao {
    @Volatile private var densidade = -1f
    @Volatile private var imagem: ImageBitmap? = null

    fun obter(d: Float): ImageBitmap? = imagem.takeIf { densidade == d }

    fun gerar(d: Float): ImageBitmap {
        obter(d)?.let { return it }
        val img = gerarLadrilho(d)
        imagem = img
        densidade = d
        return img
    }
}

/** Ruído de valor periódico, suavizado (smoothstep), numa grelha de [celulas] × [celulas]. */
private class Ruido(private val celulas: Int, semente: Int) {
    private val v = FloatArray(celulas * celulas).also { a ->
        var s = semente.toLong() * 0x5DEECE66DL + 11
        for (i in a.indices) {
            s = (s * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1)
            a[i] = ((s ushr 17) and 0xFFFFFF).toFloat() / 0xFFFFFF.toFloat()
        }
    }

    private fun at(x: Int, y: Int) = v[(y.mod(celulas)) * celulas + x.mod(celulas)]

    /** u, v em células (0..celulas). */
    fun valor(u: Float, w: Float): Float {
        val x0 = u.toInt(); val y0 = w.toInt()
        val fx = u - x0; val fy = w - y0
        val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
        val a = at(x0, y0) + (at(x0 + 1, y0) - at(x0, y0)) * sx
        val b = at(x0, y0 + 1) + (at(x0 + 1, y0 + 1) - at(x0, y0 + 1)) * sx
        return a + (b - a) * sy
    }
}

private fun gerarLadrilho(densidade: Float): ImageBitmap {
    // 160 dp, limitado para não gastar memória em ecrãs muito densos.
    val lado = (160f * densidade).roundToInt().coerceIn(160, 560)
    // baseFrequency .9 por px CSS → ~144 células em 160 dp; 3 oitavas (144, 288, 576 → periódicas no ladrilho).
    val celulas = intArrayOf(144, 288, 576)
    val pesos = floatArrayOf(0.5714f, 0.2857f, 0.1429f)
    val ruidos = arrayOf(Ruido(celulas[0], 7), Ruido(celulas[1], 13), Ruido(celulas[2], 29))
    val px = IntArray(lado * lado)
    for (y in 0 until lado) {
        for (x in 0 until lado) {
            var n = 0f
            for (o in 0 until 3) {
                val c = celulas[o].toFloat()
                n += pesos[o] * ruidos[o].valor(x * c / lado, y * c / lado)
            }
            // Contraste à volta de 0,5 (como o fractalNoise mapeado para 0..1), alfa = 0,14 × ruído.
            val ruido = (0.5f + (n - 0.5f) * 2.2f).coerceIn(0f, 1f)
            val alfa = (ruido * 0.14f * 255f).roundToInt().coerceIn(0, 255)
            px[y * lado + x] = (alfa shl 24) or (0x80 shl 16) or (0x80 shl 8) or 0x80
        }
    }
    val bmp = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
    bmp.setPixels(px, 0, lado, 0, 0, lado, lado)
    return bmp.asImageBitmap()
}

/**
 * Desenha o grão por trás do conteúdo (só o grão; ver [fundoBigorna] para cor + grão).
 * O ladrilho é gerado uma vez em segundo plano (Dispatchers.Default) e guardado em cache; até estar pronto
 * desenha-se só o que estiver por baixo.
 */
@Composable
fun Modifier.grao(): Modifier {
    val d = LocalDensity.current.density
    val imagem by produceState(initialValue = CacheGrao.obter(d), d) {
        if (value == null) value = withContext(Dispatchers.Default) { CacheGrao.gerar(d) }
    }
    val pincel = remember(imagem) {
        imagem?.let { ShaderBrush(ImageShader(it, TileMode.Repeated, TileMode.Repeated)) }
    }
    return this.drawBehind { pincel?.let { drawRect(it) } }
}

/** Quanto se veem os veios (igual à web). */
private const val OPACIDADE_VEIOS = 0.55f

/**
 * Veios de ouro (`drawable/veios.xml`, feito por `ferramentas/ouro.py`): sempre dourados, seja qual for a cor de
 * destaque. Enchem o ecrã sem deformar, como o `cover` do CSS.
 */
@Composable
private fun Modifier.veios(): Modifier {
    val pintor = rememberVectorPainter(ImageVector.vectorResource(R.drawable.veios))
    // Medidos pela janela e não por quem os desenha: assim os ecrãs de detalhe (que acabam na barra de navegação)
    // ficam com os veios no mesmo sítio, e eles não mexem quando abre o teclado.
    val janela = LocalWindowInfo.current.containerSize
    return this.clipToBounds().drawBehind {
        val largura = if (janela.width > 0) janela.width.toFloat() else size.width
        val altura = if (janela.height > 0) janela.height.toFloat() else size.height
        val escala = max(largura / pintor.intrinsicSize.width, altura / pintor.intrinsicSize.height)
        val medida = pintor.intrinsicSize * escala
        translate((largura - medida.width) / 2, (altura - medida.height) / 2) {
            with(pintor) { draw(medida, alpha = OPACIDADE_VEIOS) }
        }
    }
}

/** Fundo do ecrã: cor [cor] (por defeito `bg` do tema) + grão + veios. Usar na raiz, numa camada que não faz scroll. */
@Composable
fun Modifier.fundoBigorna(cor: Color = LocalCoresBigorna.current.bg): Modifier =
    this.drawBehind { drawRect(cor) }.grao().veios()
