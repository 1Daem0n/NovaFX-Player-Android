package com.novafx.player.model

enum class UpscaleMode(
    val id: Int,
    val shortLabel: String,
    val title: String,
    val description: String,
    val pass1Mode: Int,
    val pass2Mode: Int
) {
    OFF(
        id = 0,
        shortLabel = "OFF",
        title = "Выключено (Bilinear)",
        description = "Стандартное аппаратное сглаживание без доп. нагрузки",
        pass1Mode = 0,
        pass2Mode = 0
    ),
    BICUBIC(
        id = 1,
        shortLabel = "Bicubic",
        title = "Bicubic Catmull-Rom",
        description = "16-точечный мягкий и чёткий апскейлинг без ореолов",
        pass1Mode = 1,
        pass2Mode = 0
    ),
    LANCZOS2(
        id = 2,
        shortLabel = "Lanczos-2",
        title = "Lanczos-2 Anti-Ring",
        description = "Резкий фильтр с подавлением звона на контрастных краях",
        pass1Mode = 2,
        pass2Mode = 0
    ),
    CAS(
        id = 3,
        shortLabel = "CAS",
        title = "Bicubic + FidelityFX CAS",
        description = "Адаптивное повышение резкости без усиления шумов",
        pass1Mode = 1,
        pass2Mode = 2
    ),
    FSR_1_0(
        id = 4,
        shortLabel = "FSR 1.0",
        title = "AMD FSR 1.0 (EASU + RCAS)",
        description = "2-проходный краевой апскейл 360p/480p → 1080p/2K в реальном времени",
        pass1Mode = 3,
        pass2Mode = 1
    ),
    ANIME_FAST(
        id = 5,
        shortLabel = "AnimeFX",
        title = "AnimeFX Line Enhancer",
        description = "Усиление и сглаживание тонких контуров для аниме и мультфильмов",
        pass1Mode = 4,
        pass2Mode = 3
    ),
    SUPER_DETAIL(
        id = 6,
        shortLabel = "SuperSS",
        title = "SuperDetail + SSAA (EASU + RCAS)",
        description = "Максимум чёткости — лучше всего работает при множителе 1.5× или 2.0×",
        pass1Mode = 3,
        pass2Mode = 1
    );

    companion object {
        fun fromId(id: Int): UpscaleMode = entries.firstOrNull { it.id == id } ?: FSR_1_0
    }
}

enum class ScaleFactor(val factor: Float, val label: String) {
    X1_0(1.0f, "1.0×"),
    X1_25(1.25f, "1.25×"),
    X1_5(1.5f, "1.5×"),
    X2_0(2.0f, "2.0×");

    companion object {
        fun fromFactor(value: Float): ScaleFactor =
            entries.minByOrNull { kotlin.math.abs(it.factor - value) } ?: X1_0
    }
}
