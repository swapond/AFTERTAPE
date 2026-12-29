package com.example.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AftertapeAccent
import com.example.ui.theme.AftertapeBorder
import com.example.ui.theme.AftertapePrimaryText
import com.example.ui.theme.AftertapeSecondaryText
import com.example.ui.theme.AftertapeSurface
import com.example.ui.theme.AftertapeSurfaceRaised

@Composable
fun HardwareDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = AftertapeBorder,
    )
}

@Composable
fun TechnicalBadge(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    contentDesc: String? = null,
) {
    val borderColor = if (accent) AftertapeAccent else AftertapeBorder
    val textColor = if (accent) AftertapeAccent else AftertapePrimaryText
    val bgColor = if (accent) AftertapeSurfaceRaised else AftertapeSurface.copy(alpha = 0.85f)
    val baseModifier = modifier
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
        .then(if (contentDesc != null) Modifier.semantics { contentDescription = contentDesc } else Modifier)

    if (onClick != null) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = baseModifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(4.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, color = AftertapeAccent),
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Surface(
                color = bgColor,
                shape = RoundedCornerShape(3.dp),
                border = BorderStroke(1.dp, borderColor),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    color = textColor,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    } else {
        Surface(
            modifier = baseModifier,
            color = bgColor,
            shape = RoundedCornerShape(3.dp),
            border = BorderStroke(1.dp, borderColor),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = textColor,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun HardwareIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = AftertapePrimaryText,
    enabled: Boolean = true,
    active: Boolean = false,
    testTag: String? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .size(48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 24.dp, color = AftertapeAccent),
                role = Role.Button,
                onClick = onClick,
            )
            .then(
                if (active) {
                    Modifier
                        .padding(6.dp)
                        .border(1.dp, AftertapeAccent, RoundedCornerShape(4.dp))
                        .background(AftertapeSurfaceRaised.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                } else {
                    Modifier
                },
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> AftertapeSecondaryText.copy(alpha = 0.4f)
                active -> AftertapeAccent
                else -> tint
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun HairlineChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, color = AftertapeAccent),
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(vertical = 8.dp, horizontal = 2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .height(30.dp)
                .border(
                    width = 1.dp,
                    color = if (selected) AftertapeAccent else AftertapeBorder,
                    shape = RoundedCornerShape(3.dp),
                )
                .background(
                    color = if (selected) AftertapeSurfaceRaised else Color.Transparent,
                    shape = RoundedCornerShape(3.dp),
                )
                .padding(horizontal = 10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) AftertapeAccent else AftertapeSecondaryText,
                maxLines = 1,
            )
        }
    }
}
