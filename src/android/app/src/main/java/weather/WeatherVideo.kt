package weather.sky

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

internal fun skyScale(
    width: Int,
    height: Int,
    videoWidth: Int,
    videoHeight: Int,
): Pair<Float, Float> {
    val ratio = videoWidth.toFloat() * height / videoHeight / width
    return max(1f, ratio) to max(1f, 1f / ratio)
}

private fun skyAnchor(resource: Int) =
    when (resource) {
        R.raw.sky_dawn,
        R.raw.sky_dusk -> .54f
        else -> .20f
    }

internal data class SkyBounds(val width: Int, val height: Int, val left: Int, val top: Int)

// The bundled loops are all portrait UHD. Size the display surface, not the decoder buffer.
internal fun skyBounds(width: Int, height: Int, resource: Int, sunny: Boolean): SkyBounds {
    if (width == 0 || height == 0) return SkyBounds(width, height, 0, 0)
    val (scaleX, scaleY) = skyScale(width, height, 2160, 3840)
    val zoom = if (sunny) 1.09f else 1f
    return SkyBounds(
        (width * scaleX * zoom).roundToInt(),
        (height * scaleY * zoom).roundToInt(),
        (width * ((1f - scaleX) * .5f * zoom + (1f - zoom) * .86f)).roundToInt(),
        (height * ((1f - scaleY) * skyAnchor(resource) * zoom + (1f - zoom))).roundToInt(),
    )
}

@Composable
internal fun SkyVideo(clip: Int, sunny: Boolean, onOpaque: (Boolean) -> Unit) {
    // Android 14 supports fractional alpha on a below-window SurfaceView. Older
    // versions need TextureView to preserve the fade between weather scenes.
    if (Build.VERSION.SDK_INT >= 34) {
        AndroidView(
            factory = { SkySurface(it, clip, onOpaque) },
            modifier =
                Modifier.fillMaxSize().layout { measurable, constraints ->
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val bounds = skyBounds(width, height, clip, sunny)
                    val video = measurable.measure(Constraints.fixed(bounds.width, bounds.height))
                    layout(width, height) { video.place(bounds.left, bounds.top) }
                },
            onRelease = { it.release() },
            onReset = null,
        )
    } else {
        AndroidView(
            factory = { WeatherVideo(it, clip) },
            modifier =
                if (sunny)
                    Modifier.fillMaxSize().graphicsLayer {
                        transformOrigin = TransformOrigin(.86f, 1f)
                        scaleX = 1.09f
                        scaleY = scaleX
                    }
                else Modifier.fillMaxSize(),
            onRelease = { it.release() },
            onReset = null,
        )
    }
}

private class SkyPlayer(
    private val view: View,
    private val resource: Int,
    private val onOpaque: (Boolean) -> Unit,
) {
    private var player: MediaPlayer? = null

    fun start(surface: Surface, onSize: (Int, Int) -> Unit) {
        release()
        val video = MediaPlayer()
        player = video
        try {
            view.resources.openRawResourceFd(resource).use {
                video.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            video.setSurface(surface)
            video.isLooping = true
            video.setVolume(0f, 0f)
            video.setOnErrorListener { item, what, extra ->
                Log.w("WeatherVideo", "Video playback failed for $resource, $what/$extra")
                if (player === item) release()
                true
            }
            video.setOnInfoListener { item, what, _ ->
                if (player === item && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    view.animate().alpha(1f).setDuration(350).withEndAction {
                        if (player === item) onOpaque(true)
                    }.start()
                }
                false
            }
            video.setOnPreparedListener { item ->
                if (player === item) {
                    onSize(item.videoWidth, item.videoHeight)
                    item.start()
                }
            }
            video.prepareAsync()
        } catch (error: IOException) {
            Log.w("WeatherVideo", "Could not load $resource", error)
            release()
        }
    }

    fun release() {
        view.animate().cancel()
        onOpaque(false)
        view.alpha = 0f
        player?.release()
        player = null
    }
}

private class SkySurface(context: Context, resource: Int, onOpaque: (Boolean) -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {
    private val video = SkyPlayer(this, resource, onOpaque)

    init {
        alpha = 0f
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        video.start(holder.surface) { _, _ -> }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) = video.release()

    fun release() {
        holder.removeCallback(this)
        video.release()
    }
}

private class WeatherVideo(context: Context, private val resource: Int) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private val video = SkyPlayer(this, resource) { }
    private var frameWidth = 0
    private var frameHeight = 0

    init {
        alpha = 0f
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val surface = Surface(texture)
        try {
            video.start(surface) { w, h ->
                frameWidth = w
                frameHeight = h
                resize()
            }
        } finally {
            surface.release()
        }
    }

    private fun resize() {
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return
        val (sx, sy) = skyScale(width, height, frameWidth, frameHeight)
        setTransform(Matrix().apply { setScale(sx, sy, width / 2f, height * skyAnchor(resource)) })
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
        resize()

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        video.release()
        return true
    }

    fun release() {
        surfaceTextureListener = null
        video.release()
    }
}
