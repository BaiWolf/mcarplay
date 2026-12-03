package com.mcarplay.app.ui.car

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Animatable2
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
class DashboardPetViewTest {
    @Test
    fun petCatalogSupportsThreePetsAndFallsBackFromRemovedIds() {
        assertEquals(listOf(DashboardPet.OTTER, DashboardPet.HUAJUAN, DashboardPet.CAPYBARA), DashboardPet.entries)
        assertEquals(DashboardPet.OTTER, DashboardPet.fromId(null))
        assertEquals(DashboardPet.OTTER, DashboardPet.fromId("bichon"))
        assertEquals(DashboardPet.OTTER, DashboardPet.fromId("siamese"))
        assertEquals(DashboardPet.OTTER, DashboardPet.fromId("unknown"))
        DashboardPet.entries.forEach { pet ->
            assertEquals(pet, DashboardPet.fromId(pet.id))
            assertEquals(3, pet.idleActionAssets.size)
        }

        assertEquals(DashboardPet.HUAJUAN, DashboardPet.OTTER.next())
        assertEquals(DashboardPet.CAPYBARA, DashboardPet.HUAJUAN.next())
        assertEquals(DashboardPet.OTTER, DashboardPet.CAPYBARA.next())
    }

    @Test
    fun idleSchedulerHelpersClampDelayAndAvoidImmediateRepeats() {
        assertEquals(8_000L, nextIdleActionDelayMs(0f))
        assertEquals(10_000L, nextIdleActionDelayMs(0.5f))
        assertTrue(nextIdleActionDelayMs(1f) in 8_000L..12_000L)

        assertEquals(0, pickNextIdleClipIndex(count = 1, lastIndex = 0, randomIndex = 0))
        val nextFromRepeat = pickNextIdleClipIndex(count = 3, lastIndex = 1, randomIndex = 1)
        assertNotEquals(1, nextFromRepeat)
        assertTrue(nextFromRepeat in 0..2)
        assertEquals(2, pickNextIdleClipIndex(count = 3, lastIndex = 0, randomIndex = 2))
    }

    @Test
    fun petDrawableBoundsPreservesAspectRatioAndAnchorsToBottom() {
        assertEquals(Rect(), petDrawableBounds(0, 495, 700, 576))
        assertEquals(Rect(), petDrawableBounds(539, 495, 0, 576))

        val wide = petDrawableBounds(viewWidth = 539, viewHeight = 495, intrinsicWidth = 700, intrinsicHeight = 576, topInsetPx = 12)
        assertEquals(495, wide.bottom)
        assertTrue(wide.top >= 12)
        assertTrue(abs((539 - wide.right) - wide.left) <= 1)
        val wideAspect = wide.width().toFloat() / wide.height().toFloat()
        assertTrue(abs(wideAspect - 700f / 576f) < 0.02f)

        val tall = petDrawableBounds(viewWidth = 539, viewHeight = 495, intrinsicWidth = 300, intrinsicHeight = 346, topInsetPx = 12)
        assertEquals(495, tall.bottom)
        assertTrue(tall.top >= 12)
        assertTrue(abs((539 - tall.right) - tall.left) <= 1)
        val tallAspect = tall.width().toFloat() / tall.height().toFloat()
        assertTrue(abs(tallAspect - 300f / 346f) < 0.02f)
    }

    @Test
    fun petViewRunsPeriodicIdleMiniActionsPlaysFullOnTapCyclesOnLongPressAndReactsToMusic() {
        val context = RuntimeEnvironment.getApplication()
        val requestedAnimations = mutableListOf<String>()
        val fakeAnimDrawables = mutableListOf<FakeAnimatableDrawable>()
        val loader =
            object : DashboardPetAssetLoader {
                override fun loadIdle(assetPath: String): Drawable =
                    object : ColorDrawable(Color.DKGRAY) {
                        override fun getIntrinsicWidth(): Int = 420

                        override fun getIntrinsicHeight(): Int = 380
                    }

                override fun loadAnimation(assetPath: String): Drawable {
                    requestedAnimations += assetPath
                    return FakeAnimatableDrawable(380, 344).also { fakeAnimDrawables += it }
                }
            }

        val petView =
            DashboardPetView(
                context = context,
                assetLoader = loader,
                decodeInBackground = { _, task -> task() },
                randomFloat = { 0.5f }, // deterministic 10,000 ms delay
                randomInt = { 1 }, // deterministic index that triggers non-repeat fallback on 2nd run
            )
        val switchedPets = mutableListOf<DashboardPet>()
        petView.onPetChanged = { switchedPets += it }

        petView.measure(
            View.MeasureSpec.makeMeasureSpec(539, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(495, View.MeasureSpec.EXACTLY),
        )
        petView.layout(0, 0, 539, 495)

        petView.selectPet(DashboardPet.OTTER, playOnce = false)
        assertEquals(DashboardPet.OTTER, petView.currentState().pet)
        assertFalse(petView.currentState().playingAnimation)
        petView.updateTheme(DashboardPalette.LIGHT, dark = false)
        petView.draw(Canvas())
        petView.updateTheme(DashboardPalette.DARK, dark = true)
        petView.draw(Canvas())

        // Periodic idle mini-action fires after 10 s and avoids immediate repeat on the next cycle.
        petView.startIdleScheduler()
        assertFalse(petView.currentState().playingAnimation)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10_000L))
        assertTrue(petView.currentState().playingAnimation)
        assertEquals(listOf("pets/pet_otter_idle2.webp"), requestedAnimations)

        fakeAnimDrawables.last().finishAnimation()
        assertFalse(petView.currentState().playingAnimation)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10_000L))
        assertTrue(petView.currentState().playingAnimation)
        assertEquals(listOf("pets/pet_otter_idle2.webp", "pets/pet_otter_idle3.webp"), requestedAnimations)
        fakeAnimDrawables.last().finishAnimation()
        assertFalse(petView.currentState().playingAnimation)

        // Tap plays full signature animation and returns to idle at end.
        petView.performClick()
        assertTrue(petView.currentState().playingAnimation)
        assertEquals("pets/pet_otter_full.webp", requestedAnimations.last())
        petView.draw(Canvas())

        fakeAnimDrawables.last().finishAnimation()
        assertFalse(petView.currentState().playingAnimation)

        // Rising edge of playing music triggers full animation and draws music note overlay.
        petView.setPlayingMusic(true)
        assertTrue(petView.currentState().playingMusic)
        assertTrue(petView.currentState().playingAnimation)
        assertEquals("pets/pet_otter_full.webp", requestedAnimations.last())
        petView.draw(Canvas())

        fakeAnimDrawables.last().finishAnimation()
        assertFalse(petView.currentState().playingAnimation)
        assertTrue(petView.currentState().playingMusic)

        // Charging indicator draws safely alongside music overlay.
        petView.setCharging(true)
        assertTrue(petView.currentState().charging)
        petView.draw(Canvas())

        // Long press cycles to HUAJUAN, plays full animation, and emits callback.
        assertTrue(petView.performLongClick())
        assertEquals(DashboardPet.HUAJUAN, petView.currentState().pet)
        assertEquals(listOf(DashboardPet.HUAJUAN), switchedPets)
        assertTrue(petView.currentState().playingAnimation)
        assertEquals("pets/pet_huajuan_full.webp", requestedAnimations.last())

        // Stopping animations cancels scheduled idle callbacks and halts active playback.
        val countBeforeStop = requestedAnimations.size
        petView.stopAnimations()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20_000L))
        assertFalse(petView.currentState().playingAnimation)
        assertFalse(fakeAnimDrawables.last().isRunning)
        assertEquals(countBeforeStop, requestedAnimations.size)

        // Still reflect the music state while hidden, but don't decode an animation.
        petView.setPlayingMusic(false)
        petView.setPlayingMusic(true)
        assertTrue(petView.currentState().playingMusic)
        assertFalse(petView.currentState().playingAnimation)
        assertEquals(countBeforeStop, requestedAnimations.size)

        petView.startIdleScheduler()
        assertEquals(countBeforeStop, requestedAnimations.size)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10_000L))
        assertEquals(countBeforeStop + 1, requestedAnimations.size)
    }

    private class FakeAnimatableDrawable(
        private val widthPx: Int,
        private val heightPx: Int,
    ) : Drawable(),
        Animatable2 {
        private var running = false
        private val callbacks = mutableListOf<Animatable2.AnimationCallback>()

        override fun getIntrinsicWidth(): Int = widthPx

        override fun getIntrinsicHeight(): Int = heightPx

        override fun draw(canvas: Canvas) = Unit

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun start() {
            running = true
            callbacks.toList().forEach { it.onAnimationStart(this) }
        }

        override fun stop() {
            running = false
        }

        override fun isRunning(): Boolean = running

        override fun registerAnimationCallback(callback: Animatable2.AnimationCallback) {
            callbacks += callback
        }

        override fun unregisterAnimationCallback(callback: Animatable2.AnimationCallback): Boolean = callbacks.remove(callback)

        override fun clearAnimationCallbacks() {
            callbacks.clear()
        }

        fun finishAnimation() {
            running = false
            callbacks.toList().forEach { it.onAnimationEnd(this) }
        }
    }
}
