package com.luminacam.app.camera

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

data class RootCameraStatus(
    val isRootAvailable: Boolean,
    val hal3Enabled: Boolean,
    val mfnrDisabledForFreeze: Boolean,
    val statusMessage: String
)

/**
 * Integração opcional via Root (su / Magisk / KernelSU) para ajustar propriedades
 * de baixo nível do HAL Camera2/Qualcomm (desativar MFNR temporal em modo Congelamento
 * e expor recursos completos do driver).
 */
object RootCameraTuner {

    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        runExec("id")?.contains("uid=0") == true
    }

    suspend fun applyRootCameraTuning(freezeActive: Boolean): RootCameraStatus = withContext(Dispatchers.IO) {
        val hasRoot = checkRootAccess()
        if (!hasRoot) {
            return@withContext RootCameraStatus(
                isRootAvailable = false,
                hal3Enabled = false,
                mfnrDisabledForFreeze = false,
                statusMessage = "Root (su) não concedido ou indisponível"
            )
        }

        val mfnrVal = if (freezeActive) "0" else "1"
        val cmds = listOf(
            "setprop persist.camera.HAL3.enabled 1",
            "setprop persist.vendor.camera.HAL3.enabled 1",
            "setprop persist.vendor.camera.expose.aux 1",
            "setprop persist.vendor.camera.mfnr.enable $mfnrVal",
            "setprop vendor.camera.mfnr.enable $mfnrVal"
        ).joinToString(" ; ")

        runExec(cmds)

        val halProp = runExec("getprop persist.vendor.camera.HAL3.enabled")?.trim().orEmpty()
        RootCameraStatus(
            isRootAvailable = true,
            hal3Enabled = halProp == "1" || halProp.isEmpty(),
            mfnrDisabledForFreeze = freezeActive,
            statusMessage = if (freezeActive) {
                "Root ativo • HAL3 + MFNR desligado para congelamento"
            } else {
                "Root ativo • HAL3 e lentes auxiliares liberadas"
            }
        )
    }

    private fun runExec(command: String): String? {
        return runCatching {
            val proc = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return null
            }
            proc.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull()
    }
}
