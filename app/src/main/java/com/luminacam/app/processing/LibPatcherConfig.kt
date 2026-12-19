package com.luminacam.app.processing

import android.content.SharedPreferences

/**
 * Configurable Lib Patcher & Sensor Noise Model inspired by trCamera (TIGR).
 * Maintains separate tuning profiles for Back and Front cameras so selfies
 * preserve crisp natural textures with clean indoor chroma noise control.
 */
data class LibPatcherConfig(
    val enabled: Boolean = true,
    val gamma: Float = 1.0f,
    val contrast: Float = 1.06f,
    val exposureEv: Float = 0.0f,
    val sharpness: Float = 0.36f,
    val lumaNoiseReduction: Float = 0.25f,
    val chromaNoiseReduction: Float = 0.50f,
    val saturation: Float = 1.05f,
    val shadows: Float = 0.12f,
    val highlights: Float = 0.12f,
    val awbWarmth: Float = 0.0f,
    val blackLevel: Float = 0.01f
) {
    companion object {
        fun defaultForBack(): LibPatcherConfig = LibPatcherConfig(
            enabled = true,
            gamma = 1.0f,
            contrast = 1.07f,
            exposureEv = 0.0f,
            sharpness = 0.38f,
            lumaNoiseReduction = 0.22f,
            chromaNoiseReduction = 0.45f,
            saturation = 1.06f,
            shadows = 0.12f,
            highlights = 0.14f,
            awbWarmth = 0.005f,
            blackLevel = 0.01f
        )

        /**
         * Front camera profile: stronger chroma denoise for indoor lighting,
         * lighter luma denoise to preserve hair/eyebrow/skin texture without artificial smoothing,
         * gentle shadow lift and natural color reproduction.
         */
        fun defaultForFront(): LibPatcherConfig = LibPatcherConfig(
            enabled = true,
            gamma = 1.03f,
            contrast = 1.04f,
            exposureEv = 0.03f,
            sharpness = 0.35f,
            lumaNoiseReduction = 0.28f,
            chromaNoiseReduction = 0.68f,
            saturation = 1.03f,
            shadows = 0.16f,
            highlights = 0.10f,
            awbWarmth = 0.012f,
            blackLevel = 0.008f
        )

        fun load(prefs: SharedPreferences, isFront: Boolean): LibPatcherConfig {
            val prefix = if (isFront) "lp_front_" else "lp_back_"
            val base = if (isFront) defaultForFront() else defaultForBack()
            return LibPatcherConfig(
                enabled = prefs.getBoolean("${prefix}enabled", base.enabled),
                gamma = prefs.getFloat("${prefix}gamma", base.gamma),
                contrast = prefs.getFloat("${prefix}contrast", base.contrast),
                exposureEv = prefs.getFloat("${prefix}exposure", base.exposureEv),
                sharpness = prefs.getFloat("${prefix}sharpness", base.sharpness),
                lumaNoiseReduction = prefs.getFloat("${prefix}luma_nr", base.lumaNoiseReduction),
                chromaNoiseReduction = prefs.getFloat("${prefix}chroma_nr", base.chromaNoiseReduction),
                saturation = prefs.getFloat("${prefix}saturation", base.saturation),
                shadows = prefs.getFloat("${prefix}shadows", base.shadows),
                highlights = prefs.getFloat("${prefix}highlights", base.highlights),
                awbWarmth = prefs.getFloat("${prefix}warmth", base.awbWarmth),
                blackLevel = prefs.getFloat("${prefix}black_level", base.blackLevel)
            )
        }

        fun save(prefs: SharedPreferences, isFront: Boolean, config: LibPatcherConfig) {
            val prefix = if (isFront) "lp_front_" else "lp_back_"
            prefs.edit()
                .putBoolean("${prefix}enabled", config.enabled)
                .putFloat("${prefix}gamma", config.gamma)
                .putFloat("${prefix}contrast", config.contrast)
                .putFloat("${prefix}exposure", config.exposureEv)
                .putFloat("${prefix}sharpness", config.sharpness)
                .putFloat("${prefix}luma_nr", config.lumaNoiseReduction)
                .putFloat("${prefix}chroma_nr", config.chromaNoiseReduction)
                .putFloat("${prefix}saturation", config.saturation)
                .putFloat("${prefix}shadows", config.shadows)
                .putFloat("${prefix}highlights", config.highlights)
                .putFloat("${prefix}warmth", config.awbWarmth)
                .putFloat("${prefix}black_level", config.blackLevel)
                .apply()
        }
    }
}
