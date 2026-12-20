package com.example.equalizer.ui

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Changes the look of the whole app in a wave: a picture of the old look lies on top, and a ring
 * of glass grows from the touched switch and wipes it away.
 */
internal class DesignTransition(private val scope: CoroutineScope, private val layer: GraphicsLayer) {
    private var capturing by mutableStateOf(false)
    private var old by mutableStateOf<ImageBitmap?>(null)
    private var origin = Offset.Zero
    private val progress = Animatable(0f)
    private val shader by lazy { if (supportsGlassRefraction) RuntimeShader(WAVE) else null }

    /** Runs [change], which switches the look, and reveals the result from [from]. */
    fun run(from: Offset, change: () -> Unit) {
        if (capturing || old != null) {
            change()
            return
        }
        scope.launch {
            origin = from
            try {
                val picture = takePicture()
                progress.snapTo(0f)
                old = picture
                change()
                if (picture == null) return@launch
                // Building the new look takes a moment, which must not be cut from the animation.
                repeat(2) { withFrameNanos {} }
                progress.animateTo(1f, tween(DURATION_MS, easing = CubicBezierEasing(0.4f, 0f, 0.3f, 1f)))
            } finally {
                old = null
            }
        }
    }

    private suspend fun takePicture(): ImageBitmap? = try {
        capturing = true
        // The second frame begins after the first one, with the recording, is drawn.
        repeat(2) { withFrameNanos {} }
        layer.toImageBitmap()
    } catch (e: IllegalArgumentException) {
        Log.w("DesignTransition", "No picture of the screen", e)
        null
    } finally {
        capturing = false
    }

    fun Modifier.host() = drawWithContent {
        if (capturing) {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        } else {
            drawContent()
        }
        old?.let { drawOld(it) }
    }

    private fun DrawScope.drawOld(picture: ImageBitmap) {
        val band = 110.dp.toPx()
        val reach = hypot(maxOf(origin.x, size.width - origin.x), maxOf(origin.y, size.height - origin.y))
        val front = progress.value * reach
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader?.let { drawWave(it, picture, front, band) }
        } else {
            val circle = Path().apply { addOval(Rect(origin, front)) }
            clipPath(circle, ClipOp.Difference) { drawImage(picture) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun DrawScope.drawWave(shader: RuntimeShader, picture: ImageBitmap, front: Float, band: Float) {
        shader.setInputShader(
            "uOld",
            BitmapShader(picture.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP),
        )
        shader.setFloatUniform("uOrigin", origin.x, origin.y)
        shader.setFloatUniform("uFront", front)
        shader.setFloatUniform("uBand", band)
        drawRect(ShaderBrush(shader))
    }

    private companion object {
        const val DURATION_MS = 850

        const val WAVE = """
uniform shader uOld;
uniform float2 uOrigin;
uniform float uFront;
uniform float uBand;

half4 main(float2 position) {
    float2 v = position - uOrigin;
    float r = length(v);
    float d = r - uFront;
    if (d <= 0.0) {
        // The new look, with a faint shine behind the ring.
        float shine = 0.16 * exp(d / (uBand * 0.18)) * smoothstep(0.0, uBand, uFront);
        return half4(half(shine));
    }
    float t = clamp(1.0 - d / uBand, 0.0, 1.0);
    float2 shift = -v / max(r, 1.0) * t * t * uBand * 0.55;
    half3 c = half3(
        uOld.eval(position + shift).r,
        uOld.eval(position + shift * 1.12).g,
        uOld.eval(position + shift * 1.24).b);
    c += half(0.28 * pow(t, 10.0) * smoothstep(0.0, uBand, uFront));
    return half4(clamp(c, 0.0, 1.0), 1.0);
}
"""
    }
}

internal val LocalDesignTransition = staticCompositionLocalOf<DesignTransition?> { null }

/** Goes around the theme, so that it can show two looks at once. */
@Composable
internal fun DesignTransitionHost(content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val transition = remember(layer) { DesignTransition(scope, layer) }
    CompositionLocalProvider(LocalDesignTransition provides transition) {
        Box(with(transition) { Modifier.fillMaxSize().host() }) { content() }
    }
}
