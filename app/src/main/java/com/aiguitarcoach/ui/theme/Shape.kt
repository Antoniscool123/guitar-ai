package com.aiguitarcoach.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object GuitarShapes {
    val HeroCard = RoundedCornerShape(28.dp)
    val Card = RoundedCornerShape(24.dp)
    val BottomSheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val MetricTile = RoundedCornerShape(18.dp)
    val SubTile = RoundedCornerShape(14.dp)
    val CodeBlock = RoundedCornerShape(14.dp)
    val NoteCapsule = RoundedCornerShape(6.dp)
    val Pill = RoundedCornerShape(50)
    val Composer = RoundedCornerShape(28.dp)
    val UserBubble = RoundedCornerShape(
        topStart = 22.dp,
        topEnd = 22.dp,
        bottomStart = 22.dp,
        bottomEnd = 6.dp
    )
}

val GuitarMaterialShapes = Shapes(
    extraSmall = GuitarShapes.NoteCapsule,
    small = GuitarShapes.SubTile,
    medium = GuitarShapes.MetricTile,
    large = GuitarShapes.Card,
    extraLarge = GuitarShapes.HeroCard
)
