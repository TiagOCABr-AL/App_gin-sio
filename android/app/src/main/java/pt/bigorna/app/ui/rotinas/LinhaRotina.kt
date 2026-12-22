package pt.bigorna.app.ui.rotinas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.AppViewModel
import pt.bigorna.app.ui.comp.BotaoComecar
import pt.bigorna.app.ui.comp.BotaoMais
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoSecundario
import pt.bigorna.app.ui.comp.Cartao
import pt.bigorna.app.ui.nav.Rota
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.core.regras.Rotinas

/**
 * Segmento de um "cartão de lista" desenhado por cada linha (para listas em `LazyColumn`): fundo sup, contornos
 * laterais de 1 dp, contorno de cima só na [primeira] e linha de 1 dp em baixo (divisória / contorno final).
 */
internal fun Modifier.segmentoLista(primeira: Boolean, fundo: Color, linha: Color): Modifier =
    this.drawBehind {
        val e = 1.dp.toPx()
        drawRect(fundo)
        drawRect(linha, Offset.Zero, Size(e, size.height))
        drawRect(linha, Offset(size.width - e, 0f), Size(e, size.height))
        if (primeira) drawRect(linha, Offset.Zero, Size(size.width, e))
        drawRect(linha, Offset(0f, size.height - e), Size(size.width, e))
    }

/**
 * Linha de rotina (spec 04 §5.4): nome (Plex Sans 600 17) + meta (uma linha), "•••" à direita (a11y
 * "Opções da rotina") e "Começar" largo por baixo. Desenha o seu segmento do cartão da lista.
 *
 * @param primeira primeira linha da lista (contorno de cima).
 */
@Composable
fun LinhaRotina(
    nome: String,
    meta: String,
    primeira: Boolean,
    onMais: () -> Unit,
    onComecar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Bigorna.cores
    Column(
        modifier
            .fillMaxWidth()
            .segmentoLista(primeira, c.sup, c.linha)
            .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(nome, style = Bigorna.tipo.titleSmall, color = c.ink)
                Text(
                    meta, style = Bigorna.tipo.bodyMedium, color = c.sub, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                )
            }
            BotaoMais(onMais, "Opções da rotina", Modifier.offset(x = 8.dp, y = (-8).dp))
        }
        BotaoComecar("Começar", onComecar)
    }
}

/**
 * Cartão "sem rotinas" (spec 02 §6.2, partilhado com o Treinar): texto + "Criar rotina" + "Usar 4 rotinas de exemplo".
 */
@Composable
fun CartaoSemRotinas(vm: AppViewModel, modifier: Modifier = Modifier) {
    Cartao(modifier) {
        Text(
            "Ainda não tens rotinas. Uma rotina é um plano de treino que repetes, por exemplo \"Pernas\" ou \"Superior\".",
            style = Bigorna.tipo.bodyLarge,
            color = Bigorna.cores.ink,
        )
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoPrimario("Criar rotina", { vm.nav.abrir(Rota.RotinaEditor(null)) }, larga = true)
            BotaoSecundario("Usar 4 rotinas de exemplo", { criarExemplos(vm) }, larga = true)
        }
    }
}

/** Cria as 4 rotinas de exemplo e avisa. */
internal fun criarExemplos(vm: AppViewModel) {
    val existentes = vm.derivados.value.estado.rotinas.size
    vm.gravarRotinas(Rotinas.exemplos(existentes))
    vm.aviso(Rotinas.EXEMPLOS_CRIADOS)
}
