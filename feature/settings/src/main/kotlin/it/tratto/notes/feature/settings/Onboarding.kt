package it.tratto.notes.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import it.tratto.notes.core.data.AppSettings
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val settings: AppSettings) : ViewModel() {
    val done = settings.onboardingDone
    val termsAccepted = settings.termsAccepted
    fun finish() = settings.setOnboardingDone()
    fun acceptTerms() = settings.acceptTerms()
}

/**
 * Over [content]: the first-start notice until it is accepted (nothing else is shown before), then the short
 * introduction the first time (docs: ROADMAP phase 5).
 */
@Composable
fun OnboardingGate(viewModel: OnboardingViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val done by viewModel.done.collectAsStateWithLifecycle()
    val accepted by viewModel.termsAccepted.collectAsStateWithLifecycle()
    when (accepted) {
        null -> Surface(Modifier.fillMaxSize(), color = TrattoTheme.colors.paper) {} // settings not read yet
        false -> TermsScreen(onAccept = viewModel::acceptTerms)
        true -> {
            content()
            if (!done) OnboardingScreen(onFinish = viewModel::finish)
        }
    }
}

private class IntroPage(val title: Int, val lines: List<Int>, val drawing: DrawScope.(ink: Color, accent: Color, danger: Color) -> Unit)

private val pages = listOf(
    IntroPage(R.string.intro_pen_title, listOf(R.string.intro_pen_1, R.string.intro_pen_2, R.string.intro_pen_3)) { ink, accent, _ ->
        paperLines(ink)
        scribbleWord(ink, Offset(size.width * 0.12f, size.height * 0.42f), size.width * 0.5f)
        pen(ink, Offset(size.width * 0.64f, size.height * 0.46f))
        finger(accent, Offset(size.width * 0.2f, size.height * 0.78f))
    },
    IntroPage(R.string.intro_gestures_title, listOf(R.string.intro_gestures_1, R.string.intro_gestures_2, R.string.intro_gestures_3)) { ink, accent, danger ->
        paperLines(ink)
        val y = size.height * 0.42f
        scribbleWord(ink, Offset(size.width * 0.08f, y), size.width * 0.32f)
        zigzag(danger, Offset(size.width * 0.08f, y - 30f), size.width * 0.32f, 40f)
        scribbleWord(ink, Offset(size.width * 0.52f, y), size.width * 0.34f)
        drawCircle(accent.copy(alpha = 0.25f), 26.dp.toPx(), Offset(size.width * 0.66f, y - 14f), style = Stroke(3.dp.toPx()))
        drawArc(accent, -90f, 250f, false, Offset(size.width * 0.66f - 26.dp.toPx(), y - 14f - 26.dp.toPx()),
            androidx.compose.ui.geometry.Size(52.dp.toPx(), 52.dp.toPx()), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    },
    IntroPage(R.string.intro_text_title, listOf(R.string.intro_text_1, R.string.intro_text_2, R.string.intro_text_3)) { ink, accent, _ ->
        paperLines(ink)
        scribbleWord(ink, Offset(size.width * 0.1f, size.height * 0.42f), size.width * 0.5f)
        val arrowY = size.height * 0.55f
        drawLine(accent, Offset(size.width * 0.35f, arrowY), Offset(size.width * 0.35f, arrowY + 30f), 2.dp.toPx(), StrokeCap.Round)
        val textY = size.height * 0.42f + 2 * size.height * 0.14f
        listOf(0.1f to 0.16f, 0.29f to 0.12f, 0.44f to 0.2f).forEach { (x, w) ->
            drawLine(ink, Offset(size.width * x, textY - 8f), Offset(size.width * (x + w), textY - 8f), 9.dp.toPx(), StrokeCap.Round)
        }
    },
)

@Composable
private fun OnboardingScreen(onFinish: () -> Unit) {
    val colors = TrattoTheme.colors
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page = pages[index]
    Surface(Modifier.fillMaxSize(), color = colors.paper) {
        Column(
            Modifier.safeDrawingPadding().padding(32.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Canvas(Modifier.fillMaxWidth().height(200.dp).clip(MaterialTheme.shapes.small).background(colors.paperAlt)) {
                    page.drawing(this, colors.ink, colors.accent, colors.danger)
                }
                Text(stringResource(page.title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                page.lines.forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    pages.indices.forEach { i ->
                        Box(Modifier.padding(end = 6.dp).size(8.dp).clip(CircleShape).background(if (i == index) colors.ink else colors.hairline))
                    }
                    Spacer(Modifier.weight(1f))
                    if (index < pages.lastIndex) {
                        TextButton(onClick = onFinish) { Text(stringResource(R.string.intro_skip), color = colors.inkMuted) }
                        OutlinedButton(onClick = { index++ }) { Text(stringResource(R.string.intro_next), color = colors.ink) }
                    } else {
                        OutlinedButton(onClick = onFinish) { Text(stringResource(R.string.intro_start), color = colors.ink) }
                    }
                }
            }
        }
    }
}

private fun DrawScope.paperLines(ink: Color) {
    var y = size.height * 0.28f
    while (y < size.height) {
        drawLine(ink.copy(alpha = 0.12f), Offset(0f, y), Offset(size.width, y), 1f)
        y += size.height * 0.14f
    }
}

/** A handwritten-looking word: loops along a baseline. */
private fun DrawScope.scribbleWord(ink: Color, baseline: Offset, width: Float) {
    val path = Path().apply {
        moveTo(baseline.x, baseline.y)
        var x = baseline.x
        var up = true
        while (x < baseline.x + width) {
            val next = x + 14f
            quadraticTo(x + 7f, if (up) baseline.y - 34f else baseline.y + 4f, next, baseline.y - if (up) 6f else 0f)
            x = next
            up = !up
        }
    }
    drawPath(path, ink, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.zigzag(color: Color, start: Offset, width: Float, height: Float) {
    val path = Path().apply {
        moveTo(start.x, start.y + height)
        var x = start.x
        var top = true
        while (x < start.x + width) {
            x += width / 9
            lineTo(x, start.y + if (top) 0f else height)
            top = !top
        }
    }
    drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.pen(ink: Color, tip: Offset) {
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(tip.x + 18f, tip.y - 30f)
        lineTo(tip.x + 120f, tip.y - 150f)
        lineTo(tip.x + 140f, tip.y - 132f)
        lineTo(tip.x + 36f, tip.y - 14f)
        close()
    }
    drawPath(path, ink, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
}

private fun DrawScope.finger(accent: Color, at: Offset) {
    drawCircle(accent.copy(alpha = 0.2f), 22.dp.toPx(), at)
    drawLine(accent, at, Offset(at.x + 120f, at.y), 2.dp.toPx(), StrokeCap.Round)
    drawLine(accent, Offset(at.x + 110f, at.y - 10f), Offset(at.x + 120f, at.y), 2.dp.toPx(), StrokeCap.Round)
    drawLine(accent, Offset(at.x + 110f, at.y + 10f), Offset(at.x + 120f, at.y), 2.dp.toPx(), StrokeCap.Round)
}
