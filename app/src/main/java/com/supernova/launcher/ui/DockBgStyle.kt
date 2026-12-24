package com.supernova.launcher.ui

import com.supernova.launcher.data.SettingEnumSerializer

@kotlinx.serialization.Serializable(with = DockBgStyle.Names::class)
enum class DockBgStyle {
    BODY,
    GLASS,
    NONE,
    RECTANGLE,
    SQUARE,
    ROUNDED,
    CARD;

    object Names : SettingEnumSerializer<DockBgStyle>(
        "DockBgStyle", entries, NONE,
        aliases = mapOf("PILL" to ROUNDED, "SQUARE" to RECTANGLE)
    )

    companion object {
        fun fromName(name: String): DockBgStyle = Names.parse(name)
    }
}
