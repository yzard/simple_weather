package weather.sky

import android.animation.ValueAnimator
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun RainSurface(scene: SkyScene, content: @Composable ColumnScope.() -> Unit) {
    FoldingSurface(14.dp, 11.dp, true, null, null, scene.splash, content)
}

@Composable
internal fun CardSplash(
    resource: Int,
    modifier: Modifier,
    fold: State<CardFold>,
    effect: MutableState<RenderEffect?>,
) {
    if (Build.VERSION.SDK_INT < 28) return
    val context = LocalContext.current
    var running by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        running = ValueAnimator.areAnimatorsEnabled()
        onPauseOrDispose { running = false }
    }
    if (!running) return
    key(resource) {
        val animation by
            produceState<AnimatedImageDrawable?>(null, resource) {
                value =
                    withContext(Dispatchers.IO) {
                        try {
                            ImageDecoder.decodeDrawable(
                                ImageDecoder.createSource(context.resources, resource)
                            ) as? AnimatedImageDrawable
                        } catch (error: java.io.IOException) {
                            android.util.Log.w(
                                "WeatherVideo",
                                "Cannot decode splash $resource",
                                error,
                            )
                            null
                        }
                    }
            }
        animation?.let { drawable ->
            Box(modifier.graphicsLayer { alpha = 1f - fold.value.progress }) {
                GlassDrops(resource == R.raw.splash_heavy, Modifier.matchParentSize(), effect)
                Box(Modifier.fillMaxWidth().height(0.dp)) {
                    AndroidView(
                        factory = {
                            ImageView(it).apply {
                                scaleType = ImageView.ScaleType.FIT_XY
                                setImageDrawable(drawable)
                                drawable.start()
                            }
                        },
                        // Place row 182 of the 202 px spray on the card rim.
                        modifier =
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 18.dp)
                                .offset(y = (-14.4).dp)
                                .requiredHeight(36.dp),
                        onReset = null,
                        onRelease = {
                            drawable.stop()
                            it.setImageDrawable(null)
                        },
                    )
                }
            }
        }
    }
}
