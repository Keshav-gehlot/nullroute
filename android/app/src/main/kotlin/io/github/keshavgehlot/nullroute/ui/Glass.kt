package io.github.keshavgehlot.nullroute.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Space reserved at the bottom for the docked navigation bar. */
val LocalNavClearance = compositionLocalOf { 0.dp }

val NavBarHeight: Dp = 64.dp
