package com.aiguitarcoach.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ui.components.AiSparkIcon
import com.aiguitarcoach.ui.components.glassPressScale
import com.aiguitarcoach.ui.components.glassSpecularBorder
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme

/**
 * De 5 faste hoveddestinationer i den svævende bundnavigation.
 * Indstillinger åbnes via tandhjulsikonet i topbaren, så labels altid har god plads på 360dp.
 * (Kan flyttes til AppDestination.kt sammen med en separat SETTINGS-route.)
 */
enum class MainNavDestination(
    val route: String,
    val label: String,
    val icon: ImageVector?
) {
    COACH(route = "coach", label = "Coach", icon = null), // Bruger AiSparkIcon
    PRACTICE(route = "practice", label = "Øv", icon = Icons.Rounded.MusicNote),
    TUNER(route = "tuner", label = "Tuner", icon = Icons.Rounded.Tune),
    TONE(route = "tone", label = "Tone", icon = Icons.Rounded.GraphicEq),
    PROGRESS(route = "progress", label = "Status", icon = Icons.Rounded.Insights)
}

/**
 * Returnerer true mens soft keyboard er synligt, så FloatingNavBar automatisk skjules
 * og der aldrig opstår dobbelte barer over tastaturet.
 */
@Composable
fun rememberIsKeyboardOpen(): Boolean {
    val density = LocalDensity.current
    return WindowInsets.ime.getBottom(density) > 0
}

/**
 * Svævende, pilleformet bundnavigation i minimalistisk Gemini-stil.
 * Skjules automatisk når soft keyboard åbnes (kan deaktiveres med hideWhenKeyboardOpen = false).
 */
@Composable
fun FloatingNavBar(
    currentDestination: MainNavDestination,
    onSelect: (MainNavDestination) -> Unit,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    hideWhenKeyboardOpen: Boolean = true,
    isAiStreaming: Boolean = false
) {
    val isKeyboardOpen = if (hideWhenKeyboardOpen) rememberIsKeyboardOpen() else false
    val shouldShow = visible && !isKeyboardOpen

    val spacing = GuitarTheme.spacing
    val extendedColors = GuitarTheme.colors

    AnimatedVisibility(
        visible = shouldShow,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(durationMillis = 180)) +
            slideInVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                initialOffsetY = { it / 2 }
            ),
        exit = fadeOut(animationSpec = tween(durationMillis = 140)) +
            slideOutVertically(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                targetOffsetY = { it / 2 }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(
                    start = spacing.floatingNavHorizontalMargin,
                    end = spacing.floatingNavHorizontalMargin,
                    bottom = spacing.floatingNavBottomMargin
                ),
            contentAlignment = Alignment.Center
        ) {
            val navBorderLight = Color.White.copy(
                alpha = if (extendedColors.isDark) 0.28f else 0.55f
            )
            val navBorderDark = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(spacing.floatingNavHeight)
                    .glassSpecularBorder(32.dp, navBorderLight, navBorderDark),
                shape = GuitarShapes.Pill,
                color = extendedColors.floatingNavBackground,
                tonalElevation = 0.dp,
                shadowElevation = 6.dp,
                border = BorderStroke(
                    width = spacing.hairlineBorder,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = spacing.sm)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MainNavDestination.entries.forEach { destination ->
                        FloatingNavTabItem(
                            destination = destination,
                            selected = destination == currentDestination,
                            isAiStreaming = isAiStreaming && destination == MainNavDestination.COACH,
                            onClick = { onSelect(destination) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingNavTabItem(
    destination: MainNavDestination,
    selected: Boolean,
    isAiStreaming: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val indicatorColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 200),
        label = "nav_indicator_color"
    )

    val indicatorWidth by animateDpAsState(
        targetValue = if (selected) 52.dp else 34.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "nav_indicator_width"
    )

    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "nav_icon_color"
    )

    val labelColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "nav_label_color"
    )

    val pressSource = remember { MutableInteractionSource() }
    val indicatorScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "nav_indicator_scale"
    )

    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(GuitarShapes.Pill)
            .glassPressScale(pressSource, pressedScale = 0.96f)
            .selectable(
                selected = selected,
                interactionSource = pressSource,
                indication = null,
                onClick = onClick,
                role = Role.Tab
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .width(indicatorWidth)
                .height(34.dp)
                .graphicsLayer {
                    scaleX = indicatorScale
                    scaleY = indicatorScale
                }
                .clip(GuitarShapes.Pill)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            indicatorColor,
                            indicatorColor.copy(alpha = indicatorColor.alpha * 0.82f)
                        )
                    )
                )
                .glassSpecularBorder(
                    17.dp,
                    Color.White.copy(alpha = 0.22f),
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (destination == MainNavDestination.COACH) {
                AiSparkIcon(
                    size = 20.dp,
                    isGlowing = isAiStreaming,
                    tint = if (selected || isAiStreaming) null else contentColor,
                    contentDescription = null
                )
            } else {
                destination.icon?.let { iconVector ->
                    Icon(
                        imageVector = iconVector,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = destination.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = labelColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
