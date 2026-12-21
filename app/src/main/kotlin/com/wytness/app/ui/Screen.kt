package com.wytness.app.ui

import com.wytness.app.Recording

sealed interface Screen {
    data object Home : Screen
    data object Library : Screen
    data object Settings : Screen
    data class Detail(val recording: Recording) : Screen
}
