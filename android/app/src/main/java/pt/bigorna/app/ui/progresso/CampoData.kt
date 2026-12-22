package pt.bigorna.app.ui.progresso

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import pt.bigorna.app.ui.comp.BotaoPrimario
import pt.bigorna.app.ui.comp.BotaoTexto
import pt.bigorna.app.ui.comp.RegistarModal
import pt.bigorna.app.ui.comp.Rotulo
import pt.bigorna.app.ui.tema.Bigorna
import pt.bigorna.app.ui.tema.Canto
import pt.bigorna.app.ui.tema.CantoDialogo

/** `"5/01/2026"` (como `fDataAno`). */
internal fun textoData(d: LocalDate): String =
    "${d.dayOfMonth}/${d.monthValue.toString().padStart(2, '0')}/${d.year}"

/**
 * Campo de data (`input type=date`): parece um campo `.entrada` com o ícone de calendário; abre o seletor de datas
 * do Material 3 com as cores da BIGorna.
 *
 * @param valor data atual ou null (mostra [vazio]).
 * @param maximo último dia que se pode escolher (ex.: hoje na data de nascimento), ou null.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CampoData(
    valor: LocalDate?,
    onValor: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    rotulo: String? = null,
    vazio: String = "dd/mm/aaaa",
    maximo: LocalDate? = null,
) {
    val c = Bigorna.cores
    var aberto by remember { mutableStateOf(false) }
    Column(modifier) {
        if (rotulo != null) Rotulo(rotulo)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(Canto)
                .background(c.sup)
                .border(1.dp, if (aberto) c.acc else c.linha, Canto)
                .clickable(role = Role.Button, onClickLabel = rotulo ?: "Escolher data") { aberto = true }
                .padding(start = 12.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                valor?.let(::textoData) ?: vazio,
                style = Bigorna.letra.monoCampo.copy(fontSize = Bigorna.tipo.bodyLarge.fontSize),
                color = if (valor != null) c.ink else c.sub,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = c.sub, modifier = Modifier.size(20.dp))
        }
    }
    if (aberto) {
        RegistarModal()
        val limite = maximo?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val estado = rememberDatePickerState(
            initialSelectedDateMillis = (valor ?: maximo ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = limite == null || utcTimeMillis <= limite
            },
        )
        val cores = DatePickerDefaults.colors(
            containerColor = c.sup,
            titleContentColor = c.sub,
            headlineContentColor = c.ink,
            weekdayContentColor = c.sub,
            subheadContentColor = c.sub,
            navigationContentColor = c.ink,
            yearContentColor = c.ink,
            currentYearContentColor = c.acc,
            selectedYearContentColor = c.accInk,
            selectedYearContainerColor = c.acc,
            dayContentColor = c.ink,
            selectedDayContentColor = c.accInk,
            selectedDayContainerColor = c.acc,
            todayContentColor = c.acc,
            todayDateBorderColor = c.acc,
            dividerColor = c.linha,
        )
        DatePickerDialog(
            onDismissRequest = { aberto = false },
            shape = CantoDialogo,
            colors = cores,
            confirmButton = {
                BotaoPrimario("OK", onClick = {
                    estado.selectedDateMillis?.let { onValor(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    aberto = false
                }, modifier = Modifier.padding(end = 8.dp, bottom = 8.dp))
            },
            dismissButton = { BotaoTexto("Cancelar", onClick = { aberto = false }, modifier = Modifier.padding(bottom = 8.dp)) },
        ) {
            DatePicker(state = estado, colors = cores, showModeToggle = false)
        }
    }
}
