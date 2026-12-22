package com.novafx.player.model

enum class AspectMode(val label: String) {
    FIT("По размеру экрана"),
    FILL("Заполнить (Crop)"),
    STRETCH("Растянуть"),
    RATIO_16_9("16:9"),
    ORIGINAL("100% (1:1)")
}
