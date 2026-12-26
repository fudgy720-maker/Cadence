package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MintGlow
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Tactile, borderless pill button with spring press scale and soft tonal elevation.
 * Zero borders/strokes anywhere. Enforces >= 48.dp touch target height.
 */
@Composable
fun SpatialPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = SlateElevated,
    contentColor: Color = TextPrimary,
    elevation: Dp = 8.dp,
    testTag: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "pill_scale",
    )

    val taggedMod = if (testTag != null) modifier.testTag(testTag) else modifier
    Surface(
        modifier = taggedMod
            .scale(scale)
            .heightIn(min = 48.dp)
            .shadow(elevation = elevation, shape = RoundedCornerShape(50), ambientColor = Color.Black.copy(alpha = 0.45f))
            .clip(RoundedCornerShape(50))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = RoundedCornerShape(50),
        color = containerColor,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * Borderless tonal filter pill (selected lifts to bright MintGlow or accent tone).
 */
@Composable
fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MintGlow,
    testTag: String? = null,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) accent else SlateSurface,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chip_bg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) ObsidianBase else TextSecondary,
        label = "chip_fg",
    )
    val taggedMod = if (testTag != null) modifier.testTag(testTag) else modifier
    Box(
        modifier = taggedMod
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

/**
 * Soft floating micro-badge (non-interactive) for NPS, key mode, OD, BPM, or grades.
 */
@Composable
fun SoftBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = SlateHigher,
    contentColor: Color = TextPrimary,
    mono: Boolean = true,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = if (mono) {
                MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
            } else {
                MaterialTheme.typography.labelMedium
            },
            color = contentColor,
            maxLines = 1,
        )
    }
}

/**
 * Borderless spatial card container with 26.dp generous corner radius and soft tonal depth.
 */
@Composable
fun SpatialCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SlateSurface,
    cornerRadius: Dp = 26.dp,
    elevation: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = RoundedCornerShape(cornerRadius),
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.45f),
            ),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        tonalElevation = 0.dp,
    ) {
        Column { content() }
    }
}
