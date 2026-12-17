package weather.sky

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView
import java.io.IOException
import kotlin.math.max

internal fun skyScale(
    width: Int,
    height: Int,
    videoWidth: Int,
    videoHeight: Int,
): Pair<Float, Float> {
    val ratio = videoWidth.toFloat() * height / videoHeight / width
    return max(1f, ratio) to max(1f, 1f / ratio)
}

internal class WeatherVideo(context: Context, private val resource: Int) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var frameWidth = 0
    private var frameHeight = 0

    init {
        alpha = 0f
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        release()
        val video = MediaPlayer()
        player = video
        try {
            resources.openRawResourceFd(resource).use {
                video.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            val surface = Surface(texture)
            try {
                video.setSurface(surface)
            } finally {
                surface.release()
            }
            video.isLooping = true
            video.setVolume(0f, 0f)
            video.setOnErrorListener { item, what, extra ->
                Log.w("WeatherVideo", "Video playback failed for $resource, $what/$extra")
                if (player === item) release()
                true
            }
            video.setOnPreparedListener { item ->
                if (player === item) {
                    frameWidth = item.videoWidth
                    frameHeight = item.videoHeight
                    resize()
                    item.start()
                }
            }
            video.prepareAsync()
        } catch (error: IOException) {
            Log.w("WeatherVideo", "Could not load $resource", error)
            release()
        }
    }

    private fun resize() {
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return
        val (sx, sy) = skyScale(width, height, frameWidth, frameHeight)
        // Keep the sun or lightning visible when wide displays crop the portrait video.
        val anchor =
            when (resource) {
                R.raw.sky_dawn,
                R.raw.sky_dusk -> .54f
                else -> .20f
            }
        setTransform(Matrix().apply { setScale(sx, sy, width / 2f, height * anchor) })
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
        resize()

    private var revealed = false

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (!revealed && player != null) {
            revealed = true
            animate().alpha(1f).setDuration(350).start()
        }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }

    fun release() {
        animate().cancel()
        revealed = false
        alpha = 0f
        player?.release()
        player = null
    }
}
