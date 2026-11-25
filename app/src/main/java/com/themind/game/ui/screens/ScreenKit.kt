package com.themind.game.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.ConnectionStatus
import com.themind.game.core.contract.MindPalette

/*
 * Screen-level building blocks shared by every Claude #3 screen.
 * Card/table visuals always come from the frozen MindComponents; these are layout chrome only.
 */

internal val PanelShape = RoundedCornerShape(24.dp)
internal val PillShape = RoundedCornerShape(50)

@Composable
internal fun GlassPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = MindPalette.GlassBorder,
    containerAlpha: Float = 0.78f,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = PanelShape,
        color = MindPalette.DeepCosmos.copy(alpha = containerAlpha),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(MindPalette.RabbitWhite.copy(alpha = 0.05f), Color.Transparent)
                    )
                )
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
internal fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MindPalette.MistSilver
) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.4.sp
    )
}

@Composable
internal fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MindPalette.MistSilver,
    size: Dp = 42.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MindPalette.DeepCosmos.copy(alpha = 0.62f))
            .border(1.dp, MindPalette.GlassBorder, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
internal fun MuteIconButton(isMuted: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, size: Dp = 42.dp) {
    GlassIconButton(
        icon = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
        contentDescription = if (isMuted) "Unmute sound" else "Mute sound",
        onClick = onToggle,
        tint = if (isMuted) MindPalette.MistMuted else MindPalette.AstralCyan,
        modifier = modifier,
        size = size
    )
}

@Composable
internal fun RulesIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 42.dp) {
    GlassIconButton(
        icon = Icons.AutoMirrored.Rounded.HelpOutline,
        contentDescription = "How to play",
        onClick = onClick,
        modifier = modifier,
        size = size
    )
}

/** Compact back-arrow header used by the lobby & setup screens. */
@Composable
internal fun ScreenTopBar(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Back",
            onClick = onBack,
            tint = MindPalette.RabbitWhite
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MindPalette.RabbitWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 3.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = MindPalette.MistSilver,
                    fontSize = 12.sp,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

@Composable
internal fun MindTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    monospace: Boolean = false,
    enabled: Boolean = true,
    accent: Color = MindPalette.AstralCyan
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = MindPalette.MistMuted) } },
        keyboardOptions = keyboardOptions,
        shape = RoundedCornerShape(16.dp),
        textStyle = androidx.compose.ui.text.TextStyle(
            color = MindPalette.RabbitWhite,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
            letterSpacing = if (monospace) 2.sp else 0.4.sp
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = MindPalette.RabbitWhite,
            unfocusedTextColor = MindPalette.RabbitWhite,
            disabledTextColor = MindPalette.MistSilver,
            focusedContainerColor = MindPalette.VoidIndigo.copy(alpha = 0.55f),
            unfocusedContainerColor = MindPalette.VoidIndigo.copy(alpha = 0.4f),
            disabledContainerColor = MindPalette.VoidIndigo.copy(alpha = 0.3f),
            focusedBorderColor = accent,
            unfocusedBorderColor = MindPalette.GlassBorder,
            disabledBorderColor = MindPalette.GlassBorder.copy(alpha = 0.3f),
            focusedLabelColor = accent,
            unfocusedLabelColor = MindPalette.MistSilver,
            disabledLabelColor = MindPalette.MistMuted,
            cursorColor = accent
        )
    )
}

@Composable
internal fun MindSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MindPalette.SolarGold,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (checked) accent else MindPalette.RabbitWhite,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(text = subtitle, color = MindPalette.MistSilver, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MindPalette.VoidIndigo,
                checkedTrackColor = accent,
                checkedBorderColor = accent,
                uncheckedThumbColor = MindPalette.MistSilver,
                uncheckedTrackColor = MindPalette.VoidIndigo.copy(alpha = 0.6f),
                uncheckedBorderColor = MindPalette.GlassBorder
            )
        )
    }
}

/** Small rounded label such as HOST / AI / LAN / YOU. */
@Composable
internal fun TagBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .clip(PillShape)
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.65f), PillShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.2.sp
    )
}

/** Large spaced monospace room code, e.g. `K A Z U`. */
@Composable
internal fun RoomCodePill(code: String, modifier: Modifier = Modifier, fontSize: TextUnit = 26.sp) {
    Text(
        text = code.uppercase().toCharArray().joinToString(" "),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MindPalette.VoidIndigo.copy(alpha = 0.92f))
            .border(1.5.dp, MindPalette.AstralCyan.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        color = MindPalette.AstralCyan,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Black,
        fontSize = fontSize,
        letterSpacing = 2.sp
    )
}

@Composable
internal fun PulsingDot(color: Color, modifier: Modifier = Modifier, size: Dp = 9.dp, pulsing: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "dot")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (pulsing) 0.35f else 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "dot_alpha"
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { this.alpha = alpha }
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
internal fun BreathingText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MindPalette.MistSilver,
    fontSize: TextUnit = 13.sp,
    letterSpacing: TextUnit = 2.sp,
    fontWeight: FontWeight = FontWeight.Bold
) {
    val transition = rememberInfiniteTransition(label = "breath_text")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath_alpha"
    )
    Text(
        text = text,
        modifier = modifier.graphicsLayer { this.alpha = alpha },
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        letterSpacing = letterSpacing,
        textAlign = TextAlign.Center
    )
}

@Composable
internal fun ConnectionStatusChip(status: ConnectionStatus, modifier: Modifier = Modifier, label: String? = null) {
    val (color, text) = when (status) {
        ConnectionStatus.IDLE -> MindPalette.MistMuted to "OFFLINE"
        ConnectionStatus.STARTING -> MindPalette.SolarGold to "CONNECTING"
        ConnectionStatus.CONNECTED -> MindPalette.AstralCyan to "LIVE"
        ConnectionStatus.RECONNECTING -> MindPalette.SolarGold to "RECONNECTING"
        ConnectionStatus.ERROR -> MindPalette.CrimsonFracture to "SIGNAL LOST"
    }
    Row(
        modifier = modifier
            .clip(PillShape)
            .background(MindPalette.VoidIndigo.copy(alpha = 0.7f))
            .border(1.dp, color.copy(alpha = 0.6f), PillShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PulsingDot(color = color, size = 7.dp, pulsing = status != ConnectionStatus.IDLE)
        Spacer(Modifier.width(6.dp))
        Text(
            text = label ?: text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.4.sp
        )
    }
}

/** Compact tertiary glass chip (lighter weight than GlassActionButton). */
@Composable
internal fun CompactGlassChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MindPalette.MistSilver,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    val color = if (enabled) accent else MindPalette.MistMuted
    Row(
        modifier = modifier
            .clip(PillShape)
            .background(color.copy(alpha = if (enabled) 0.12f else 0.05f))
            .border(1.dp, color.copy(alpha = if (enabled) 0.55f else 0.25f), PillShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.4.sp,
            maxLines = 1
        )
    }
}

/**
 * Press-and-hold thumb pad. Each pad owns an independent pointerInput scope, so two pads can be held
 * simultaneously by two different players (multi-touch). The pad always reports release — including when
 * the thumb slides off or the pad leaves composition — so peeked cards can never stay revealed.
 */
@Composable
internal fun HoldPad(
    label: String,
    activeLabel: String,
    accent: Color,
    onHoldChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isActiveExternally: Boolean = false,
    enabled: Boolean = true,
    caption: String? = null
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnHold by rememberUpdatedState(onHoldChanged)
    val active = pressed || isActiveExternally
    val glow by animateFloatAsState(if (active) 1f else 0f, tween(160), label = "pad_glow")
    val border by animateColorAsState(
        if (!enabled) MindPalette.MistMuted.copy(alpha = 0.3f) else if (active) accent else accent.copy(alpha = 0.55f),
        tween(160),
        label = "pad_border"
    )
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .scale(1f - 0.03f * glow)
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.10f + 0.45f * glow), MindPalette.VoidIndigo.copy(alpha = 0.6f)),
                        center = center,
                        radius = size.maxDimension * 0.7f
                    ),
                    cornerRadius = CornerRadius(20.dp.toPx())
                )
            }
            .border(if (active) 2.dp else 1.2.dp, border, shape)
            .semantics { contentDescription = label }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentOnHold(true)
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                        currentOnHold(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (active) activeLabel else label,
                color = if (!enabled) MindPalette.MistMuted else if (active) MindPalette.RabbitWhite else accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.6.sp,
                textAlign = TextAlign.Center
            )
            if (caption != null) {
                Text(
                    text = caption,
                    color = MindPalette.MistSilver.copy(alpha = 0.8f),
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** Top-of-screen toast + dismissable error banner overlay. */
@Composable
internal fun MindMessageHost(
    toast: String?,
    error: String?,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(
            visible = error != null,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it }
        ) {
            val lastError = remember { mutableStateOf("") }
            if (error != null) lastError.value = error
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MindPalette.VoidIndigo.copy(alpha = 0.94f))
                    .border(1.2.dp, MindPalette.CrimsonFracture, RoundedCornerShape(16.dp))
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MindPalette.CrimsonFracture)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = lastError.value,
                    color = MindPalette.RabbitWhite,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.weight(1f)
                )
                GlassIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    onClick = onDismissError,
                    size = 34.dp
                )
            }
        }
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut()
        ) {
            val lastToast = remember { mutableStateOf("") }
            if (toast != null) lastToast.value = toast
            Text(
                text = lastToast.value,
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .clip(PillShape)
                    .background(MindPalette.DeepCosmos.copy(alpha = 0.92f))
                    .border(1.dp, MindPalette.AstralCyan.copy(alpha = 0.55f), PillShape)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                color = MindPalette.RabbitWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }
    }
}
