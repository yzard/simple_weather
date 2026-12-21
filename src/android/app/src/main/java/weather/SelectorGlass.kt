package weather.sky

import android.graphics.RuntimeShader
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

// Only the selector's own pixels enter this lens. Coordinates are in screen pixels.
internal fun interface SelectorGlass {
    fun render(x: Float, y: Float, radius: Float, stretch: Float): RenderEffect
}

@RequiresApi(33)
internal fun createSelectorGlass(): SelectorGlass? =
    try {
        val shader = RuntimeShader(SELECTOR_SHADER)
        SelectorGlass { x, y, radius, stretch ->
            shader.setFloatUniform("lens", x, y, radius, stretch)
            android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
                .asComposeRenderEffect()
        }
    } catch (error: IllegalArgumentException) {
        Log.w("SelectorGlass", "Using the animated highlight without refraction", error)
        null
    }

private const val SELECTOR_SHADER = """
uniform shader content;
uniform float4 lens;

half4 main(float2 p) {
    float amount = min(1.0, lens.w * 2.8);
    float2 q = (p - lens.xy) / lens.z;
    float2 axis = float2(1.34 * (1.0 + lens.w), 1.0 + 0.38 * lens.w);
    float2 local = q / axis;
    float distanceToCenter = length(local);
    if (distanceToCenter > 1.04) return content.eval(p);
    float inside = 1.0 - smoothstep(0.86, 1.02, distanceToCenter);
    float rim = smoothstep(0.74, 0.98, distanceToCenter)
              * (1.0 - smoothstep(0.98, 1.04, distanceToCenter));
    float bend = (0.09 + 0.19 * distanceToCenter * distanceToCenter) * inside;
    half4 color = content.eval(p - q * lens.z * bend * amount);
    float light = clamp(0.46 - 0.38 * local.y - 0.22 * local.x, 0.0, 1.0);
    half4 edge = half4(half3(light), 1.0);
    return mix(color, edge, half(0.38 * rim * amount));
}
"""
