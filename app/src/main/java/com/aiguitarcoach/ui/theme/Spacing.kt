package com.aiguitarcoach.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class GuitarSpacing(
    val unit: Dp = 4.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val xxxl: Dp = 32.dp,
    val screenHorizontal: Dp = 16.dp,
    val screenHorizontalWide: Dp = 20.dp,
    val cardGap: Dp = 12.dp,
    val sectionGap: Dp = 20.dp,
    val cardPadding: Dp = 16.dp,
    val heroCardPadding: Dp = 20.dp,
    val minTouchTarget: Dp = 48.dp,
    val topBarHeight: Dp = 60.dp,
    val floatingNavHeight: Dp = 64.dp,
    val floatingNavHorizontalMargin: Dp = 20.dp,
    val floatingNavBottomMargin: Dp = 12.dp,
    val listBottomClearance: Dp = 112.dp,
    val coachBottomClearance: Dp = 184.dp,
    val hairlineBorder: Dp = 1.dp
)

val DefaultGuitarSpacing = GuitarSpacing()
