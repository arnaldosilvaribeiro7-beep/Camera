package com.luminacam.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminacam.app.ui.theme.AccentBlue
import com.luminacam.app.ui.theme.AccentBlueLight

data class ProTelemetry(
    val lumaHistogram: FloatArray = FloatArray(24),
    val highlightClipPercent: Float = 0f,
    val shadowClipPercent: Float = 0f,
    val sceneLabel: String = "",
    val focusPeakingActive: Boolean = false
) {
    override fun equals(other: Any?): Boolean = other is ProTelemetry &&
        highlightClipPercent == other.highlightClipPercent &&
        shadowClipPercent == other.shadowClipPercent &&
        sceneLabel == other.sceneLabel &&
        focusPeakingActive == other.focusPeakingActive

    override fun hashCode(): Int =
        (highlightClipPercent.hashCode() * 31 + shadowClipPercent.hashCode()) * 31 +
            focusPeakingActive.hashCode()
}

/**
 * Overlays profissionais discretos e leves para o visor (NÃO alteram a foto capturada):
 * - Focus Peaking sutil (azul-claro) para auxílio ao foco manual
 * - Zebra Exposure diagonal sobre altas luzes próximas do estouro
 * - Badge discreto da cena reconhecida localmente (MobileNetV4)
 * Sem histograma RGB nesta atualização.
 */
@Composable
fun ProViewfinderHud(
    showHistogram: Boolean = false,
    showZebraClipping: Boolean,
    showSceneBadge: Boolean,
    telemetry: ProTelemetry,
    showFocusPeaking: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        // Zebra Exposure: listras diagonais sutis indicando regiões próximas de estourar altas luzes
        if (showZebraClipping && telemetry.highlightClipPercent > 6f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stripeGap = 14.dp.toPx()
                val alpha = ((telemetry.highlightClipPercent - 6f) / 38f).coerceIn(0.14f, 0.36f)
                val bandHeight = (size.height * 0.34f).coerceAtLeast(120f)
                var x = -bandHeight
                while (x < size.width) {
                    drawLine(
                        color = Color(0xFFFF5A5A).copy(alpha = alpha),
                        start = Offset(x, 0f),
                        end = Offset(x + bandHeight, bandHeight),
                        strokeWidth = 2.dp.toPx()
                    )
                    x += stripeGap
                }
            }
        }

        // Focus Peaking discreto em azul-claro nas bordas do quadro (apenas visualização)
        if (showFocusPeaking && telemetry.focusPeakingActive) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pad = 18.dp.toPx()
                val len = 20.dp.toPx()
                val stroke = 2.dp.toPx()
                val peakColor = AccentBlue.copy(alpha = 0.78f)
                drawLine(peakColor, Offset(pad, pad), Offset(pad + len, pad), stroke)
                drawLine(peakColor, Offset(pad, pad), Offset(pad, pad + len), stroke)
                drawLine(peakColor, Offset(size.width - pad, pad), Offset(size.width - pad - len, pad), stroke)
                drawLine(peakColor, Offset(size.width - pad, pad), Offset(size.width - pad, pad + len), stroke)
                drawLine(peakColor, Offset(pad, size.height - pad), Offset(pad + len, size.height - pad), stroke)
                drawLine(peakColor, Offset(pad, size.height - pad), Offset(pad, size.height - pad - len), stroke)
                drawLine(peakColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - len, size.height - pad), stroke)
                drawLine(peakColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - len), stroke)
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
        ) {
            if (showSceneBadge && telemetry.sceneLabel.isNotBlank()) {
                Text(
                    text = telemetry.sceneLabel,
                    color = AccentBlueLight,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            if (showFocusPeaking && telemetry.focusPeakingActive) {
                Text(
                    text = "PEAK",
                    color = AccentBlue,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }

            if (showZebraClipping && telemetry.highlightClipPercent > 6f) {
                Text(
                    text = "Zebra ${telemetry.highlightClipPercent.toInt()}%",
                    color = Color(0xFFFF8A80),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
