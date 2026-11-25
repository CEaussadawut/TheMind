package com.themind.game.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.themind.game.core.contract.MindPalette
import com.themind.game.ui.shaders.drawAura
import com.themind.game.ui.shaders.rememberLoopPhase
import com.themind.game.ui.theme.MindMotion
import com.themind.game.ui.theme.MindShapes
import com.themind.game.ui.theme.MindTextStyles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// Geometry (pure, all values in dp)
// ---------------------------------------------------------------------------------------------

internal data class FanSlot(val centerX: Float, val bottomY: Float, val rotation: Float)

internal data class FanLayout(
    val cardWidth: Float,
    val cardHeight: Float,
    val height: Float,
    val slots: List<FanSlot>
)

/**
 * Organic tabletop arc for 1..12 cards. Card 0 (the lowest, the only playable one) stands slightly
 * apart on the left so it is always fully visible; the rest fan to its right with every top-left
 * corner index readable — even 12 cards on a 360 dp-wide phone.
 */
internal object HandFanGeometry {
    const val TOP_ROOM = 46f
    const val BOTTOM_ROOM = 10f
    const val SIDE_MARGIN = 12f
    const val MAX_ARC = 14f
    const val MAX_TILT = 12f
    private const val MAX_CARD = 108f
    private const val MIN_CARD = 36f
    private const val HERO_GAP = 0.92f
    private const val MIN_STEP = 0.28f
    private const val MAX_STEP = 0.62f

    /** Stable fan height regardless of card count, so screens never jump between levels. */
    val preferredHeight: Float = TOP_ROOM + MAX_ARC + MAX_CARD * 1.5f + BOTTOM_ROOM

    fun compute(count: Int, width: Float, maxHeight: Float?): FanLayout {
        val n = count.coerceAtLeast(0)
        val height = if (maxHeight != null) min(maxHeight, preferredHeight) else preferredHeight
        if (n == 0) return FanLayout(0f, 0f, height, emptyList())

        val usable = (width - SIDE_MARGIN * 2f).coerceAtLeast(60f)
        val arc = if (n <= 2) 4f else min(MAX_ARC, 1.6f * (n - 1))
        val byHeight = ((height - TOP_ROOM - BOTTOM_ROOM - arc) / 1.5f).coerceAtLeast(MIN_CARD)
        var cw = minOf((MAX_CARD + 3.8f - n * 3.8f).coerceIn(70f, MAX_CARD), width * 0.40f, byHeight)

        var gap = 0f
        var step = 0f
        if (n == 2) {
            if (cw * (1f + HERO_GAP) > usable) cw = usable / (1f + HERO_GAP)
            gap = cw * HERO_GAP
        } else if (n > 2) {
            gap = cw * HERO_GAP
            step = ((usable - cw - gap) / (n - 2)).coerceAtMost(cw * MAX_STEP)
            if (step < cw * MIN_STEP) {
                cw = min(cw, usable / (1f + HERO_GAP + MIN_STEP * (n - 2)))
                gap = cw * HERO_GAP
                step = ((usable - cw - gap) / (n - 2)).coerceIn(cw * MIN_STEP * 0.9f, cw * MAX_STEP)
            }
        }
        val ch = cw * 1.5f
        val span = cw + gap + step * (n - 2).coerceAtLeast(0)
        val firstCenter = (width - span) / 2f + cw / 2f
        val xs = FloatArray(n) { i -> if (i == 0) firstCenter else firstCenter + gap + step * (i - 1) }
        val tilt = if (n == 1) 0f else min(MAX_TILT, 2.2f * (n - 1))
        val minX = xs.first()
        val spanX = (xs.last() - minX).coerceAtLeast(1f)
        val baseBottom = height - BOTTOM_ROOM
        val slots = List(n) { i ->
            val t = if (n == 1) 0.5f else (xs[i] - minX) / spanX
            val c = 2f * t - 1f
            FanSlot(
                centerX = xs[i],
                bottomY = baseBottom - arc * (1f - c * c),
                rotation = c * tilt
            )
        }
        return FanLayout(cw, ch, height, slots)
    }
}

// ---------------------------------------------------------------------------------------------
// Interaction state
// ---------------------------------------------------------------------------------------------

private const val THROW_THRESHOLD_DP = 90f
private const val FLING_VELOCITY_DP = 1100f
private const val FLING_MIN_DISTANCE_DP = 26f
private const val TAP_MAX_MILLIS = 450L
private const val HERO_RAISE_DP = 10f
private const val FIRE_COOLDOWN_MILLIS = 280L

@Stable
private class HeroDragState {
    var offsetX by mutableFloatStateOf(0f)
    var offsetY by mutableFloatStateOf(0f)
    var pressed by mutableStateOf(false)
    var dragging by mutableStateOf(false)
    private var returnJob: Job? = null

    fun cancelReturn() {
        returnJob?.cancel()
        returnJob = null
    }

    fun snapHome() {
        cancelReturn()
        offsetX = 0f
        offsetY = 0f
    }

    fun springHome(scope: CoroutineScope) {
        cancelReturn()
        val startX = offsetX
        val startY = offsetY
        returnJob = scope.launch {
            launch { animate(startX, 0f, animationSpec = MindMotion.CardReturn) { v, _ -> offsetX = v } }
            animate(startY, 0f, animationSpec = MindMotion.CardReturn) { v, _ -> offsetY = v }
        }
    }
}

/** A card that has been thrown: it keeps flying upward and fading even after the hand updates. */
private class LaunchedCard(
    val value: Int,
    val centerX: Float,
    val bottomY: Float,
    val rotation: Float,
    val offsetX: Float,
    val offsetY: Float,
    val cardWidth: Float,
    val faceDown: Boolean
)

@Stable
private class LaunchState {
    var card by mutableStateOf<LaunchedCard?>(null)
    var hiddenValue by mutableStateOf<Int?>(null)
    var lastFireAt = Long.MIN_VALUE / 2
    val progress = Animatable(0f)
}

// ---------------------------------------------------------------------------------------------
// The fan
// ---------------------------------------------------------------------------------------------

@Composable
internal fun HandFan(
    cards: List<Int>,
    canPlay: Boolean,
    onPlayLowestCard: () -> Unit,
    onCardHover: (Int) -> Unit,
    isFaceDown: Boolean,
    modifier: Modifier
) {
    val sorted = remember(cards) { cards.sorted() }
    val onPlay by rememberUpdatedState(onPlayLowestCard)
    val onHover by rememberUpdatedState(onCardHover)
    val canPlayNow = rememberUpdatedState(canPlay)
    val faceDownNow = rememberUpdatedState(isFaceDown)
    val scope = rememberCoroutineScope()
    val hero = remember { HeroDragState() }
    val launchState = remember { LaunchState() }
    val heroPhase = rememberLoopPhase(2400, "hero_halo")

    // Un-hide a thrown card once it leaves the hand (or after a timeout if the play was rejected).
    LaunchedEffect(sorted, launchState.hiddenValue) {
        val hidden = launchState.hiddenValue ?: return@LaunchedEffect
        if (hidden !in sorted) {
            launchState.hiddenValue = null
        } else {
            delay(900)
            launchState.hiddenValue = null
        }
    }
    // A new lowest card always starts at rest.
    LaunchedEffect(sorted.firstOrNull()) { hero.snapHome() }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val layout = remember(sorted.size, maxWidth, maxHeight, constraints.hasBoundedHeight) {
            HandFanGeometry.compute(
                count = sorted.size,
                width = maxWidth.value,
                maxHeight = if (constraints.hasBoundedHeight) maxHeight.value else null
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(layout.height.dp)
                .align(Alignment.BottomCenter)
        ) {
            val heroSlot = layout.slots.firstOrNull()

            if (heroSlot != null) {
                LaunchTrail(hero = hero, slot = heroSlot, layout = layout, canPlay = canPlay)
            }

            sorted.forEachIndexed { index, value ->
                key(value) {
                    val slot = layout.slots[index]
                    HandCard(
                        value = value,
                        index = index,
                        slot = slot,
                        layout = layout,
                        canPlay = canPlay,
                        isFaceDown = isFaceDown,
                        hidden = launchState.hiddenValue == value,
                        hero = hero,
                        heroPhase = heroPhase,
                        onPress = { if (!faceDownNow.value) onHover(value) },
                        onFire = fire@{
                            // Never double-throw: ignore a card already in flight and any re-fire
                            // within a short cooldown (a stray double-tap must not cost a life).
                            val now = SystemClock.uptimeMillis()
                            if (launchState.hiddenValue == value || now - launchState.lastFireAt < FIRE_COOLDOWN_MILLIS) {
                                return@fire
                            }
                            launchState.lastFireAt = now
                            launchState.card = LaunchedCard(
                                value = value,
                                centerX = slot.centerX,
                                bottomY = slot.bottomY - HERO_RAISE_DP,
                                rotation = slot.rotation,
                                offsetX = hero.offsetX,
                                offsetY = hero.offsetY,
                                cardWidth = layout.cardWidth,
                                faceDown = faceDownNow.value
                            )
                            launchState.hiddenValue = value
                            hero.snapHome()
                            scope.launch {
                                launchState.progress.snapTo(0f)
                                launchState.progress.animateTo(1f, tween(340, easing = MindMotion.EaseOutCubic))
                                launchState.card = null
                            }
                            onPlay()
                        },
                        canPlayNow = canPlayNow,
                        scope = scope
                    )
                }
            }

            if (heroSlot != null && canPlay && launchState.hiddenValue == null) {
                PlayCue(hero = hero, slot = heroSlot, layout = layout)
            }

            launchState.card?.let { flying -> LaunchGhost(flying, launchState.progress) }
        }
    }
}

/** Spring-animated slot transform + one-time deal-in entrance shared by every card in the fan. */
@Stable
private class SlotMotion(
    val x: State<Float>,
    val y: State<Float>,
    val rotation: State<Float>,
    val sizeScale: Animatable<Float, *>,
    val enter: Animatable<Float, *>
)

@Composable
private fun rememberSlotMotion(slot: FanSlot, layout: FanLayout, dealIndex: Int): SlotMotion {
    val x = animateFloatAsState(slot.centerX, MindMotion.CardSettle, label = "slot_x")
    val y = animateFloatAsState(slot.bottomY, MindMotion.CardSettle, label = "slot_y")
    val rotation = animateFloatAsState(slot.rotation, MindMotion.CardSettle, label = "slot_rot")
    val sizeScale = remember { Animatable(1f) }
    val lastWidth = remember { floatArrayOf(layout.cardWidth) }
    LaunchedEffect(layout.cardWidth) {
        val previous = lastWidth[0]
        lastWidth[0] = layout.cardWidth
        if (previous > 0f && previous != layout.cardWidth) {
            sizeScale.snapTo(previous / layout.cardWidth)
            sizeScale.animateTo(1f, MindMotion.CardSettle)
        }
    }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(dealIndex * 42L)
        enter.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 260f))
    }
    return remember { SlotMotion(x, y, rotation, sizeScale, enter) }
}

/**
 * One card in the fan. Hero (index 0) and higher cards share a single composable so that when the
 * lowest card is played, the next card keeps its state and glides into the hero slot.
 */
@Composable
private fun HandCard(
    value: Int,
    index: Int,
    slot: FanSlot,
    layout: FanLayout,
    canPlay: Boolean,
    isFaceDown: Boolean,
    hidden: Boolean,
    hero: HeroDragState,
    heroPhase: State<Float>,
    onPress: () -> Unit,
    onFire: () -> Unit,
    canPlayNow: State<Boolean>,
    scope: CoroutineScope
) {
    val isHero = index == 0
    val motion = rememberSlotMotion(slot, layout, dealIndex = index)
    val thresholdPx = with(LocalDensity.current) { THROW_THRESHOLD_DP.dp.toPx() }
    val heroActive = isHero && (hero.pressed || hero.dragging)
    val heroDragging = isHero && hero.dragging
    val raise = animateFloatAsState(
        targetValue = when {
            !isHero -> 0f
            canPlay -> HERO_RAISE_DP
            else -> 4f
        },
        animationSpec = MindMotion.CardSettle,
        label = "hero_raise"
    )
    val glow = animateFloatAsState(
        targetValue = when {
            !isHero || !canPlay -> 0f
            heroActive -> 1.25f
            else -> 0.75f
        },
        animationSpec = MindMotion.Glow,
        label = "hero_glow"
    )
    var pressed by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val holdJob = remember { arrayOfNulls<Job>(1) }
    val lift = animateFloatAsState(if (!isHero && (pressed || held)) 1f else 0f, MindMotion.Press, label = "card_lift")
    val tilt = remember { Animatable(0f) }
    val currentOnFire by rememberUpdatedState(onFire)
    val currentOnPress by rememberUpdatedState(onPress)
    val cw = layout.cardWidth
    val ch = layout.cardHeight

    Box(
        modifier = Modifier
            .size(cw.dp, ch.dp)
            .zIndex(
                when {
                    heroDragging -> 300f
                    isHero -> 200f
                    pressed || held -> 250f
                    else -> index.toFloat()
                }
            )
            .graphicsLayer {
                val enterT = motion.enter.value
                val l = lift.value
                val dragX = if (isHero) hero.offsetX else 0f
                val dragY = if (isHero) hero.offsetY else 0f
                val progress = (-dragY / thresholdPx).coerceIn(0f, 1f)
                translationX = (motion.x.value - cw / 2f).dp.toPx() + dragX
                translationY = (motion.y.value - ch - raise.value).dp.toPx() + dragY -
                    l * 28.dp.toPx() + (1f - enterT) * 150.dp.toPx()
                rotationZ = motion.rotation.value * (1f - progress) * (1f - 0.6f * l) + tilt.value + (1f - enterT) * 8f
                val s = motion.sizeScale.value * (1f + 0.04f * (glow.value / 1.25f)) * (1f + 0.08f * progress) * (1f + 0.07f * l)
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, 1f)
                alpha = if (hidden) 0f else enterT.coerceIn(0f, 1f)
            }
            .drawBehind {
                val g = glow.value
                if (g > 0.005f) {
                    drawAura(
                        color = Color(0xFFBFF6FF),
                        intensity = g,
                        phase = heroPhase.value,
                        cornerRadiusPx = size.width * MindShapes.CardCornerFraction,
                        spreadPx = 26.dp.toPx(),
                        rings = 0.8f
                    )
                }
            }
            .semantics {
                if (isHero) {
                    role = Role.Button
                    contentDescription = if (isFaceDown) "Your lowest card, face down" else "Your lowest card, $value"
                    if (canPlay) {
                        onClick(label = "Play lowest card") {
                            currentOnFire()
                            true
                        }
                    }
                } else {
                    contentDescription = if (isFaceDown) "Face-down card" else "Card $value"
                }
            }
            .pointerInput(isHero) {
                if (isHero) {
                    detectHeroThrow(
                        hero = hero,
                        rotationDegrees = {
                            val progress = (-hero.offsetY / thresholdPx).coerceIn(0f, 1f)
                            motion.rotation.value * (1f - progress) + tilt.value
                        },
                        scale = { motion.sizeScale.value },
                        thresholdPx = thresholdPx,
                        canPlay = { canPlayNow.value },
                        onPress = { currentOnPress() },
                        onFire = { currentOnFire() },
                        onRejectedTap = {
                            scope.launch {
                                tilt.animateTo(0f, keyframes { durationMillis = 360; 3f at 60; -3f at 150; 2f at 240; 0f at 360 })
                            }
                        },
                        scope = scope
                    )
                } else {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        holdJob[0]?.cancel()
                        pressed = true
                        currentOnPress()
                        if (canPlayNow.value) {
                            // Only the lowest card can be played — a gentle wiggle says "not this one".
                            scope.launch {
                                tilt.animateTo(0f, keyframes { durationMillis = 380; 3.5f at 70; -3f at 170; 1.5f at 270; 0f at 380 })
                            }
                        }
                        val up = waitForUpOrCancellation()
                        pressed = false
                        if (up != null) {
                            held = true
                            holdJob[0] = scope.launch {
                                delay(650)
                                held = false
                            }
                        }
                    }
                }
            }
    ) {
        MindCardView(
            value = value,
            modifier = Modifier.fillMaxSize(),
            faceDown = isFaceDown,
            playable = isHero && canPlay,
            highlighted = isHero && canPlay && heroActive,
            flipDurationMillis = MindMotion.HandFlipMillis,
            flipDelayMillis = (index * 9).coerceAtMost(90),
            backGlow = if (isHero && canPlay) 1.2f else 0.4f,
            elevation = when {
                heroDragging -> 22.dp
                isHero -> 14.dp
                else -> 6.dp
            }
        )
    }
}

/**
 * Hero card gesture: tap to play, or drag upward (following the finger with resistance when
 * play is not allowed) and cross the throw line / fling to play. Pointer deltas arrive in the
 * card's rotated, scaled frame and are mapped back into the fan's frame.
 */
private suspend fun PointerInputScope.detectHeroThrow(
    hero: HeroDragState,
    rotationDegrees: () -> Float,
    scale: () -> Float,
    thresholdPx: Float,
    canPlay: () -> Boolean,
    onPress: () -> Unit,
    onFire: () -> Unit,
    onRejectedTap: () -> Unit,
    scope: CoroutineScope
) {
    val slop = viewConfiguration.touchSlop
    val flingVelocity = FLING_VELOCITY_DP.dp.toPx()
    val flingDistance = FLING_MIN_DISTANCE_DP.dp.toPx()
    val rubber = 64.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        hero.cancelReturn()
        hero.pressed = true
        onPress()
        val tracker = VelocityTracker()
        val startX = hero.offsetX
        val startY = hero.offsetY
        var total = Offset.Zero
        tracker.addPosition(down.uptimeMillis, total)
        var dragging = false
        var fired = false
        var upTime = -1L
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                upTime = change.uptimeMillis
                break
            }
            val local = change.positionChange()
            val rad = rotationDegrees() * (PI.toFloat() / 180f)
            val sc = scale()
            total += Offset(
                (local.x * cos(rad) - local.y * sin(rad)) * sc,
                (local.x * sin(rad) + local.y * cos(rad)) * sc
            )
            tracker.addPosition(change.uptimeMillis, total)
            if (!dragging && total.getDistance() > slop) {
                dragging = true
                hero.dragging = true
            }
            if (dragging) {
                change.consume()
                val playable = canPlay()
                val rawY = startY + total.y
                hero.offsetY = when {
                    rawY >= 0f -> rawY * 0.22f
                    playable -> rawY
                    else -> -rubber * (1f - 1f / (1f + (-rawY) / (rubber * 2f)))
                }
                hero.offsetX = (startX + total.x) * if (playable) 0.45f else 0.25f
                if (playable && rawY <= -thresholdPx) {
                    fired = true
                    break
                }
            }
        }
        hero.pressed = false
        val playable = canPlay()
        when {
            fired -> {
                hero.dragging = false
                onFire()
            }
            dragging -> {
                val velocity = tracker.calculateVelocity()
                hero.dragging = false
                if (playable && velocity.y < -flingVelocity && total.y < -flingDistance) onFire() else hero.springHome(scope)
            }
            upTime > 0L && upTime - down.uptimeMillis <= TAP_MAX_MILLIS -> {
                if (playable) onFire() else onRejectedTap()
            }
            else -> hero.springHome(scope)
        }
    }
}

/** Glowing launch trail from the slot to the dragged card, plus the throw line it must cross. */
@Composable
private fun LaunchTrail(hero: HeroDragState, slot: FanSlot, layout: FanLayout, canPlay: Boolean) {
    Canvas(modifier = Modifier.fillMaxSize().zIndex(150f)) {
        val dy = hero.offsetY
        if (dy > -2f) return@Canvas
        val threshold = THROW_THRESHOLD_DP.dp.toPx()
        val progress = (-dy / threshold).coerceIn(0f, 1f)
        val baseX = slot.centerX.dp.toPx()
        val cardTop = (slot.bottomY - layout.cardHeight - HERO_RAISE_DP).dp.toPx()
        val headX = baseX + hero.offsetX
        val headY = cardTop + dy
        val accent = if (canPlay) MindPalette.AstralCyan else MindPalette.MistMuted

        // Comet trail.
        val width = layout.cardWidth.dp.toPx() * 0.55f
        val trail = Path().apply {
            moveTo(baseX - width * 0.18f, cardTop + layout.cardHeight.dp.toPx() * 0.25f)
            quadraticTo(baseX, cardTop, headX - width / 2f, headY + width * 0.2f)
            lineTo(headX + width / 2f, headY + width * 0.2f)
            quadraticTo(baseX, cardTop, baseX + width * 0.18f, cardTop + layout.cardHeight.dp.toPx() * 0.25f)
            close()
        }
        drawPath(
            path = trail,
            brush = Brush.verticalGradient(
                listOf(accent.copy(alpha = 0.55f * progress + 0.1f), Color.Transparent),
                startY = headY,
                endY = cardTop + layout.cardHeight.dp.toPx() * 0.3f
            )
        )

        if (!canPlay) return@Canvas
        // Throw line: an arc that brightens as the card approaches it.
        val lineY = cardTop - threshold
        val half = layout.cardWidth.dp.toPx() * 0.95f
        val arc = Path().apply {
            moveTo(baseX - half, lineY + 10.dp.toPx())
            quadraticTo(baseX, lineY - 8.dp.toPx(), baseX + half, lineY + 10.dp.toPx())
        }
        val a = 0.2f + 0.8f * progress * progress
        drawPath(arc, accent.copy(alpha = a * 0.35f), style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round))
        drawPath(arc, Color.White.copy(alpha = a), style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
        // Chevrons above the line.
        val chev = 6.dp.toPx()
        for (k in 0..1) {
            val cy = lineY - 14.dp.toPx() - k * 9.dp.toPx()
            val p = Path().apply {
                moveTo(baseX - chev, cy + chev * 0.6f)
                lineTo(baseX, cy)
                lineTo(baseX + chev, cy + chev * 0.6f)
            }
            drawPath(
                p,
                Color.White.copy(alpha = a * (1f - k * 0.45f)),
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/** Floating "PLAY" chevron cue above the hero card. */
@Composable
private fun PlayCue(hero: HeroDragState, slot: FanSlot, layout: FanLayout) {
    val bob = rememberLoopPhase(1600, "play_cue_bob")
    val visible = animateFloatAsState(if (hero.dragging) 0f else 1f, tween(160), label = "play_cue_alpha")
    val measurer = rememberTextMeasurer(cacheSize = 1)
    Canvas(modifier = Modifier.fillMaxSize().zIndex(260f)) {
        val a = visible.value
        if (a <= 0.01f) return@Canvas
        val label = measurer.measure("PLAY", MindTextStyles.OverlineCaps.copy(fontSize = 9.sp, color = Color.White))
        val bobY = sin(bob.value * 2f * PI.toFloat()) * 2.5.dp.toPx()
        val cx = slot.centerX.dp.toPx()
        val top = (slot.bottomY - layout.cardHeight - HERO_RAISE_DP).dp.toPx() - 30.dp.toPx() + bobY
        val chev = 5.dp.toPx()
        val chevron = Path().apply {
            moveTo(cx - chev, top + chev * 0.7f)
            lineTo(cx, top)
            lineTo(cx + chev, top + chev * 0.7f)
        }
        drawCircle(
            brush = Brush.radialGradient(
                listOf(MindPalette.AstralCyan.copy(alpha = 0.35f * a), Color.Transparent),
                center = Offset(cx, top + 10.dp.toPx()),
                radius = 26.dp.toPx()
            ),
            radius = 26.dp.toPx(),
            center = Offset(cx, top + 10.dp.toPx())
        )
        drawPath(
            chevron,
            Color.White.copy(alpha = a),
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawText(
            label,
            topLeft = Offset(cx - label.size.width / 2f, top + chev + 2.dp.toPx()),
            alpha = a
        )
    }
}

@Composable
private fun LaunchGhost(card: LaunchedCard, progress: Animatable<Float, *>) {
    Box(
        modifier = Modifier
            .size(card.cardWidth.dp, (card.cardWidth * 1.5f).dp)
            .zIndex(400f)
            .graphicsLayer {
                val p = progress.value
                translationX = (card.centerX - card.cardWidth / 2f).dp.toPx() + card.offsetX * (1f - p)
                translationY = (card.bottomY - card.cardWidth * 1.5f).dp.toPx() + card.offsetY - p * 240.dp.toPx()
                rotationZ = card.rotation * (1f - p)
                val s = 1.08f + 0.10f * p
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, 1f)
                alpha = (1f - p * p).coerceIn(0f, 1f)
            }
    ) {
        MindCardView(
            value = card.value,
            modifier = Modifier.fillMaxSize(),
            faceDown = card.faceDown,
            highlighted = true,
            elevation = 24.dp
        )
    }
}
