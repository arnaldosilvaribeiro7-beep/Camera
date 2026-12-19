package com.luminacam.app.processing

import android.content.SharedPreferences

/**
 * Configuração de fotografia computacional, HDR ultrarrápido e 7 IAs locais do LuminaCam.
 * - HDR manual com 4 níveis (padrão: HDR DESATIVADO), persistido entre sessões.
 * - Focus Peaking e Zebra Exposure opcionais no visor (sem histograma RGB nesta atualização).
 * - RT-Focuser (7ª IA) e Retinexformer (5ª IA) operam automaticamente sem botão obrigatório.
 */
data class AdvancedCompPhotoConfig(
    // HDR Ultrarrápido (manual, persistido)
    val hdrMode: HdrMode = HdrMode.OFF,
    // Inteligência Artificial Local (7 modelos principais)
    val aiSceneRecognitionEnabled: Boolean = true,
    val aiPortraitSegEnabled: Boolean = true,
    val portraitBlurStrength: Float = 0.0f,
    val aiSuperResEnabled: Boolean = true,
    val aiDenoisingEnabled: Boolean = true,
    val aiLowLightEnabled: Boolean = false,
    // Assistente de Composição
    val compositionAssistantEnabled: Boolean = false,
    // Fotografia Computacional complementar
    val burstFusionEnabled: Boolean = false,
    val adaptiveSharpeningEnabled: Boolean = false,
    val lensCorrectionEnabled: Boolean = false,
    // HUD Profissional do Visor (sem histograma RGB nesta atualização)
    val showFocusPeaking: Boolean = false,
    val showZebraClipping: Boolean = false,
    // Mantido apenas para compatibilidade com perfis XML antigos (não exibido na UI)
    val showHistogram: Boolean = false,
    // Estilos Fotográficos
    val photographicStyle: PhotographicStyle = PhotographicStyle.NATURAL,
    val styleIntensity: Float = 1.0f,
    // Sistema XML
    val xmlSystemEnabled: Boolean = false,
    val activeXmlProfileId: String = ""
) {
    val requiresExtraFrames: Boolean
        get() = burstFusionEnabled || hdrMode != HdrMode.OFF

    val hasAnyActiveFeature: Boolean
        get() = hdrMode != HdrMode.OFF ||
            aiSceneRecognitionEnabled ||
            aiPortraitSegEnabled ||
            aiSuperResEnabled ||
            aiDenoisingEnabled ||
            aiLowLightEnabled ||
            burstFusionEnabled ||
            adaptiveSharpeningEnabled ||
            lensCorrectionEnabled ||
            photographicStyle != PhotographicStyle.NATURAL

    companion object {
        private const val KEY_HDR_MODE = "adv_hdr_mode"
        private const val KEY_AI_SCENE = "adv_ai_scene"
        private const val KEY_AI_PORTRAIT = "adv_ai_portrait"
        private const val KEY_PORTRAIT_BLUR = "adv_portrait_blur"
        private const val KEY_AI_SR = "adv_mf_sr"
        private const val KEY_AI_DENOISE = "adv_ai_denoise"
        private const val KEY_AI_LOW_LIGHT = "adv_night_mode"
        private const val KEY_COMP_ASSIST = "adv_comp_assistant"
        private const val KEY_BURST_FUSION = "adv_burst_fusion"
        private const val KEY_ADAPT_SHARP = "adv_adapt_sharp"
        private const val KEY_LENS_CORR = "adv_lens_corr"
        private const val KEY_FOCUS_PEAKING = "adv_focus_peaking"
        private const val KEY_SHOW_ZEBRA = "adv_show_zebra"
        private const val KEY_PHOTO_STYLE = "adv_photo_style"
        private const val KEY_STYLE_INT = "adv_style_int"
        private const val KEY_XML_ENABLED = "adv_xml_enabled"
        private const val KEY_XML_PROFILE_ID = "adv_xml_profile_id"

        fun load(prefs: SharedPreferences): AdvancedCompPhotoConfig {
            val hdrName = prefs.getString(KEY_HDR_MODE, HdrMode.OFF.name)
            val styleName = prefs.getString(KEY_PHOTO_STYLE, PhotographicStyle.NATURAL.name)
            return AdvancedCompPhotoConfig(
                hdrMode = HdrMode.entries.firstOrNull { it.name == hdrName } ?: HdrMode.OFF,
                aiSceneRecognitionEnabled = prefs.getBoolean(KEY_AI_SCENE, true),
                aiPortraitSegEnabled = prefs.getBoolean(KEY_AI_PORTRAIT, true),
                portraitBlurStrength = prefs.getFloat(KEY_PORTRAIT_BLUR, 0.0f).coerceIn(0f, 1f),
                aiSuperResEnabled = prefs.getBoolean(KEY_AI_SR, true),
                aiDenoisingEnabled = prefs.getBoolean(KEY_AI_DENOISE, true),
                aiLowLightEnabled = prefs.getBoolean(KEY_AI_LOW_LIGHT, false),
                compositionAssistantEnabled = prefs.getBoolean(KEY_COMP_ASSIST, false),
                burstFusionEnabled = prefs.getBoolean(KEY_BURST_FUSION, false),
                adaptiveSharpeningEnabled = prefs.getBoolean(KEY_ADAPT_SHARP, false),
                lensCorrectionEnabled = prefs.getBoolean(KEY_LENS_CORR, false),
                showFocusPeaking = prefs.getBoolean(KEY_FOCUS_PEAKING, false),
                showZebraClipping = prefs.getBoolean(KEY_SHOW_ZEBRA, false),
                showHistogram = false,
                photographicStyle = PhotographicStyle.entries.firstOrNull { it.name == styleName } ?: PhotographicStyle.NATURAL,
                styleIntensity = prefs.getFloat(KEY_STYLE_INT, 1.0f).coerceIn(0f, 1.5f),
                xmlSystemEnabled = prefs.getBoolean(KEY_XML_ENABLED, false),
                activeXmlProfileId = prefs.getString(KEY_XML_PROFILE_ID, "").orEmpty()
            )
        }

        fun save(prefs: SharedPreferences, config: AdvancedCompPhotoConfig) {
            prefs.edit()
                .putString(KEY_HDR_MODE, config.hdrMode.name)
                .putBoolean(KEY_AI_SCENE, config.aiSceneRecognitionEnabled)
                .putBoolean(KEY_AI_PORTRAIT, config.aiPortraitSegEnabled)
                .putFloat(KEY_PORTRAIT_BLUR, config.portraitBlurStrength.coerceIn(0f, 1f))
                .putBoolean(KEY_AI_SR, config.aiSuperResEnabled)
                .putBoolean(KEY_AI_DENOISE, config.aiDenoisingEnabled)
                .putBoolean(KEY_AI_LOW_LIGHT, config.aiLowLightEnabled)
                .putBoolean(KEY_COMP_ASSIST, config.compositionAssistantEnabled)
                .putBoolean(KEY_BURST_FUSION, config.burstFusionEnabled)
                .putBoolean(KEY_ADAPT_SHARP, config.adaptiveSharpeningEnabled)
                .putBoolean(KEY_LENS_CORR, config.lensCorrectionEnabled)
                .putBoolean(KEY_FOCUS_PEAKING, config.showFocusPeaking)
                .putBoolean(KEY_SHOW_ZEBRA, config.showZebraClipping)
                .putString(KEY_PHOTO_STYLE, config.photographicStyle.name)
                .putFloat(KEY_STYLE_INT, config.styleIntensity.coerceIn(0f, 1.5f))
                .putBoolean(KEY_XML_ENABLED, config.xmlSystemEnabled)
                .putString(KEY_XML_PROFILE_ID, config.activeXmlProfileId)
                .apply()
        }
    }
}
