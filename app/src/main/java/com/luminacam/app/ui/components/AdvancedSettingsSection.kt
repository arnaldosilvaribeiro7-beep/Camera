package com.luminacam.app.ui.components

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminacam.app.ai.NeuralModelManager
import com.luminacam.app.camera.SensorCapabilities
import com.luminacam.app.processing.AdvancedCompPhotoConfig
import com.luminacam.app.processing.HdrMode
import com.luminacam.app.processing.LibPatcherConfig
import com.luminacam.app.processing.PhotographicStyle
import com.luminacam.app.processing.ProcessingXmlProfile
import com.luminacam.app.processing.XmlProfileManager
import com.luminacam.app.ui.theme.AccentBlue
import com.luminacam.app.ui.theme.AccentBlueLight
import com.luminacam.app.ui.theme.CameraBlueDark
import com.luminacam.app.ui.theme.CameraSurface
import com.luminacam.app.ui.theme.CameraSurfaceElevated
import com.luminacam.app.ui.theme.TextPrimary
import com.luminacam.app.ui.theme.TextSecondary

@Composable
fun AdvancedCompPhotoSettingsSection(
    config: AdvancedCompPhotoConfig,
    libPatcher: LibPatcherConfig,
    sensorCaps: SensorCapabilities?,
    xmlProfiles: List<ProcessingXmlProfile>,
    onUpdateConfig: (AdvancedCompPhotoConfig) -> Unit,
    onApplyXmlProfile: (ProcessingXmlProfile) -> Unit,
    onRefreshXmlProfiles: (List<ProcessingXmlProfile>) -> Unit
) {
    val context = LocalContext.current
    val modelStatuses = remember { NeuralModelManager.inspectModels(context) }
    // Exibe somente XMLs importados pelo usuário (sem perfis pré-prontos)
    val importedXmls = remember(xmlProfiles) { xmlProfiles.filter { !it.isDefault } }

    var expandAi by remember { mutableStateOf(true) }
    var expandCompAssist by remember { mutableStateOf(false) }
    var expandCompPhoto by remember { mutableStateOf(false) }
    var expandStyles by remember { mutableStateOf(false) }
    var expandHud by remember { mutableStateOf(false) }
    var expandXml by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            val xmlText = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val parsed = xmlText?.let { XmlProfileManager.parseAndValidateXml(it).getOrNull() }
            if (parsed != null) {
                val displayName = fileName?.removeSuffix(".xml")?.takeIf { it.isNotBlank() } ?: parsed.name
                val imported = parsed.copy(name = displayName, isDefault = false)
                XmlProfileManager.saveProfile(context, imported)
                onRefreshXmlProfiles(XmlProfileManager.listProfiles(context))
                onApplyXmlProfile(imported)
                Toast.makeText(context, "XML '${imported.name}' ativo", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "XML inválido", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        // 1. Inteligência Artificial Local
        CategoryCard(
            title = "Inteligência Artificial",
            icon = Icons.Rounded.AutoAwesome,
            expanded = expandAi,
            onToggle = { expandAi = !expandAi }
        ) {
            AdvSwitchRow(
                title = "Reconhecimento de cena",
                checked = config.aiSceneRecognitionEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(aiSceneRecognitionEnabled = it)) }
            )
            AdvSwitchRow(
                title = "Segmentação de pessoa",
                checked = config.aiPortraitSegEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(aiPortraitSegEnabled = it)) }
            )
            if (config.aiPortraitSegEnabled) {
                AdvSlider(
                    label = if (config.portraitBlurStrength <= 0.01f) "Desfoque do fundo (Off)" else "Desfoque do fundo",
                    value = config.portraitBlurStrength,
                    range = 0.0f..1.0f,
                    valueFormat = "%.2f",
                    onValueChange = { onUpdateConfig(config.copy(portraitBlurStrength = it)) }
                )
            }
            AdvSwitchRow(
                title = "Super-resolução neural",
                checked = config.aiSuperResEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(aiSuperResEnabled = it)) }
            )
            AdvSwitchRow(
                title = "Redução de ruído neural",
                checked = config.aiDenoisingEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(aiDenoisingEnabled = it)) }
            )
            AdvSwitchRow(
                title = "Melhoramento noturno",
                checked = config.aiLowLightEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(aiLowLightEnabled = it)) }
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CameraSurface)
                    .padding(10.dp)
            ) {
                Text(
                    text = "Modelos locais (7)",
                    color = AccentBlueLight,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
                modelStatuses.forEach { st ->
                    val statusColor = if (st.isAvailableLocally) Color(0xFF81C784) else TextSecondary
                    Text(
                        text = "• ${st.spec.displayName}: ${if (st.isAvailableLocally) "OK" else "Ausente"}",
                        color = statusColor,
                        fontSize = 9.sp
                    )
                }
            }
        }

        // 2. Assistente de Composição
        CategoryCard(
            title = "Assistente de Composição",
            icon = Icons.Rounded.CenterFocusStrong,
            expanded = expandCompAssist,
            onToggle = { expandCompAssist = !expandCompAssist }
        ) {
            AdvSwitchRow(
                title = "Ativar no visor",
                checked = config.compositionAssistantEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(compositionAssistantEnabled = it)) }
            )
        }

        // 3. Fotografia Computacional
        CategoryCard(
            title = "Fotografia Computacional",
            icon = Icons.Rounded.PhotoCamera,
            expanded = expandCompPhoto,
            onToggle = { expandCompPhoto = !expandCompPhoto }
        ) {
            AdvSwitchRow(
                title = "Fusão multi-quadro",
                checked = config.burstFusionEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(burstFusionEnabled = it)) }
            )
            AdvSwitchRow(
                title = "Nitidez adaptativa",
                checked = config.adaptiveSharpeningEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(adaptiveSharpeningEnabled = it)) }
            )
            AdvSwitchRow(
                title = "Correção de lente",
                checked = config.lensCorrectionEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(lensCorrectionEnabled = it)) }
            )
        }

        // 4. Qualidade de Imagem e Estilos (sem descrição "16 perfis sem HDR")
        CategoryCard(
            title = "Qualidade de Imagem e Estilos",
            icon = Icons.Rounded.ColorLens,
            expanded = expandStyles,
            onToggle = { expandStyles = !expandStyles }
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                PhotographicStyle.entries.forEach { style ->
                    val selected = config.photographicStyle == style
                    Text(
                        text = style.label,
                        color = if (selected) Color(0xFF061321) else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) AccentBlue else CameraSurface)
                            .clickable { onUpdateConfig(config.copy(photographicStyle = style)) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            if (config.photographicStyle != PhotographicStyle.NATURAL) {
                AdvSlider(
                    label = "Intensidade",
                    value = config.styleIntensity,
                    range = 0.0f..1.5f,
                    valueFormat = "%.2f",
                    onValueChange = { onUpdateConfig(config.copy(styleIntensity = it)) }
                )
            }
        }

        // 5. Interface e Experiência
        CategoryCard(
            title = "Interface e Experiência",
            icon = Icons.Rounded.Visibility,
            expanded = expandHud,
            onToggle = { expandHud = !expandHud }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Modo HDR", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    HdrMode.entries.forEach { mode ->
                        val active = config.hdrMode == mode
                        Text(
                            text = if (mode == HdrMode.OFF) "Off" else mode.label,
                            color = if (active) Color(0xFF061321) else TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) AccentBlue else CameraSurface)
                                .clickable { onUpdateConfig(config.copy(hdrMode = mode)) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            AdvSwitchRow(
                title = "Focus Peaking",
                checked = config.showFocusPeaking,
                onCheckedChange = { onUpdateConfig(config.copy(showFocusPeaking = it)) }
            )
            AdvSwitchRow(
                title = "Zebra de altas luzes",
                checked = config.showZebraClipping,
                onCheckedChange = { onUpdateConfig(config.copy(showZebraClipping = it)) }
            )
        }

        // 6. Armazenamento e Perfis XML (somente importar XML + exibir arquivo importado)
        CategoryCard(
            title = "Armazenamento e Perfis XML",
            icon = Icons.Rounded.Code,
            expanded = expandXml,
            onToggle = { expandXml = !expandXml }
        ) {
            AdvSwitchRow(
                title = "Ativar sistema XML",
                checked = config.xmlSystemEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(xmlSystemEnabled = it)) }
            )
            if (config.xmlSystemEnabled) {
                FilledTonalButton(
                    onClick = { importLauncher.launch(arrayOf("text/xml", "application/xml", "*/*")) },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = CameraBlueDark,
                        contentColor = AccentBlueLight
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Importar XML", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                if (importedXmls.isEmpty()) {
                    Text(
                        text = "Nenhum arquivo XML importado",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                } else {
                    importedXmls.forEach { profile ->
                        val isActive = config.activeXmlProfileId == profile.id
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isActive) CameraBlueDark else CameraSurface)
                                .clickable { onApplyXmlProfile(profile) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "${profile.name}.xml" + if (isActive) " • Ativo" else "",
                                color = if (isActive) AccentBlueLight else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Excluir",
                                color = Color(0xFFFF8A80),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        XmlProfileManager.deleteProfile(context, profile.id)
                                        onRefreshXmlProfiles(XmlProfileManager.listProfiles(context))
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryCard(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CameraSurfaceElevated)
            .padding(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                Text(text = title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = TextSecondary
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun AdvSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF061321),
                checkedTrackColor = AccentBlue
            )
        )
    }
}

@Composable
private fun AdvSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueFormat: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = label, color = TextPrimary, fontSize = 12.sp)
            Text(text = String.format(valueFormat, value), color = AccentBlueLight, fontSize = 12.sp)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AccentBlue,
                activeTrackColor = AccentBlue
            )
        )
    }
}
