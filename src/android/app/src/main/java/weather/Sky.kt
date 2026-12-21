package weather.sky

import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

fun palette(code: Int, day: Boolean) =
    when {
        code in 95..99 && !day ->
            intArrayOf(0xff090e22.toInt(), 0xff202745.toInt(), 0xff414e70.toInt())
        code in 95..99 -> intArrayOf(0xff212a40.toInt(), 0xff465577.toInt(), 0xff8192a7.toInt())
        !day && code in 1..3 ->
            intArrayOf(0xff11132c.toInt(), 0xff222747.toInt(), 0xff354b6c.toInt())
        !day && code >= 3 -> intArrayOf(0xff101827.toInt(), 0xff374861.toInt(), 0xff596881.toInt())
        !day -> intArrayOf(0xff06112e.toInt(), 0xff173e72.toInt(), 0xff486aa4.toInt())
        code >= 3 -> intArrayOf(0xff455971.toInt(), 0xff8197aa.toInt(), 0xffb7c8d4.toInt())
        else -> intArrayOf(0xff1264ad.toInt(), 0xff439ce1.toInt(), 0xff9ed6fa.toInt())
    }

fun Canvas.sky(code: Int, day: Boolean, w: Float, h: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val random = Random(18)
    paint.shader = LinearGradient(0f, 0f, 0f, h, palette(code, day), null, Shader.TileMode.CLAMP)
    drawRect(0f, 0f, w, h, paint)
    paint.shader = null
    if (!day && code <= 3)
        repeat(135) {
            paint.color = Color.argb(random.nextInt(65, 210), 255, 255, 255)
            drawCircle(
                w * random.nextFloat(),
                h * random.nextFloat() * .68f,
                w * (.0006f + random.nextFloat() * .0016f),
                paint,
            )
        }
    if (code < 3 && day) {
        paint.shader =
            RadialGradient(
                w * .18f,
                h * .12f,
                w * .43f,
                intArrayOf(0xfffffff7.toInt(), 0xaffffce1.toInt(), 0x38ffffee, 0x00ffffff),
                floatArrayOf(0f, .09f, .27f, 1f),
                Shader.TileMode.CLAMP,
            )
        drawRect(0f, 0f, w, h, paint)
    }
    if (code > 0)
        repeat(if (code < 3) 5 else 10) { index ->
            val x = if (index % 2 == 0) w * .93f else w * .09f
            val y = h * (.07f + random.nextFloat() * .84f)
            repeat(28) {
                val cx = x + w * (random.nextFloat() - .5f) * .72f
                val cy = y + h * (random.nextFloat() - .5f) * .12f
                val r = w * (.06f + random.nextFloat() * .21f)
                val color = if (!day) 0x0eacc4dc else if (code >= 3) 0x1affffff else 0x34ffffff
                paint.shader = RadialGradient(cx, cy, r, color, 0x00ffffff, Shader.TileMode.CLAMP)
                drawCircle(cx, cy, r, paint)
            }
        }
}

internal fun snowSymbol(code: Int) = code in 71..77 || code in 85..86

internal enum class WinterIcon { Flake, HeavySnow, Mixed }

internal fun winterIcon(code: Int): WinterIcon? =
    when (code) {
        71, 73, 85 -> WinterIcon.Flake
        75, 86 -> WinterIcon.HeavySnow
        66, 67, 77 -> WinterIcon.Mixed
        else -> null
    }

private fun Canvas.snowCrystal(x: Float, y: Float, paint: Paint) {
    save()
    translate(x, y)
    paint.strokeWidth = 1.16f
    repeat(3) {
        drawLine(0f, -2.4f, 0f, 2.4f, paint)
        rotate(60f)
    }
    restore()
}

private fun Canvas.snowflake(paint: Paint) {
    paint.color = Color.WHITE
    paint.strokeWidth = 1.95f
    repeat(6) {
        drawLine(20f, 20f, 20f, 5.4f, paint)
        drawLine(20f, 11.6f, 15.6f, 8.4f, paint)
        drawLine(20f, 11.6f, 24.4f, 8.4f, paint)
        rotate(60f, 20f, 20f)
    }
}

private fun Canvas.drawSparkle(x: Float, y: Float, radius: Float, paint: Paint) {
    val star = Path()
    star.moveTo(x, y - radius)
    star.quadTo(x, y, x + radius, y)
    star.quadTo(x, y, x, y + radius)
    star.quadTo(x, y, x - radius, y)
    star.quadTo(x, y, x, y - radius)
    drawPath(star, paint)
}

fun Canvas.symbol(code: Int, day: Boolean, x: Float, y: Float, size: Float) {
    save()
    translate(x - size / 2, y - size / 2)
    scale(size / 40, size / 40)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    val winter = winterIcon(code)
    if (winter == WinterIcon.Flake) {
        snowflake(p)
        restore()
        return
    }
    if (code <= 2) {
        save()
        if (code != 0) {
            translate(14f, -1f)
            scale(.69f, .69f)
        }
        p.color = 0xffffd143.toInt()
        if (day) {
            drawCircle(20f, 20f, 10f, p)
            p.strokeWidth = 2.8f
            repeat(8) {
                drawLine(20f, 6f, 20f, 2f, p)
                rotate(45f, 20f, 20f)
            }
        } else {
            p.color = Color.WHITE
            val moon = Path().apply { addCircle(17.5f, 22.5f, 14f, Path.Direction.CW) }
            moon.op(
                Path().apply { addCircle(25f, 15f, 12.7f, Path.Direction.CW) },
                Path.Op.DIFFERENCE,
            )
            drawPath(moon, p)
            if (code == 0) {
                drawSparkle(23f, 7.5f, 4.3f, p)
                drawSparkle(33f, 14f, 5.4f, p)
            }
        }
        restore()
    }
    if (code > 0) {
        if (code >= 45) translate(0f, if (winter == null) -6f else -9f)
        p.color = Color.WHITE
        drawCircle(10f, 25f, 7.5f, p)
        drawCircle(18f, 20f, 10.5f, p)
        drawCircle(29f, 24f, 8.5f, p)
        drawRect(10f, 23f, 29f, 32.5f, p)
        p.strokeWidth = 3f
        when {
            code >= 95 -> {
                p.color = 0xffffd143.toInt()
                drawPath(
                    Path().apply {
                        moveTo(20f, 29f)
                        lineTo(14f, 39f)
                        lineTo(20f, 39f)
                        lineTo(18f, 46f)
                        lineTo(27f, 34f)
                        lineTo(22f, 34f)
                        lineTo(25f, 29f)
                        close()
                    },
                    p,
                )
            }
            winter == WinterIcon.HeavySnow -> {
                repeat(6) { index ->
                    val x = 13f + (index % 3) * 9f - (index / 3) * 3f
                    val y = 36.5f + (index / 3) * 6.6f
                    snowCrystal(x, y, p)
                }
            }
            winter == WinterIcon.Mixed -> {
                repeat(3) { index ->
                    val x = 12f + 8f * index
                    p.color = 0xff62d9ff.toInt()
                    p.strokeWidth = 2.4f
                    drawLine(x + 2f, 35.6f, x + 1f, 38f, p)
                    p.color = Color.WHITE
                    snowCrystal(x - 1f, 43f, p)
                }
            }
            code >= 51 -> {
                p.color = 0xff62d9ff.toInt()
                repeat(3) { drawLine(13f + 8 * it, 36f, 10f + 8 * it, 42f, p) }
            }
            code >= 45 -> repeat(2) { drawLine(7f, 37f + 5 * it, 33f, 37f + 5 * it, p) }
        }
    }
    restore()
}
