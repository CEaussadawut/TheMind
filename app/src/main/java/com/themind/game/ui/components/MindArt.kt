package com.themind.game.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Process-wide cache for the six bespoke artworks.
 *
 * `painterResource` decodes a fresh bitmap per call site, which for a 12-card hand would mean a
 * dozen 4 MB decodes. Here every artwork is decoded exactly once, mip-mapped so it stays crisp
 * when scaled down to HUD thumbnails, and shared by every card on screen.
 */
internal object MindArt {
    private val cache = HashMap<Int, ImageBitmap>()

    fun get(context: Context, @DrawableRes id: Int): ImageBitmap = cache.getOrPut(id) {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val bitmap = BitmapFactory.decodeResource(context.resources, id, options)
            ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        bitmap.setHasMipMap(true)
        bitmap.prepareToDraw()
        bitmap.asImageBitmap()
    }
}

@Composable
internal fun rememberArt(@DrawableRes id: Int): ImageBitmap {
    val context = LocalContext.current.applicationContext
    return remember(id) { MindArt.get(context, id) }
}

/** Draws [image] scaled to cover [dstSize] (like ContentScale.Crop), anchored at [focus]. */
internal fun DrawScope.drawArtCover(
    image: ImageBitmap,
    topLeft: Offset = Offset.Zero,
    dstSize: Size = size,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null,
    zoom: Float = 1f,
    focus: Offset = Offset(0.5f, 0.5f),
    blendMode: BlendMode = DrawScope.DefaultBlendMode
) {
    if (dstSize.width < 1f || dstSize.height < 1f) return
    val iw = image.width.toFloat()
    val ih = image.height.toFloat()
    val scale = max(dstSize.width / iw, dstSize.height / ih) * zoom.coerceAtLeast(1f)
    val sw = (dstSize.width / scale).coerceIn(1f, iw)
    val sh = (dstSize.height / scale).coerceIn(1f, ih)
    val sx = ((iw - sw) * focus.x).coerceIn(0f, iw - sw)
    val sy = ((ih - sh) * focus.y).coerceIn(0f, ih - sh)
    drawArtRegion(image, Rect(sx, sy, sx + sw, sy + sh), topLeft, dstSize, alpha, colorFilter, blendMode)
}

/** Draws the [src] pixel rect of [image] into the destination rect. */
internal fun DrawScope.drawArtRegion(
    image: ImageBitmap,
    src: Rect,
    topLeft: Offset,
    dstSize: Size,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null,
    blendMode: BlendMode = DrawScope.DefaultBlendMode
) {
    val sx = src.left.roundToInt().coerceIn(0, image.width - 1)
    val sy = src.top.roundToInt().coerceIn(0, image.height - 1)
    val sw = src.width.roundToInt().coerceIn(1, image.width - sx)
    val sh = src.height.roundToInt().coerceIn(1, image.height - sy)
    drawImage(
        image = image,
        srcOffset = IntOffset(sx, sy),
        srcSize = IntSize(sw, sh),
        dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
        dstSize = IntSize(dstSize.width.roundToInt().coerceAtLeast(1), dstSize.height.roundToInt().coerceAtLeast(1)),
        alpha = alpha.coerceIn(0f, 1f),
        colorFilter = colorFilter,
        blendMode = blendMode,
        filterQuality = FilterQuality.High
    )
}

/** Cached saturation filters (quantised so animating desaturation doesn't allocate every frame). */
internal object MindFilters {
    private val saturationCache = HashMap<Int, ColorFilter>()

    fun saturation(amount: Float, dim: Float = 1f): ColorFilter? {
        val s = (amount.coerceIn(0f, 1f) * 40f).roundToInt()
        val d = (dim.coerceIn(0f, 1f) * 40f).roundToInt()
        if (s == 40 && d == 40) return null
        val key = s * 100 + d
        return saturationCache.getOrPut(key) {
            val matrix = ColorMatrix().apply { setToSaturation(s / 40f) }
            val k = d / 40f
            if (k < 1f) {
                val values = matrix.values
                for (row in 0 until 3) for (col in 0 until 3) values[row * 5 + col] *= k
            }
            ColorFilter.colorMatrix(matrix)
        }
    }
}

/** Adds an n-pointed "astral" star (the tiny diamond pip used on cards and badges). */
internal fun Path.addAstralStar(
    center: Offset,
    outerRadius: Float,
    innerRadius: Float,
    points: Int = 4,
    rotationRadians: Float = 0f
) {
    val steps = points * 2
    for (i in 0 until steps) {
        val r = if (i % 2 == 0) outerRadius else innerRadius
        val a = rotationRadians - (PI / 2).toFloat() + i * (PI.toFloat() * 2f / steps)
        val x = center.x + cos(a) * r
        val y = center.y + sin(a) * r
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Deterministic pseudo-random in [0, 1) for stable procedural geometry (cracks, sparks). */
internal fun hash01(seed: Int): Float {
    var x = seed * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    x = x xor (x ushr 16)
    return (x and 0x00FFFFFF) / 16777216f
}

/** Builds a jagged glass crack from [start] towards [end] with a couple of short branches. */
internal fun buildCrackPath(start: Offset, end: Offset, jitter: Float, seed: Int, segments: Int = 7): Path {
    val path = Path()
    path.moveTo(start.x, start.y)
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len
    var branchCount = 0
    for (i in 1..segments) {
        val t = i / segments.toFloat()
        val off = if (i == segments) 0f else (hash01(seed * 31 + i) - 0.5f) * 2f * jitter
        val px = start.x + dx * t + nx * off
        val py = start.y + dy * t + ny * off
        path.lineTo(px, py)
        if (branchCount < 2 && i in 2 until segments && hash01(seed * 17 + i) > 0.55f) {
            branchCount++
            val side = if (hash01(seed * 7 + i) > 0.5f) 1f else -1f
            val bl = len * (0.10f + 0.10f * hash01(seed * 13 + i))
            val bx = px + (dx / len * 0.55f + nx * side * 0.85f) * bl
            val by = py + (dy / len * 0.55f + ny * side * 0.85f) * bl
            path.lineTo(bx, by)
            path.moveTo(px, py)
        }
    }
    return path
}

internal fun fract(x: Float): Float = x - floor(x)

internal fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t
