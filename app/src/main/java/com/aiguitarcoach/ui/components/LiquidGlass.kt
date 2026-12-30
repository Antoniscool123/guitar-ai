package com.aiguitarcoach.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme

/**
 * Liquid Glass-designsystem (ren Compose, ingen blur-biblioteker):
 * frostede lagdelte flader, spejlblank 1dp kant-gradient, diskret indre
 * lys og fjedrende tryk-feedback. Alt kører på API 26+; blødheden i
 * baggrunds-orbs skabes med radiale gradients (ingen GPU-blur nødvendig,
 * og indhold ovenpå sløres aldrig).
 */

// ───────────────────────── Tryk-feedback ─────────────────────────

/**
 * Fjedrende nedskalering ved tryk via graphicsLayer (ingen layout-målning).
 * Samme [interactionSource] skal gives til clickable() på elementet.
 */
@Composable
fun Modifier.glassPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "glass_press_scale"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// ───────────────────────── Spejlblank kant ─────────────────────────

/**
 * 1dp spekulær kant: lys øverst→venstre til afdæmpet nederst→højre —
 * efterligner lysbrydning i glas. Tegnes bag indholdet, oven på fyldet.
 */
fun Modifier.glassSpecularBorder(
    cornerRadius: Dp,
    light: Color,
    dark: Color,
    width: Dp = 1.dp
): Modifier = drawBehind {
    val stroke = width.toPx()
    val inset = stroke / 2f
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(light, dark),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        ),
        topLeft = Offset(inset, inset),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx()),
        style = Stroke(width = stroke)
    )
}

// ───────────────────────── Atmosfærisk baggrund ─────────────────────────

/**
 * Levende baggrund: dyb rolig grundfarve + 3 store bløde radiale
 * lys-orbs der driver meget langsomt (graphicsLayer-translation — ingen
 * recomposition pr. frame) og skifter diskret position med den aktive
 * fane ([activeTabIndex] 0..3). Bevidst INGEN Modifier.blur(): blødheden
 * kommer fra radiale gradients, så det er sikkert og billigt på API 26+.
 */
@Composable
fun AmbientGlassBackdrop(
    activeTabIndex: Int,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val isDark = colors.isDark

    val transition = rememberInfiniteTransition(label = "ambient_orbs")
    val driftA by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 34000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_drift_a"
    )
    val driftB by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 46000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_drift_b"
    )

    val tabShift by animateFloatAsState(
        targetValue = activeTabIndex.toFloat().coerceIn(0f, 4f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessVeryLow
        ),
        label = "ambient_tab_shift"
    )

    val blueAlpha = if (isDark) 0.34f else 0.20f
    val indigoAlpha = if (isDark) 0.26f else 0.16f
    val warmAlpha = if (isDark) 0.10f else 0.07f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(scheme.background, scheme.surfaceContainerLow)
                )
            )
    ) {
        // Orb 1: accent-blå øverst til venstre.
        Orb(
            color = colors.aiGradient[0],
            alpha = blueAlpha,
            size = 430.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .graphicsLayer {
                    translationX = (driftA - 0.5f) * 120.dp.toPx() + tabShift * 16.dp.toPx()
                    translationY = (0.5f - driftA) * 80.dp.toPx()
                }
        )
        // Orb 2: indigo midt til højre — glider modsat pr. fane.
        Orb(
            color = colors.aiGradient[1],
            alpha = indigoAlpha,
            size = 390.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .graphicsLayer {
                    translationX = (driftB - 0.5f) * 110.dp.toPx() - tabShift * 18.dp.toPx()
                    translationY = (driftB - 0.5f) * 90.dp.toPx() + tabShift * 10.dp.toPx()
                }
        )
        // Orb 3: meget svag varm accent nederst til højre.
        Orb(
            color = Color(0xFFFFB26B),
            alpha = warmAlpha,
            size = 330.dp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .graphicsLayer {
                    translationX = (0.5f - driftA) * 90.dp.toPx()
                    translationY = (driftB - 0.5f) * 80.dp.toPx()
                }
        )
        // Diskret bund-vignette så svævende nav/barer forbliver læsbare.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.55f to Color.Transparent,
                            1f to scheme.background.copy(alpha = if (isDark) 0.35f else 0.18f)
                        )
                    )
                )
        )
    }
}

@Composable
private fun Orb(
    color: Color,
    alpha: Float,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val radiusPx = with(density) { size.toPx() * 0.5f }
    Box(
        modifier = modifier
            .size(size)
            .background(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = alpha), Color.Transparent),
                    radius = radiusPx
                ),
                shape = CircleShape
            )
    )
}

// ───────────────────────── Glas-kort ─────────────────────────

/**
 * Frostet glas-kort: lagdelt semi-transparent gradientfyld + diagonal
 * sheen + spejlblank kant-gradient + indre top-highlight.
 * Tekstindhold forbliver skarpt (fyldet er kun baggrundslag).
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = GuitarShapes.Card,
    cornerRadius: Dp = 24.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = GuitarTheme.colors.isDark
    val interactionSource = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current

    val fillTop = scheme.surfaceContainer.copy(alpha = if (isDark) 0.78f else 0.82f)
    val fillBottom = scheme.surfaceContainer.copy(alpha = if (isDark) 0.55f else 0.62f)
    val borderLight = Color.White.copy(alpha = if (isDark) 0.30f else 0.55f)
    val borderDark = scheme.outlineVariant.copy(alpha = 0.55f)

    var cardModifier = modifier
        .clip(shape)
        .background(Brush.verticalGradient(listOf(fillTop, fillBottom)))
        .glassSpecularBorder(cornerRadius, borderLight, borderDark)
    if (onClick != null) {
        cardModifier = cardModifier
            .glassPressScale(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
    }
    Box(modifier = cardModifier.padding(contentPadding)) {
        // Indre top-highlight (diskret lyslinje øverst i glasset).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.White.copy(alpha = if (isDark) 0.07f else 0.35f),
                            0.22f to Color.Transparent
                        )
                    )
                )
        )
        content()
    }
}

// ───────────────────────── Glas-knap ─────────────────────────

/**
 * Primær/sekundær/destruktiv glas-knap med spejlblank kant, top-sheen og
 * fjedrende tryk-respons (0.97 + diskret haptik). Kerne i TonalPillButton.
 */
@Composable
fun LiquidGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    visual: PillVisual = PillVisual.PRIMARY,
    enabled: Boolean = true
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val isDark = colors.isDark
    val interactionSource = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current

    val contentColor = when (visual) {
        PillVisual.PRIMARY -> scheme.onPrimary
        PillVisual.SECONDARY -> scheme.onSurface
        PillVisual.DESTRUCTIVE -> colors.statusMiss
    }
    val brush = when (visual) {
        PillVisual.PRIMARY -> Brush.verticalGradient(
            listOf(scheme.primary, scheme.primary.copy(alpha = 0.92f))
        )
        PillVisual.SECONDARY -> Brush.verticalGradient(
            listOf(
                scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.85f else 0.9f),
                scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.62f else 0.7f)
            )
        )
        PillVisual.DESTRUCTIVE -> Brush.verticalGradient(
            listOf(
                colors.statusMissContainer,
                colors.statusMissContainer.copy(alpha = colors.statusMissContainer.alpha * 0.75f)
            )
        )
    }
    val borderLight = when (visual) {
        PillVisual.PRIMARY -> Color.White.copy(alpha = 0.35f)
        PillVisual.SECONDARY -> Color.White.copy(alpha = if (isDark) 0.22f else 0.5f)
        PillVisual.DESTRUCTIVE -> colors.statusMiss.copy(alpha = 0.45f)
    }
    val borderDark = when (visual) {
        PillVisual.PRIMARY -> scheme.primary.copy(alpha = 0.25f)
        PillVisual.SECONDARY -> scheme.outlineVariant.copy(alpha = 0.6f)
        PillVisual.DESTRUCTIVE -> colors.statusMiss.copy(alpha = 0.3f)
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .then(if (enabled) Modifier.glassPressScale(interactionSource) else Modifier)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(GuitarShapes.Pill)
            .background(brush)
            .glassSpecularBorder(24.dp, borderLight, borderDark)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                enabled = enabled
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        // Top-sheen.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.White.copy(alpha = 0.10f),
                            0.5f to Color.Transparent
                        )
                    )
                )
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1
        )
    }
}

// ───────────────────────── Glas-chip ─────────────────────────

/**
 * Glas-filterchip med glidende farve-/kant-overgang ved valg og
 * fjedrende tryk-feedback. Kerne i FilterChipPill (48dp touch-target,
 * 38dp visuel pille bevaret).
 */
@Composable
fun LiquidGlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = GuitarTheme.colors.isDark
    val interactionSource = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current

    val container by animateColorAsState(
        targetValue = if (selected) scheme.secondaryContainer
        else scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.72f else 0.82f),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "chip_container"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "chip_content"
    )
    val borderDark by animateColorAsState(
        targetValue = if (selected) scheme.outlineVariant.copy(alpha = 0.25f)
        else scheme.outlineVariant.copy(alpha = 0.65f),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "chip_border"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp, minWidth = 48.dp)
            .glassPressScale(interactionSource, pressedScale = 0.94f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(38.dp)
                .clip(GuitarShapes.Pill)
                .background(
                    Brush.verticalGradient(
                        listOf(container, container.copy(alpha = container.alpha * 0.82f))
                    )
                )
                .glassSpecularBorder(
                    19.dp,
                    Color.White.copy(alpha = if (isDark) 0.16f else 0.4f),
                    borderDark
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
