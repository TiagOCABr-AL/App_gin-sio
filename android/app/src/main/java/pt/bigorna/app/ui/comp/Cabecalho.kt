package pt.bigorna.app.ui.comp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.BigornaTema
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.maiusculas

/**
 * Barra de destaque por baixo dos títulos de ecrã: 44 × 5 dp, cor acc, 10 dp abaixo do texto (spec §4.3).
 */
@Composable
fun BarraTitulo(modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(top = 10.dp)
            .size(44.dp, 5.dp)
            .background(Bigorna.cores.acc, Canto),
    )
}

/**
 * Cabeçalho de ecrã (`.topo`): título em Chakra Petch maiúsculas + barra laranja + subtítulo opcional, com a
 * roda dentada das Definições à direita nos ecrãs principais. Margem inferior 32 dp incluída.
 *
 * Ecrãs principais (Treino, Rotinas, Histórico, Progresso, Exercícios) usam [grande] = true (38 sp) e
 * [onDefinicoes]; ecrãs de detalhe usam [grande] = false (32 sp) e normalmente um [BotaoVoltar] por cima.
 *
 * @param titulo texto do título (é posto em maiúsculas aqui).
 * @param subtitulo linha por baixo (16 sp, sub), ex.: "5 rotinas, sem limite".
 * @param onDefinicoes se não null, mostra a roda dentada ("Definições").
 * @param acoes linha de botões por baixo (gap 8), ex.: "Ordenar" + "Nova rotina".
 */
@Composable
fun Cabecalho(
    titulo: String,
    modifier: Modifier = Modifier,
    subtitulo: String? = null,
    grande: Boolean = true,
    onDefinicoes: (() -> Unit)? = null,
    acoes: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(bottom = 32.dp)) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(end = if (onDefinicoes != null) 44.dp else 0.dp)) {
                Text(
                    text = maiusculas(titulo),
                    style = if (grande) Bigorna.tipo.displayLarge else Bigorna.tipo.headlineLarge,
                    color = Bigorna.cores.ink,
                    modifier = Modifier.semantics { heading() },
                )
                BarraTitulo()
            }
            if (onDefinicoes != null) {
                BotaoDefinicoes(
                    onClick = onDefinicoes,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-6).dp),
                )
            }
        }
        if (subtitulo != null) {
            Text(
                subtitulo,
                style = Bigorna.tipo.bodyLarge,
                color = Bigorna.cores.sub,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (acoes != null) {
            Row(
                Modifier.padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = acoes,
            )
        }
    }
}

/**
 * Título de secção h2 (`.secao`): Chakra 600 22 maiúsculas, margem 40 em cima / 16 em baixo.
 * @param divisoria secção de topo: acrescenta 1 dp linha + 24 dp por cima (não usar na primeira).
 * @param acao conteúdo à direita (ex.: [BotaoTexto] "Ver todos").
 */
@Composable
fun TituloSecao(
    texto: String,
    modifier: Modifier = Modifier,
    divisoria: Boolean = false,
    estilo: TextStyle = Bigorna.tipo.headlineSmall,
    acao: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (divisoria) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(thickness = 1.dp, color = Bigorna.cores.linha)
            Spacer(Modifier.height(24.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                maiusculas(texto),
                style = estilo,
                color = Bigorna.cores.ink,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            acao?.invoke()
        }
    }
}

@Preview(widthDp = 380)
@Composable
private fun PreCabecalho() = BigornaTema(escuro = true) {
    Column(Modifier.background(Bigorna.cores.bg).padding(16.dp)) {
        Cabecalho("Rotinas", subtitulo = "5 rotinas, sem limite", onDefinicoes = {}) {
            BotaoTexto("Ordenar", {})
            BotaoPrimario("Nova rotina", {})
        }
        TituloSecao("Último treino", acao = { BotaoTexto("Ver todos", {}) })
    }
}
