package nl.ejvegt.hawerkplek

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer

/**
 * Videobeeld dat je kunt inzoomen: knijpen = zoomen, slepen = rondkijken (als ingezoomd),
 * dubbeltik = inzoomen op dat punt / terug. Eén tik roept [onTap] aan.
 * Gebruikt een TextureView, zodat het beeld met een matrix vergroot en verschoven kan worden.
 */
@SuppressLint("ViewConstructor")
class ZoomVideoView(ctx: Context, private val onTap: () -> Unit) : FrameLayout(ctx) {

    private val tv = TextureView(ctx)
    private var vw = 0f
    private var vh = 0f
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f

    private val listener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width == 0 || videoSize.height == 0) return
            vw = videoSize.width * videoSize.pixelWidthHeightRatio
            vh = videoSize.height.toFloat()
            apply()
        }
    }

    init {
        addView(tv, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply() }
    }

    fun attach(p: ExoPlayer) {
        p.setVideoTextureView(tv)
        p.addListener(listener)
        p.videoSize.let { if (it.width > 0) listener.onVideoSizeChanged(it) }
    }

    fun reset() { scale = 1f; tx = 0f; ty = 0f; apply() }

    /** Beeld passend in het vlak (zoals "fit"), daarna zoom en verschuiving; niet voorbij de randen. */
    private fun apply() {
        val w = tv.width.toFloat(); val h = tv.height.toFloat()
        if (w <= 0f || h <= 0f || vw <= 0f || vh <= 0f) return
        val fit = minOf(w / vw, h / vh)
        val cw = vw * fit * scale; val ch = vh * fit * scale
        val maxX = maxOf(0f, (cw - w) / 2); val maxY = maxOf(0f, (ch - h) / 2)
        tx = tx.coerceIn(-maxX, maxX); ty = ty.coerceIn(-maxY, maxY)
        val m = Matrix()
        // De TextureView rekt het beeld uit tot het hele vlak; eerst terug naar de juiste verhouding
        m.setScale(vw * fit / w * scale, vh * fit / h * scale, w / 2, h / 2)
        m.postTranslate(tx, ty)
        tv.setTransform(m)
        tv.invalidate()
    }

    private fun zoomAt(factor: Float, fx: Float, fy: Float) {
        val ns = (scale * factor).coerceIn(1f, 6f)
        val f = ns / scale
        // Het punt onder de vingers blijft op zijn plek
        tx = (fx - width / 2f) - (fx - width / 2f - tx) * f
        ty = (fy - height / 2f) - (fy - height / 2f - ty) * f
        scale = ns
        if (scale <= 1.01f) { scale = 1f; tx = 0f; ty = 0f }
        apply()
    }

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomAt(d.scaleFactor, d.focusX, d.focusY); return true }
    })

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { onTap(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1f) reset() else zoomAt(2.5f, e.x, e.y)
            return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scale <= 1f || scaler.isInProgress) return false
            tx -= dx; ty -= dy; apply(); return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }
}
