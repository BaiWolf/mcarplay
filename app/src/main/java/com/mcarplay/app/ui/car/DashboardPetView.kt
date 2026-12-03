package com.mcarplay.app.ui.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import com.mcarplay.app.R
import com.mcarplay.app.util.Bg
import kotlin.random.Random

internal const val IDLE_ACTION_MIN_DELAY_MS = 8_000L
internal const val IDLE_ACTION_MAX_DELAY_MS = 12_000L

internal enum class DashboardPet(
    val id: String,
    val labelRes: Int,
    val idleAsset: String,
    val idleActionAssets: List<String>,
    val fullAsset: String,
) {
    OTTER(
        id = "otter",
        labelRes = R.string.car_pet_otter,
        idleAsset = "pets/pet_otter_idle.webp",
        idleActionAssets = listOf("pets/pet_otter_idle1.webp", "pets/pet_otter_idle2.webp", "pets/pet_otter_idle3.webp"),
        fullAsset = "pets/pet_otter_full.webp",
    ),
    HUAJUAN(
        id = "huajuan",
        labelRes = R.string.car_pet_huajuan,
        idleAsset = "pets/pet_huajuan_idle.webp",
        idleActionAssets = listOf("pets/pet_huajuan_idle1.webp", "pets/pet_huajuan_idle2.webp", "pets/pet_huajuan_idle3.webp"),
        fullAsset = "pets/pet_huajuan_full.webp",
    ),
    CAPYBARA(
        id = "capybara",
        labelRes = R.string.car_pet_capybara,
        idleAsset = "pets/pet_capybara_idle.webp",
        idleActionAssets = listOf("pets/pet_capybara_idle1.webp", "pets/pet_capybara_idle2.webp", "pets/pet_capybara_idle3.webp"),
        fullAsset = "pets/pet_capybara_full.webp",
    ),
    ;

    fun next(): DashboardPet = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromId(id: String?): DashboardPet = entries.firstOrNull { it.id == id } ?: OTTER
    }
}

internal data class DashboardPetState(
    val pet: DashboardPet = DashboardPet.OTTER,
    val playingAnimation: Boolean = false,
    val playingMusic: Boolean = false,
    val charging: Boolean = false,
)

internal fun nextIdleActionDelayMs(randomFraction: Float): Long =
    IDLE_ACTION_MIN_DELAY_MS +
        (randomFraction.coerceIn(0f, 0.9999f) * (IDLE_ACTION_MAX_DELAY_MS - IDLE_ACTION_MIN_DELAY_MS)).toLong()

internal fun pickNextIdleClipIndex(
    count: Int,
    lastIndex: Int,
    randomIndex: Int,
): Int {
    if (count <= 1) return 0
    val base = ((randomIndex % count) + count) % count
    return if (lastIndex in 0 until count && base == lastIndex) (base + 1) % count else base
}

internal fun petDrawableBounds(
    viewWidth: Int,
    viewHeight: Int,
    intrinsicWidth: Int,
    intrinsicHeight: Int,
    topInsetPx: Int = 0,
): Rect {
    if (viewWidth <= 0 || viewHeight <= 0 || intrinsicWidth <= 0 || intrinsicHeight <= 0) {
        return Rect()
    }
    val availH = (viewHeight - topInsetPx).coerceAtLeast(1)
    val scale = minOf(viewWidth.toFloat() / intrinsicWidth, availH.toFloat() / intrinsicHeight)
    val drawW = (intrinsicWidth * scale).toInt().coerceAtLeast(1)
    val drawH = (intrinsicHeight * scale).toInt().coerceAtLeast(1)
    val left = (viewWidth - drawW) / 2
    val top = viewHeight - drawH
    return Rect(left, top, left + drawW, viewHeight)
}

internal interface DashboardPetAssetLoader {
    fun loadIdle(assetPath: String): Drawable?

    fun loadAnimation(assetPath: String): Drawable?
}

private class AssetManagerPetLoader(
    private val appContext: Context,
) : DashboardPetAssetLoader {
    override fun loadIdle(assetPath: String): Drawable? =
        runCatching {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(appContext.assets, assetPath))
        }.getOrNull()

    override fun loadAnimation(assetPath: String): Drawable? =
        runCatching {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(appContext.assets, assetPath))
        }.getOrNull()
}

/**
 * Transparent 3D pet showcase anchored to the bottom edge:
 * rests on a sharp front-facing static hero frame, periodically plays random seamless mini-actions every 8-12 s,
 * and plays the full signature animation on tap, pet switch, or music playback start.
 */
internal class DashboardPetView(
    context: Context,
    private val assetLoader: DashboardPetAssetLoader = AssetManagerPetLoader(context.applicationContext),
    private val decodeInBackground: (String, () -> Unit) -> Unit = { name, task -> Bg.run(name, task) },
    private val randomFloat: () -> Float = Random::nextFloat,
    private val randomInt: (Int) -> Int = { bound -> Random.nextInt(bound) },
) : View(context) {
    var onPetChanged: ((DashboardPet) -> Unit)? = null

    private var state = DashboardPetState()
    private var palette = DashboardPalette.LIGHT
    private var dark = false
    private var idleDrawable: Drawable? = null
    private var activeAnimDrawable: Drawable? = null
    private var activeAnimCallback: Animatable2.AnimationCallback? = null
    private var idleGeneration = 0
    private var animGeneration = 0
    private var idleSchedulerRunning = false
    private var lastIdleClipIndex = -1
    private val mainHandler = Handler(Looper.getMainLooper())

    private val drawBounds = Rect()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    private val scratchRect = RectF()
    private val scratchPath = Path()

    private val idleActionRunnable =
        Runnable {
            if (idleSchedulerRunning && !state.playingAnimation) {
                playIdleMiniAction()
            }
        }

    init {
        isClickable = true
        isLongClickable = true
        isFocusable = true
        contentDescription = runCatching { context.getString(R.string.car_center_pet) }.getOrNull()
        setOnClickListener { playOnce() }
        setOnLongClickListener {
            val next = state.pet.next()
            selectPet(next, playOnce = true)
            onPetChanged?.invoke(next)
            true
        }
    }

    internal fun currentState(): DashboardPetState = state

    fun updateTheme(
        palette: DashboardPalette,
        dark: Boolean,
    ) {
        if (this.palette === palette && this.dark == dark) return
        this.palette = palette
        this.dark = dark
        invalidate()
    }

    fun selectPet(
        pet: DashboardPet,
        playOnce: Boolean = false,
    ) {
        mainHandler.removeCallbacks(idleActionRunnable)
        stopCurrentAnimation()
        lastIdleClipIndex = -1
        val nextIdleGen = ++idleGeneration
        val nextAnimGen = ++animGeneration
        state = state.copy(pet = pet, playingAnimation = false)
        idleDrawable = null
        invalidate()

        decodeInBackground("dashboard-pet-idle") {
            val loaded = assetLoader.loadIdle(pet.idleAsset)
            runOnUi {
                if (nextIdleGen != idleGeneration || state.pet != pet) return@runOnUi
                loaded?.callback = this
                idleDrawable = loaded
                invalidate()
            }
        }
        if (playOnce && idleSchedulerRunning) {
            playAssetOnce(pet.fullAsset, expectedGen = nextAnimGen)
        } else if (idleSchedulerRunning) {
            scheduleNextIdleAction()
        }
    }

    fun startIdleScheduler() {
        if (idleSchedulerRunning) return
        idleSchedulerRunning = true
        if (!state.playingAnimation) {
            scheduleNextIdleAction()
        }
    }

    fun playIdleMiniAction() {
        if (!idleSchedulerRunning) return
        val clips = state.pet.idleActionAssets
        if (clips.isEmpty()) return
        val index = pickNextIdleClipIndex(clips.size, lastIdleClipIndex, randomInt(clips.size))
        lastIdleClipIndex = index
        mainHandler.removeCallbacks(idleActionRunnable)
        val nextAnimGen = ++animGeneration
        playAssetOnce(clips[index], expectedGen = nextAnimGen)
    }

    fun playOnce() {
        if (!idleSchedulerRunning) return
        mainHandler.removeCallbacks(idleActionRunnable)
        val nextAnimGen = ++animGeneration
        playAssetOnce(state.pet.fullAsset, expectedGen = nextAnimGen)
    }

    private fun playAssetOnce(
        assetPath: String,
        expectedGen: Int,
    ) {
        stopCurrentAnimation()
        val targetPet = state.pet
        decodeInBackground("dashboard-pet-anim") {
            val loaded = assetLoader.loadAnimation(assetPath)
            runOnUi {
                if (!idleSchedulerRunning || expectedGen != animGeneration || state.pet != targetPet) return@runOnUi
                if (loaded is AnimatedImageDrawable) {
                    loaded.repeatCount = 0
                }
                if (loaded is Animatable2) {
                    val callback =
                        object : Animatable2.AnimationCallback() {
                            override fun onAnimationEnd(drawable: Drawable?) {
                                if (activeAnimDrawable === loaded) {
                                    stopCurrentAnimation()
                                    invalidate()
                                    if (idleSchedulerRunning) {
                                        scheduleNextIdleAction()
                                    }
                                }
                            }
                        }
                    loaded.callback = this
                    loaded.registerAnimationCallback(callback)
                    activeAnimDrawable = loaded
                    activeAnimCallback = callback
                    state = state.copy(playingAnimation = true)
                    updateDrawableBounds(loaded)
                    loaded.start()
                    invalidate()
                } else if (idleSchedulerRunning) {
                    scheduleNextIdleAction()
                }
            }
        }
    }

    private fun scheduleNextIdleAction() {
        mainHandler.removeCallbacks(idleActionRunnable)
        if (!idleSchedulerRunning) return
        mainHandler.postDelayed(idleActionRunnable, nextIdleActionDelayMs(randomFloat()))
    }

    fun setPlayingMusic(playing: Boolean) {
        val risingEdge = !state.playingMusic && playing
        if (state.playingMusic == playing) return
        state = state.copy(playingMusic = playing)
        invalidate()
        if (risingEdge && !state.playingAnimation && width > 0) {
            playOnce()
        }
    }

    fun setCharging(charging: Boolean) {
        if (state.charging == charging) return
        state = state.copy(charging = charging)
        invalidate()
    }

    fun stopAnimations() {
        idleSchedulerRunning = false
        mainHandler.removeCallbacks(idleActionRunnable)
        animGeneration++
        stopCurrentAnimation()
        invalidate()
    }

    override fun verifyDrawable(who: Drawable): Boolean = super.verifyDrawable(who) || who === activeAnimDrawable || who === idleDrawable

    override fun onDetachedFromWindow() {
        idleGeneration++
        stopAnimations()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val drawable = activeAnimDrawable ?: idleDrawable
        if (drawable != null) {
            updateDrawableBounds(drawable)
            if (!drawBounds.isEmpty) {
                drawable.draw(canvas)
            }
        }

        if (state.playingMusic) {
            drawMusicBadge(canvas)
        }
        if (state.charging) {
            drawChargingBadge(canvas)
        }
    }

    private fun updateDrawableBounds(drawable: Drawable) {
        val topInsetPx = dp(6f).toInt()
        val computed =
            petDrawableBounds(
                viewWidth = width,
                viewHeight = height,
                intrinsicWidth = drawable.intrinsicWidth,
                intrinsicHeight = drawable.intrinsicHeight,
                topInsetPx = topInsetPx,
            )
        drawBounds.set(computed)
        drawable.bounds = drawBounds
    }

    private fun drawMusicBadge(canvas: Canvas) {
        val pillW = dp(34f)
        val pillH = dp(22f)
        val right = width - dp(12f)
        val top = dp(10f)
        val left = right - pillW
        val bottom = top + pillH

        fillPaint.color = if (dark) 0x521d2d3e else 0x7affffff
        scratchRect.set(left, top, right, bottom)
        canvas.drawRoundRect(scratchRect, pillH * 0.5f, pillH * 0.5f, fillPaint)

        strokePaint.color = if (dark) 0x5cffffff else 0x66162c45
        strokePaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(scratchRect, pillH * 0.5f, pillH * 0.5f, strokePaint)

        val cy = top + pillH * 0.5f
        drawEighthNote(canvas, left + dp(11f), cy + dp(1f), dp(0.75f), palette.accent)
        drawEighthNote(canvas, left + dp(22f), cy - dp(1f), dp(0.68f), palette.accent)
    }

    private fun drawChargingBadge(canvas: Canvas) {
        val r = dp(11f)
        val cx = dp(12f) + r
        val cy = dp(10f) + r

        fillPaint.color = withAlpha(palette.charging, if (dark) 58 else 42)
        canvas.drawCircle(cx, cy, r + dp(2.5f), fillPaint)

        fillPaint.color = palette.charging
        canvas.drawCircle(cx, cy, r, fillPaint)

        strokePaint.color = 0xdcffffff.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawCircle(cx, cy, r, strokePaint)

        val s = dp(1f)
        scratchPath.reset()
        scratchPath.moveTo(cx + 1.4f * s, cy - 5.2f * s)
        scratchPath.lineTo(cx - 3.2f * s, cy + 0.6f * s)
        scratchPath.lineTo(cx + 0.4f * s, cy + 0.6f * s)
        scratchPath.lineTo(cx - 1.4f * s, cy + 5.4f * s)
        scratchPath.lineTo(cx + 3.4f * s, cy - 0.6f * s)
        scratchPath.lineTo(cx - 0.3f * s, cy - 0.6f * s)
        scratchPath.close()
        fillPaint.color = Color.WHITE
        canvas.drawPath(scratchPath, fillPaint)
    }

    private fun drawEighthNote(
        canvas: Canvas,
        x: Float,
        y: Float,
        s: Float,
        color: Int,
    ) {
        fillPaint.color = color
        strokePaint.color = color
        strokePaint.strokeWidth = 2.0f * s
        scratchRect.set(x - 5.5f * s, y + 3f * s, x + 1.5f * s, y + 8.5f * s)
        canvas.drawOval(scratchRect, fillPaint)
        canvas.drawLine(x + 1.0f * s, y + 5.5f * s, x + 1.0f * s, y - 8f * s, strokePaint)
        scratchPath.reset()
        scratchPath.moveTo(x + 1.0f * s, y - 8f * s)
        scratchPath.quadTo(x + 7.5f * s, y - 5.5f * s, x + 6.5f * s, y - 0.5f * s)
        canvas.drawPath(scratchPath, strokePaint)
    }

    private fun stopCurrentAnimation() {
        val current = activeAnimDrawable
        if (current is Animatable2) {
            activeAnimCallback?.let { current.unregisterAnimationCallback(it) }
            current.stop()
        }
        current?.callback = null
        activeAnimDrawable = null
        activeAnimCallback = null
        if (state.playingAnimation) {
            state = state.copy(playingAnimation = false)
        }
    }

    private fun runOnUi(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun withAlpha(
        color: Int,
        alpha: Int,
    ): Int = (alpha.coerceIn(0, 255) shl 24) or (color and 0x00ffffff)
}
