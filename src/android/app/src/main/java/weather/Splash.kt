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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun CardSplash(scene: SkyScene) {
    val resource = scene.splash ?: return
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
            // The impact line is 182 px down the 428 px animation. Keep that line
            // on the card rim while the trails run over the glass without taking layout space.
            Box(Modifier.fillMaxWidth().height(0.dp).zIndex(1f)) {
                AndroidView(
                    factory = {
                        ImageView(it).apply {
                            scaleType = ImageView.ScaleType.FIT_XY
                            setImageDrawable(drawable)
                            drawable.start()
                        }
                    },
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .offset(y = 6.dp)
                            .requiredHeight(76.dp),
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
