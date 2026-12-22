package com.novafx.player.mpv

import `is`.xyz.mpv.MPVLib

enum class MpvPreset(val title: String, val description: String) {
    OFF("Выкл (Bilinear)", "Минимальная нагрузка на батарею"),
    LANCZOS("ewa_lanczossharp", "Классический резкий апскейл без нейросетей"),
    FSR("AMD FSR 1.0", "Быстрый игровой/кино апскейлинг в реальном времени"),
    SSIM_SUPER_RES("SSimSuperRes + Krig", "Высококачественное восстановление чёткости и цветности"),
    RAVU_LITE("RAVU Lite AR r3", "Лёгкий сбалансированный апскейлер для 360p/480p → 1080p"),
    ANIME4K_FAST("Anime4K Fast (M)", "Чёткие линии для аниме в реальном времени"),
    ANIME4K_HQ("Anime4K HQ (L)", "Максимальное качество для аниме (требует мощный GPU)"),
    FSRCNNX_X2("FSRCNNX x2 8-0-4-1", "Нейросетевой 2× апскейлинг (высокая нагрузка)")
}

enum class DeinterlaceMode(val prop: String, val title: String) {
    OFF("no", "Выключен"),
    YADIF("yes", "Yadif (быстрый)"),
    BWDIF("yes", "Bwdif (качественный)")
}

/**
 * Runtime controller for libmpv / MPVLib.
 * Requires mpv-android libmpv.aar placed in app/libs/ and GLSL shaders downloaded
 * via scripts/download_mpv_shaders.sh into app/src/main/assets/shaders/.
 */
class MpvUpscaleEngine(private val shadersDir: String) {

    fun applyPreset(preset: MpvPreset) {
        when (preset) {
            MpvPreset.OFF -> {
                MPVLib.setPropertyString("scale", "bilinear")
                MPVLib.setPropertyString("cscale", "bilinear")
                MPVLib.setPropertyString("glsl-shaders", "")
            }
            MpvPreset.LANCZOS -> {
                MPVLib.setPropertyString("scale", "ewa_lanczossharp")
                MPVLib.setPropertyString("cscale", "ewa_lanczossharp")
                MPVLib.setPropertyString("glsl-shaders", "")
            }
            MpvPreset.FSR -> {
                MPVLib.setPropertyString("scale", "spline36")
                MPVLib.setPropertyString("cscale", "spline36")
                MPVLib.setPropertyString("glsl-shaders", "$shadersDir/FSR.glsl")
            }
            MpvPreset.SSIM_SUPER_RES -> {
                MPVLib.setPropertyString("scale", "ewa_lanczossharp")
                MPVLib.setPropertyString("cscale", "ewa_lanczossharp")
                MPVLib.setPropertyString(
                    "glsl-shaders",
                    "$shadersDir/KrigBilateral.glsl:$shadersDir/SSimSuperRes.glsl"
                )
            }
            MpvPreset.RAVU_LITE -> {
                MPVLib.setPropertyString("scale", "spline36")
                MPVLib.setPropertyString("cscale", "spline36")
                MPVLib.setPropertyString("glsl-shaders", "$shadersDir/ravu-lite-ar-r3.hook")
            }
            MpvPreset.ANIME4K_FAST -> {
                MPVLib.setPropertyString("scale", "spline36")
                MPVLib.setPropertyString("cscale", "spline36")
                MPVLib.setPropertyString(
                    "glsl-shaders",
                    listOf(
                        "$shadersDir/Anime4K_Clamp_Highlights.glsl",
                        "$shadersDir/Anime4K_Restore_CNN_M.glsl",
                        "$shadersDir/Anime4K_Upscale_CNN_x2_M.glsl",
                        "$shadersDir/Anime4K_AutoDownscalePre_x2.glsl"
                    ).joinToString(":")
                )
            }
            MpvPreset.ANIME4K_HQ -> {
                MPVLib.setPropertyString("scale", "spline36")
                MPVLib.setPropertyString("cscale", "spline36")
                MPVLib.setPropertyString(
                    "glsl-shaders",
                    listOf(
                        "$shadersDir/Anime4K_Clamp_Highlights.glsl",
                        "$shadersDir/Anime4K_Restore_CNN_VL.glsl",
                        "$shadersDir/Anime4K_Upscale_CNN_x2_VL.glsl",
                        "$shadersDir/Anime4K_AutoDownscalePre_x2.glsl"
                    ).joinToString(":")
                )
            }
            MpvPreset.FSRCNNX_X2 -> {
                MPVLib.setPropertyString("scale", "ewa_lanczos")
                MPVLib.setPropertyString("cscale", "ewa_lanczos")
                MPVLib.setPropertyString("glsl-shaders", "$shadersDir/FSRCNNX_x2_8-0-4-1.glsl")
            }
        }
    }

    fun applyDeinterlace(mode: DeinterlaceMode) {
        when (mode) {
            DeinterlaceMode.OFF -> {
                MPVLib.setPropertyString("vf", "")
                MPVLib.setPropertyString("deinterlace", "no")
            }
            DeinterlaceMode.YADIF -> {
                MPVLib.setPropertyString("vf", "yadif")
                MPVLib.setPropertyString("deinterlace", "no")
            }
            DeinterlaceMode.BWDIF -> {
                MPVLib.setPropertyString("vf", "bwdif")
                MPVLib.setPropertyString("deinterlace", "no")
            }
        }
    }

    fun setDeband(enabled: Boolean) {
        MPVLib.setPropertyString("deband", if (enabled) "yes" else "no")
    }

    fun setSpeed(speed: Double) {
        MPVLib.setPropertyDouble("speed", speed.coerceIn(0.25, 4.0))
    }

    /**
     * Enables real-time side-by-side comparison inside libmpv using lavfi or split preview
     * (note: for interactive draggable A/B split, the Media3 OpenGL ES variant is recommended).
     */
    fun resetFilters() {
        MPVLib.setPropertyString("glsl-shaders", "")
        MPVLib.setPropertyString("vf", "")
        MPVLib.setPropertyString("deinterlace", "no")
    }
}
