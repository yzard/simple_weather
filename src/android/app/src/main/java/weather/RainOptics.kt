package weather.sky

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import kotlin.math.ceil
import kotlin.math.sqrt

internal fun interface RainOptics {
    fun render(): RenderEffect
}

@RequiresApi(33)
internal fun createRainOptics(rain: RainPhysics, unit: Float): RainOptics? =
    try {
        GlassShader(rain, unit)
    } catch (error: IllegalArgumentException) {
        Log.w("WeatherVideo", "Cannot initialize glass shader, using bitmap drops", error)
        null
    }

// The red channel encodes water height, green encodes the receding wet film.
// Supply raw values, bypassing color-space conversions on wide-gamut screens.
@RequiresApi(33)
private class GlassShader(private val rain: RainPhysics, unit: Float) : RainOptics {
    private val resolution = minOf(.8f, 1280f / rain.width, 960f / rain.height)
    private val field = Bitmap.createBitmap(
        ceil(rain.width * resolution).toInt(),
        ceil(rain.height * resolution).toInt(),
        Bitmap.Config.ARGB_8888,
    )
    private val canvas = Canvas(field).apply { scale(resolution, resolution) }
    private val surface = BitmapShader(field, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
    private val shader = RuntimeShader(RAIN_SHADER).apply {
        setFloatUniform("fieldScale", resolution / unit)
        setFloatUniform("pixelSize", unit)
        setFloatUniform("spacing", 1f / resolution)
    }
    private val cap = gradient(Color.RED, 0xffc00000.toInt())
    private val film = gradient(Color.GREEN, 0xff008000.toInt())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }

    private fun gradient(center: Int, middle: Int) =
        RadialGradient(0f, 0f, 1f, intArrayOf(center, middle, Color.BLACK),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)

    override fun render(): RenderEffect {
        field.eraseColor(Color.BLACK)
        rain.drawWater(
            bead = { x, y, radius, slope, stretch ->
                paint.shader = cap
                paint.alpha = (radius * 9).toInt().coerceIn(0, 255)
                canvas.save()
                canvas.translate(x, y)
                canvas.skew(slope, 0f)
                canvas.scale(radius / sqrt(1 + stretch * .56f), radius * (1 + stretch))
                canvas.drawCircle(0f, 0f, 1f, paint)
                canvas.restore()
            },
            trail = { x, y, radius, amount ->
                paint.shader = film
                paint.alpha = (amount * 74).toInt()
                canvas.save()
                canvas.translate(x, y)
                canvas.scale(radius, radius)
                canvas.drawCircle(0f, 0f, 1f, paint)
                canvas.restore()
            },
        )
        shader.setInputBuffer("water", surface)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "card")
            .asComposeRenderEffect()
    }
}

// Differentiate the height field to get the local surface normal. Refract the
// actual card layer and keep the original glyphs legible on bright text.
private const val RAIN_SHADER = """
uniform shader card;
uniform shader water;
uniform float fieldScale;
uniform float pixelSize;
uniform float spacing;

half4 main(float2 p) {
    float4 original = card.eval(p);
    float2 uv = p * fieldScale;
    float2 wet = water.eval(uv).rg;
    if (wet.r + wet.g < 0.002 || original.a < 0.01) return original;

    float2 dx = float2(1.0, 0.0);
    float2 dy = float2(0.0, 1.0);
    float2 slope = float2(
        water.eval(uv-dx).r - water.eval(uv+dx).r,
        water.eval(uv-dy).r - water.eval(uv+dy).r
    ) * (9.2 / spacing);
    float3 normal = normalize(float3(slope, 1.0));
    float height = wet.r * 18.4;
    float mask = smoothstep(0.0, 1.65, height);
    float2 shift = normal.xy * (height * 1.85 + 4.0) * pixelSize;
    float4 bent = card.eval(p - shift);
    float text = smoothstep(0.40, 0.86, original.r);
    float4 result = mix(original, bent, mask * (0.32 - text * 0.24));
    float rim = exp(-dot(float2(slope.x * 1.7, (slope.y - .79) * 6.0),
                         float2(slope.x * 1.7, (slope.y - .79) * 6.0)));
    float light = .13 * clamp(slope.y + .18, 0.0, 1.0) + .19 * rim;
    float shadow = .24 * clamp(.29 - slope.y, 0.0, 1.0) + .06 * (1.0 - normal.z);
    float strength = mask * (.72 - .55 * text);
    result = mix(result, float4(.01,.022,.047,1.0), shadow * strength);
    float gloss = light * strength + wet.g * .043 * (1.0 - mask);
    return mix(result, float4(.87,.94,1.0,1.0), gloss);
}
"""
