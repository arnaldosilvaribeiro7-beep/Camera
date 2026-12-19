package com.luminacam.app.processing

import android.content.Context
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.io.StringWriter
import java.util.UUID

/**
 * Formato XML próprio, versionado (v1) e validado para perfis de processamento da Câmera.
 * Não presume compatibilidade com XMLs externos de GCam/LMC/BSG.
 */
data class ProcessingXmlProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val version: Int = CURRENT_SCHEMA_VERSION,
    val isDefault: Boolean = false,
    // Parâmetros de imagem / Lib Patcher controlados pelo perfil
    val hdrIntensity: Float = 0.65f,
    val noiseReduction: Float = 0.40f,
    val sharpness: Float = 0.45f,
    val saturation: Float = 1.0f,
    val contrast: Float = 1.0f,
    val whiteBalanceWarmth: Float = 0.0f,
    val exposureEv: Float = 0.0f,
    // Parâmetros avançados de super-resolução e fusão
    val superResEnabled: Boolean = false,
    val burstFusionEnabled: Boolean = false,
    val adaptiveSharpeningEnabled: Boolean = false,
    val aiDenoisingEnabled: Boolean = false,
    val aiLowLightEnabled: Boolean = false
) {
    fun applyToAdvancedConfig(current: AdvancedCompPhotoConfig): AdvancedCompPhotoConfig {
        return current.copy(
            aiSuperResEnabled = superResEnabled,
            adaptiveSharpeningEnabled = adaptiveSharpeningEnabled,
            aiDenoisingEnabled = aiDenoisingEnabled,
            burstFusionEnabled = burstFusionEnabled,
            activeXmlProfileId = id
        )
    }

    fun applyToLibPatcher(base: LibPatcherConfig): LibPatcherConfig {
        return base.copy(
            contrast = contrast.coerceIn(0.80f, 1.35f),
            exposureEv = exposureEv.coerceIn(-0.50f, 0.50f),
            sharpness = sharpness.coerceIn(0.0f, 0.85f),
            lumaNoiseReduction = noiseReduction.coerceIn(0.0f, 0.80f),
            saturation = saturation.coerceIn(0.75f, 1.40f),
            awbWarmth = whiteBalanceWarmth.coerceIn(-0.06f, 0.06f)
        )
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val ROOT_TAG = "CameraProcessingProfile"
    }
}

object XmlProfileManager {

    private const val PROFILES_DIR = "xml_profiles"

    private fun dir(context: Context): File {
        return File(context.filesDir, PROFILES_DIR).apply { mkdirs() }
    }

    fun defaultProfiles(): List<ProcessingXmlProfile> = listOf(
        ProcessingXmlProfile(
            id = "preset_equilibrado",
            name = "Padrão Equilibrado",
            isDefault = true,
            hdrIntensity = 0.55f,
            noiseReduction = 0.35f,
            sharpness = 0.40f,
            saturation = 1.0f,
            contrast = 1.04f,
            whiteBalanceWarmth = 0.0f,
            exposureEv = 0.0f,
            superResEnabled = false,
            burstFusionEnabled = false,
            adaptiveSharpeningEnabled = true,
            aiDenoisingEnabled = false
        ),
        ProcessingXmlProfile(
            id = "preset_detalhe_sr",
            name = "Super-Resolução 2x (Detalhe)",
            isDefault = true,
            hdrIntensity = 0.65f,
            noiseReduction = 0.45f,
            sharpness = 0.55f,
            saturation = 1.03f,
            contrast = 1.06f,
            whiteBalanceWarmth = 0.0f,
            exposureEv = 0.0f,
            superResEnabled = true,
            burstFusionEnabled = true,
            adaptiveSharpeningEnabled = true,
            aiDenoisingEnabled = true
        ),
        ProcessingXmlProfile(
            id = "preset_noturno_limpo",
            name = "Baixa Luz / HDR Suave",
            isDefault = true,
            hdrIntensity = 0.78f,
            noiseReduction = 0.65f,
            sharpness = 0.32f,
            saturation = 0.98f,
            contrast = 1.05f,
            whiteBalanceWarmth = 0.01f,
            exposureEv = 0.08f,
            superResEnabled = false,
            burstFusionEnabled = true,
            adaptiveSharpeningEnabled = true,
            aiDenoisingEnabled = true
        )
    )

    fun listProfiles(context: Context): List<ProcessingXmlProfile> {
        val folder = dir(context)
        val loaded = folder.listFiles { f -> f.isFile && f.extension.equals("xml", ignoreCase = true) }
            ?.mapNotNull { file ->
                runCatching { parseAndValidateXml(file.readText(Charsets.UTF_8)).getOrNull() }.getOrNull()
            }
            .orEmpty()

        if (loaded.isEmpty()) {
            val defaults = defaultProfiles()
            defaults.forEach { saveProfile(context, it) }
            return defaults
        }
        return loaded.sortedWith(compareByDescending<ProcessingXmlProfile> { it.isDefault }.thenBy { it.name.lowercase() })
    }

    fun saveProfile(context: Context, profile: ProcessingXmlProfile): Boolean {
        return runCatching {
            val safeId = profile.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = File(dir(context), "$safeId.xml")
            file.writeText(serializeToXml(profile), Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    fun duplicateProfile(context: Context, source: ProcessingXmlProfile): ProcessingXmlProfile {
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = "${source.name} (Cópia)",
            isDefault = false
        )
        saveProfile(context, copy)
        return copy
    }

    fun renameProfile(context: Context, profile: ProcessingXmlProfile, newName: String): ProcessingXmlProfile {
        val cleanName = newName.trim().ifEmpty { profile.name }
        val updated = profile.copy(name = cleanName)
        saveProfile(context, updated)
        return updated
    }

    fun deleteProfile(context: Context, profileId: String): Boolean {
        val safeId = profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(dir(context), "$safeId.xml")
        return file.exists() && file.delete()
    }

    fun restoreDefaultProfiles(context: Context): List<ProcessingXmlProfile> {
        val defaults = defaultProfiles()
        defaults.forEach { saveProfile(context, it) }
        return listProfiles(context)
    }

    fun createFromCurrent(
        name: String,
        adv: AdvancedCompPhotoConfig,
        lib: LibPatcherConfig
    ): ProcessingXmlProfile {
        return ProcessingXmlProfile(
            name = name.trim().ifEmpty { "Perfil Personalizado" },
            isDefault = false,
            hdrIntensity = 0.0f,
            noiseReduction = 0.45f,
            sharpness = 0.45f,
            saturation = lib.saturation,
            contrast = lib.contrast,
            whiteBalanceWarmth = lib.awbWarmth,
            exposureEv = lib.exposureEv,
            superResEnabled = adv.aiSuperResEnabled,
            burstFusionEnabled = adv.burstFusionEnabled,
            adaptiveSharpeningEnabled = adv.adaptiveSharpeningEnabled,
            aiDenoisingEnabled = adv.aiDenoisingEnabled
        )
    }

    fun serializeToXml(profile: ProcessingXmlProfile): String {
        val writer = StringWriter()
        val s = Xml.newSerializer()
        s.setOutput(writer)
        s.startDocument("UTF-8", true)
        s.text("\n")
        s.startTag("", ProcessingXmlProfile.ROOT_TAG)
        s.attribute("", "version", profile.version.toString())
        s.attribute("", "id", profile.id)
        s.attribute("", "name", profile.name)
        s.attribute("", "isDefault", profile.isDefault.toString())

        fun tag(name: String, value: String) {
            s.text("\n    ")
            s.startTag("", name)
            s.text(value)
            s.endTag("", name)
        }

        tag("hdrIntensity", profile.hdrIntensity.toString())
        tag("noiseReduction", profile.noiseReduction.toString())
        tag("sharpness", profile.sharpness.toString())
        tag("saturation", profile.saturation.toString())
        tag("contrast", profile.contrast.toString())
        tag("whiteBalanceWarmth", profile.whiteBalanceWarmth.toString())
        tag("exposureEv", profile.exposureEv.toString())
        tag("superResEnabled", profile.superResEnabled.toString())
        tag("burstFusionEnabled", profile.burstFusionEnabled.toString())
        tag("adaptiveSharpeningEnabled", profile.adaptiveSharpeningEnabled.toString())
        tag("aiDenoisingEnabled", profile.aiDenoisingEnabled.toString())

        s.text("\n")
        s.endTag("", ProcessingXmlProfile.ROOT_TAG)
        s.endDocument()
        return writer.toString()
    }

    /**
     * Importador validado: aceita somente o formato versionado CameraProcessingProfile.
     * Rejeita XMLs de GCam/LMC/BSG incompatíveis com mensagem clara.
     */
    fun parseAndValidateXml(xmlText: String): Result<ProcessingXmlProfile> {
        return runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xmlText))

            var foundRoot = false
            var id = UUID.randomUUID().toString()
            var name = "Perfil Importado"
            var version = ProcessingXmlProfile.CURRENT_SCHEMA_VERSION
            var isDefault = false
            val values = mutableMapOf<String, String>()
            var currentTag: String? = null

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        if (!foundRoot) {
                            if (parser.name != ProcessingXmlProfile.ROOT_TAG) {
                                error("Formato XML incompatível: esperado <${ProcessingXmlProfile.ROOT_TAG}> (XMLs de GCam/LMC/BSG não são compatíveis diretamente).")
                            }
                            foundRoot = true
                            version = parser.getAttributeValue(null, "version")?.toIntOrNull()
                                ?: ProcessingXmlProfile.CURRENT_SCHEMA_VERSION
                            id = parser.getAttributeValue(null, "id")?.takeIf { it.isNotBlank() } ?: id
                            name = parser.getAttributeValue(null, "name")?.takeIf { it.isNotBlank() } ?: name
                            isDefault = parser.getAttributeValue(null, "isDefault")?.toBooleanStrictOrNull() ?: false
                        } else {
                            currentTag = parser.name
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val tag = currentTag
                        val txt = parser.text?.trim()
                        if (tag != null && !txt.isNullOrEmpty()) {
                            values[tag] = txt
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == currentTag) {
                            currentTag = null
                        }
                    }
                }
                event = parser.next()
            }

            if (!foundRoot) {
                error("Arquivo XML vazio ou inválido.")
            }
            if (version > ProcessingXmlProfile.CURRENT_SCHEMA_VERSION) {
                error("Versão de XML não suportada (v$version).")
            }

            ProcessingXmlProfile(
                id = id,
                name = name,
                version = version,
                isDefault = isDefault,
                hdrIntensity = (values["hdrIntensity"]?.toFloatOrNull() ?: 0.65f).coerceIn(0f, 1f),
                noiseReduction = (values["noiseReduction"]?.toFloatOrNull() ?: 0.40f).coerceIn(0f, 1f),
                sharpness = (values["sharpness"]?.toFloatOrNull() ?: 0.45f).coerceIn(0f, 1f),
                saturation = (values["saturation"]?.toFloatOrNull() ?: 1.0f).coerceIn(0.75f, 1.40f),
                contrast = (values["contrast"]?.toFloatOrNull() ?: 1.0f).coerceIn(0.80f, 1.35f),
                whiteBalanceWarmth = (values["whiteBalanceWarmth"]?.toFloatOrNull() ?: 0.0f).coerceIn(-0.06f, 0.06f),
                exposureEv = (values["exposureEv"]?.toFloatOrNull() ?: 0.0f).coerceIn(-0.50f, 0.50f),
                superResEnabled = values["superResEnabled"]?.toBooleanStrictOrNull() ?: false,
                burstFusionEnabled = values["burstFusionEnabled"]?.toBooleanStrictOrNull() ?: false,
                adaptiveSharpeningEnabled = values["adaptiveSharpeningEnabled"]?.toBooleanStrictOrNull() ?: false,
                aiDenoisingEnabled = values["aiDenoisingEnabled"]?.toBooleanStrictOrNull() ?: false
            )
        }
    }
}
