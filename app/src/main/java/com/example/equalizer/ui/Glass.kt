package com.example.equalizer.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The optional "Liquid Glass" look: translucent panels with a bright rim and a light that follows
 * the finger, and a floating bar that bends whatever scrolls beneath it like a lens. The idea comes
 * from https://github.com/rdev/liquid-glass-react; this is an own implementation for Android.
 */
class GlassStyle(scheme: ColorScheme, val dark: Boolean) {
    /** Filled controls. The pale Material colors for dark themes would hide the white knobs. */
    val accent = if (dark) vivid(scheme.primary) else scheme.primary
    val onAccent = if (accent.luminance() > 0.45f) Color(0xFF14161C) else Color.White

    /** One quiet color behind everything. */
    val base = lerp(if (dark) Color(0xFF08090C) else Color(0xFFEDEEF3), accent, if (dark) 0.04f else 0.03f)
    val panelTop = Color.White.copy(alpha = if (dark) 0.115f else 0.82f)
    val panelBottom = Color.White.copy(alpha = if (dark) 0.065f else 0.62f)
    val control = if (dark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.055f)
    val selected = if (dark) Color.White.copy(alpha = 0.2f) else Color.White
    val track = if (dark) Color.White.copy(alpha = 0.17f) else Color.Black.copy(alpha = 0.13f)

    /** Dialogs and menus have windows of their own with nothing to shine through. */
    val popup = lerp(base, Color.White, if (dark) 0.1f else 0.75f)

    /** Light from the upper left, reflected at the lower right. */
    val rim = Brush.linearGradient(
        if (dark) {
            listOf(
                Color.White.copy(alpha = 0.5f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.28f),
            )
        } else {
            listOf(
                Color.White,
                Color.Black.copy(alpha = 0.05f),
                Color.Black.copy(alpha = 0.08f),
                Color.White,
            )
        },
    )

    private fun vivid(color: Color): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        hsv[1] = hsv[1].coerceIn(0.52f, 0.75f)
        hsv[2] = 1f
        return Color(android.graphics.Color.HSVToColor(hsv))
    }
}

/** Null unless the glass look is on. */
val LocalGlass = staticCompositionLocalOf<GlassStyle?> { null }

/** The bending needs runtime shaders; older versions show a plain bar. */
val supportsGlassRefraction get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Background of a whole screen. */
@Composable
internal fun Modifier.screenBackground(): Modifier =
    background(LocalGlass.current?.base ?: MaterialTheme.colorScheme.background)

/** A panel: glass when that look is on, a plain Material surface otherwise. */
@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val glass = LocalGlass.current
    if (glass == null) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = modifier,
            content = content,
        )
    } else {
        Box(modifier.glassPanel(glass, RoundedCornerShape(26.dp)), propagateMinConstraints = true) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                content = content,
            )
        }
    }
}

private class TouchLight {
    var position by mutableStateOf(Offset.Zero)
    val strength = Animatable(0f)
}

private const val ELASTICITY = 0.012f

@Composable
private fun Modifier.glassPanel(glass: GlassStyle, shape: Shape): Modifier {
    val scope = rememberCoroutineScope()
    val touch = remember { TouchLight() }
    return this
        .pointerInput(touch) {
            // Only watches; buttons and sliders inside still get every event.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touch.position = down.position
                scope.launch { touch.strength.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.firstOrNull { it.id == down.id }?.let { touch.position = it.position }
                } while (event.changes.any { it.pressed })
                scope.launch {
                    touch.strength.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
                }
            }
        }
        .graphicsLayer {
            // Gives way to the finger a little, like a drop.
            val pull = touch.strength.value * ELASTICITY
            translationX = (touch.position.x - size.width / 2f) * pull
            translationY = (touch.position.y - size.height / 2f).coerceIn(-size.width, size.width) * pull
        }
        .clip(shape)
        .drawWithCache {
            val fill = Brush.verticalGradient(listOf(glass.panelTop, glass.panelBottom))
            val reach = 130.dp.toPx()
            onDrawBehind {
                drawRect(fill)
                val light = touch.strength.value.coerceIn(0f, 1f) * if (glass.dark) 0.14f else 0.5f
                if (light > 0f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = light), Color.Transparent),
                            center = touch.position,
                            radius = reach,
                        ),
                        radius = reach,
                        center = touch.position,
                    )
                }
            }
        }
        .border(1.dp, glass.rim, shape)
}

/** What scrolls beneath a [glassLens], recorded while it is drawn. */
internal class LensSource(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberLensSource(): LensSource {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LensSource(layer) }
}

internal fun Modifier.lensSource(source: LensSource) = this
    .onGloballyPositioned { source.origin = it.positionInRoot() }
    .drawWithContent {
        source.layer.record { this@drawWithContent.drawContent() }
        drawLayer(source.layer)
    }

/**
 * A floating bar that shows [source] bent and softly blurred. [onDraw] must read every state that
 * moves the source, as a change inside the recording alone does not redraw the bar.
 */
@Composable
internal fun Modifier.glassLens(
    glass: GlassStyle,
    source: LensSource,
    radius: Dp,
    onDraw: () -> Unit,
): Modifier {
    val shape = RoundedCornerShape(radius)
    val floating = shadow(if (glass.dark) 10.dp else 6.dp, shape, clip = false)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return floating
            .background(glass.popup, shape)
            .border(1.dp, glass.rim, shape)
    }
    return floating
        .clip(shape)
        .lens(glass, source, radius, onDraw)
        .border(1.dp, glass.rim, shape)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Modifier.lens(
    glass: GlassStyle,
    source: LensSource,
    radius: Dp,
    onDraw: () -> Unit,
): Modifier {
    val lens = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithCache {
            val shader = RuntimeShader(LENS)
            shader.setFloatUniform("uSize", size.width, size.height)
            shader.setFloatUniform("uRadius", minOf(radius.toPx(), size.minDimension / 2f))
            shader.setFloatUniform("uDensity", density)
            val tint = if (glass.dark) lerp(glass.base, Color.White, 0.12f) else Color.White
            shader.setColorUniform("uTint", tint.copy(alpha = if (glass.dark) 0.5f else 0.55f).toArgb())
            val blur = 2.5.dp.toPx()
            lens.renderEffect = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"),
                RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP),
            ).asComposeRenderEffect()
            onDrawBehind {
                onDraw()
                val offset = source.origin - origin
                lens.record {
                    drawRect(glass.base)
                    translate(offset.x, offset.y) { drawLayer(source.layer) }
                }
                drawLayer(lens)
            }
        }
}

/** Bends the light the more, the closer it is to the rim, and each color a little differently. */
private const val LENS = """
uniform shader content;
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
layout(color) uniform half4 uTint;

half4 main(float2 position) {
    float2 p = position - uSize * 0.5;
    float2 q = abs(p) - uSize * 0.5 + uRadius;
    float d = min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - uRadius;
    float2 n;
    if (q.x > 0.0 && q.y > 0.0) n = normalize(q);
    else if (q.x > q.y) n = float2(1.0, 0.0);
    else n = float2(0.0, 1.0);
    n *= float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);

    float t = clamp(1.0 + d / (18.0 * uDensity), 0.0, 1.0);
    float bend = 1.0 - sqrt(max(1.0 - t * t, 0.0));
    float2 shift = -n * bend * 30.0 * uDensity;
    half3 c = half3(
        content.eval(position + shift).r,
        content.eval(position + shift * 1.12).g,
        content.eval(position + shift * 1.24).b);
    c = mix(c, uTint.rgb, uTint.a * half(1.0 - 0.5 * t * t));
    c += half(0.05 * t * t * t);
    return half4(clamp(c, 0.0, 1.0), 1.0);
}
"""
