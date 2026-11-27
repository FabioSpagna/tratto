package it.tratto.notes.feature.settings

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.data.PressureCurve
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import kotlin.math.pow

/** A titled group of radio options (docs/DESIGN.md: monochrome, 48dp rows), with an optional hint below. */
@Composable
internal fun <T> ChoiceSection(title: Int, options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit, hint: Int? = null) {
    val colors = TrattoTheme.colors
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp).selectableGroup()) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        options.forEach { (value, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = selected == value, role = Role.RadioButton, onClick = { onSelect(value) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selected == value,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = colors.ink, unselectedColor = colors.inkMuted),
                )
                Text(stringResource(label), modifier = Modifier.padding(start = 12.dp))
            }
        }
        hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted) }
    }
}

/**
 * App language (Android 13+ per-app language, generateLocaleConfig): follow the system, Italian or English.
 * On older versions the hint points to the system settings.
 */
@Composable
internal fun AppLanguageSection() {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.settings_app_language), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.settings_app_language_system_only), style = MaterialTheme.typography.bodySmall, color = TrattoTheme.colors.inkMuted)
        }
        return
    }
    val locales = context.getSystemService(LocaleManager::class.java)
    var current by remember { mutableStateOf(locales.applicationLocales.toLanguageTags().substringBefore('-')) }
    ChoiceSection(
        title = R.string.settings_app_language,
        options = listOf("" to R.string.settings_language_system, "it" to R.string.settings_language_it, "en" to R.string.settings_language_en),
        selected = current,
        onSelect = { tag ->
            current = tag
            locales.applicationLocales = if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        },
    )
}

/** Width of a stroke drawn with rising pressure, as the chosen curve turns it: thin to thick, left to right. */
@Composable
internal fun PressurePreview(curve: PressureCurve) {
    val ink = TrattoTheme.colors.ink
    Canvas(Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(40.dp)) {
        val steps = 60
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val radius = 1.dp.toPx() + 8.dp.toPx() * t.pow(curve.exponent)
            val margin = 10.dp.toPx()
            drawCircle(ink, radius, Offset(margin + t * (size.width - 2 * margin), size.height / 2))
        }
    }
}
