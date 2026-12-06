package com.supernova.launcher.ui

object DrawerKeyboardRoom {
    const val MIN_LANDSCAPE_HEIGHT_DP = 480

    fun hasRoom(landscape: Boolean, windowHeightDp: Int): Boolean =
        !landscape || windowHeightDp >= MIN_LANDSCAPE_HEIGHT_DP
}
