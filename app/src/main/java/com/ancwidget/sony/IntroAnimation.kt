package com.ancwidget.sony

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Opening animation: the case opens on its hinge, the earbuds float out of their places, drift out to the
 * sides and settle exactly where they rest on the home screen; then the lid shuts and the case floats away.
 *
 * Everything is driven by one timeline (seconds), so any moment can also be shown as a still frame.
 * Sizes are in "stage units": one unit = the home-screen earbud width / 140.
 */
class IntroAnimation(
    private val ctx: Context,
    private val host: FrameLayout,          // drawn above the pages
    private val heroL: View,
    private val heroR: View,
    private val glow: View,
    private val content: List<View>,        // shown after the case has gone (name, battery, cards…)
    private val onHandOff: () -> Unit,      // the earbuds have settled: the home screen takes over
    private val onDone: () -> Unit,
) {
    companion object {
        const val LENGTH = 9.5f
        private const val PREFS = "home_cards"
        fun enabled(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("intro", true)
        fun setEnabled(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("intro", on).apply()
        }
    }

    // ---------------------------------------------------------------- keyframes

    private class K(val t: Float, vararg val v: Float) {
        var ease: TimeInterpolator? = null
        fun e(i: TimeInterpolator) = apply { ease = i }
    }

    private fun List<K>.at(t: Float): FloatArray {
        if (t <= first().t) return first().v
        if (t >= last().t) return last().v
        val i = indexOfLast { it.t <= t }
        val a = this[i]; val b = this[i + 1]
        var f = (t - a.t) / (b.t - a.t)
        f = a.ease?.getInterpolation(f) ?: f
        return FloatArray(a.v.size) { a.v[it] + (b.v[it] - a.v[it]) * f }
    }

    private fun cb(x1: Float, y1: Float, x2: Float, y2: Float) = PathInterpolator(x1, y1, x2, y2)
    private val easeInOut = cb(.42f, 0f, .58f, 1f)
    private val easeOut = cb(0f, 0f, .58f, 1f)
    private val easeIn = cb(.42f, 0f, 1f, 1f)

    // alpha, translateY, scale
    private val caseTrack = listOf(
        K(0f, 0f, 40f, .96f).e(cb(.2f, .7f, .3f, 1f)),
        K(.9f, 1f, 0f, 1f),
        K(7.25f, 1f, 0f, 1f).e(cb(.3f, 0f, .8f, 1f)),
        K(7.38f, 1f, 0f, .985f).e(cb(.4f, 0f, .2f, 1f)),
        K(7.7f, 1f, 4f, 1f).e(cb(.45f, 0f, .75f, .6f)),
        K(8.9f, 0f, 150f, .9f),
    )
    // alpha, translateY, rotationX — the closed lid tips up and back on its hinge (and later shuts with a tiny bounce)
    private val lidClosedTrack = listOf(
        K(0f, 1f, 0f, 0f),
        K(1f, 1f, 0f, 0f).e(cb(.5f, 0f, .7f, 1f)),
        K(1.62f, 1f, -7f, -46f),
        K(1.78f, 0f, -9f, -58f),
        K(6.62f, 0f, -9f, -58f),
        K(6.78f, 1f, -7f, -46f).e(cb(.3f, 0f, .8f, .6f)),
        K(7.3f, 1f, 0f, 0f).e(easeOut),
        K(7.4f, 1f, -1f, -4f).e(easeIn),
        K(7.52f, 1f, 0f, 0f),
    )
    // alpha, rotationX — the open lid rises on its hinge until it stands, swings slightly past and back
    private val lidOpenTrack = listOf(
        K(0f, 0f, 52f),
        K(1.62f, 0f, 52f),
        K(1.78f, 1f, 40f).e(cb(.2f, .6f, .3f, 1f)),
        K(2.45f, 1f, -5f).e(easeInOut),
        K(2.85f, 1f, 0f),
        K(6f, 1f, 0f).e(cb(.5f, 0f, .85f, .7f)),
        K(6.62f, 1f, 40f),
        K(6.78f, 0f, 52f),
    )
    private val insideTrack = listOf(K(0f, 0f), K(.98f, 0f), K(1f, 1f), K(7.3f, 1f), K(7.32f, 0f))
    private val glowTrack = listOf(K(0f, 0f), K(4.2f, 0f).e(easeOut), K(6.2f, 1f))
    private val contentTrack = listOf(K(0f, 0f, 12f), K(8.6f, 0f, 12f).e(cb(.2f, .7f, .3f, 1f)), K(9.5f, 1f, 0f))

    /** alpha, dx, dy, rotation, scale — relative to the resting place */
    private fun budTrack(sx: Float, sy: Float, r: Float, mx: Float, my: Float, u: Float) = listOf(
        K(0f, 0f, sx, sy, r, .38f),
        K(2.5f, 0f, sx, sy, r, .38f),
        K(2.7f, 1f, sx, sy - 6 * u, r, .4f).e(cb(.35f, 0f, .55f, 1f)),
        K(4.1f, 1f, mx, my, r * .7f, .66f).e(cb(.3f, .2f, .4f, 1f)),
        K(5.3f, 1f, sx * .04f, -12 * u, -r * .1f, 1.03f).e(cb(.45f, 0f, .35f, 1f)),
        K(6.1f, 1f, 0f, 0f, 0f, 1f),
    )

    // ---------------------------------------------------------------- views

    private lateinit var overlay: FrameLayout
    private lateinit var caseBack: FrameLayout
    private lateinit var caseFront: FrameLayout
    private lateinit var lidOpen: ImageView
    private lateinit var inside: ImageView
    private lateinit var lidClosed: ImageView
    private lateinit var budL: ImageView
    private lateinit var budR: ImageView
    private lateinit var budLTrack: List<K>
    private lateinit var budRTrack: List<K>
    private var u = 1f
    private var animator: ValueAnimator? = null
    private var handedOff = false
    private var finished = false
    val running get() = animator?.isRunning == true

    private fun image(res: Int) = ImageView(ctx).apply {
        setImageResource(res)
        scaleType = ImageView.ScaleType.FIT_XY
    }

    /** Fixed position from the top-left corner (margins, so the animation's own movement stays separate). */
    private fun place(parent: ViewGroup, v: View, x: Float, y: Float, w: Float, h: Float) {
        parent.addView(v, FrameLayout.LayoutParams(Math.round(w), Math.round(h)).apply {
            gravity = android.view.Gravity.LEFT or android.view.Gravity.TOP
            leftMargin = Math.round(x); topMargin = Math.round(y)
        })
    }

    /** Builds the case and the earbuds over the home screen, lined up with the resting earbuds. */
    private fun build(): Boolean {
        if (heroL.width == 0 || heroR.width == 0) return false
        u = heroL.width / 140f
        overlay = FrameLayout(ctx).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            isClickable = true
            setOnClickListener { finish() }          // a tap skips the animation
        }
        host.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val o = IntArray(2).also { host.getLocationInWindow(it) }
        fun rect(v: View): FloatArray {
            val p = IntArray(2).also { v.getLocationInWindow(it) }
            return floatArrayOf((p[0] - o[0]).toFloat(), (p[1] - o[1]).toFloat(), v.width.toFloat(), v.height.toFloat())
        }
        val l = rect(heroL); val r = rect(heroR)
        val caseW = 244 * u
        val caseLeft = host.width / 2f - caseW / 2f
        val caseTop = l[1] + 281.5f * u
        val camera = 9000 * ctx.resources.displayMetrics.density

        fun stack() = FrameLayout(ctx).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR; clipChildren = false; pivotX = caseW / 2; pivotY = 168 * u
        }
        caseBack = stack(); caseFront = stack()
        place(overlay, caseBack, caseLeft, caseTop, caseW, 240 * u)
        lidOpen = image(R.drawable.intro_lid_open).apply { pivotX = caseW / 2; pivotY = 109.3f * u; cameraDistance = camera }
        place(caseBack, lidOpen, 0f, 0f, caseW, 109.3f * u)
        inside = image(R.drawable.intro_inside)
        place(caseBack, inside, 0f, 109.2f * u, caseW, 28.3f * u)

        // the earbuds go between the back and the front of the case, so they come up from inside it
        budL = image(R.drawable.img_bud_left); budR = image(R.drawable.img_bud_right)
        place(overlay, budL, l[0], l[1], l[2], l[3])
        place(overlay, budR, r[0], r[1], r[2], r[3])

        place(overlay, caseFront, caseLeft, caseTop, caseW, 240 * u)
        place(caseFront, image(R.drawable.intro_front), 0f, 137.5f * u, caseW, 98.8f * u)
        lidClosed = image(R.drawable.intro_lid_closed).apply { pivotX = 121.6f * u; pivotY = 0f; cameraDistance = camera }
        place(caseFront, lidClosed, 0f, 42f * u, 243.3f * u, 95.9f * u)

        // where each earbud starts (its place in the case) and where it swings out to, relative to where it rests
        val lc = floatArrayOf(l[0] + l[2] / 2, l[1] + l[3] / 2)
        val rc = floatArrayOf(r[0] + r[2] / 2, r[1] + r[3] / 2)
        budLTrack = budTrack(caseLeft + 68 * u - lc[0], caseTop + 172 * u - lc[1], -24f,
            caseLeft - 6 * u - lc[0], caseTop - 50 * u - lc[1], u)
        budRTrack = budTrack(caseLeft + 175 * u - rc[0], caseTop + 172 * u - rc[1], 22f,
            caseLeft + 250 * u - rc[0], caseTop - 50 * u - rc[1], u)

        heroL.alpha = 0f; heroR.alpha = 0f
        return true
    }

    /** Puts every part where it is at moment [t] (seconds). */
    private fun frame(t: Float) {
        caseTrack.at(t).let { (a, ty, s) ->
            for (c in listOf(caseBack, caseFront)) {
                c.alpha = a; c.translationY = ty * u; c.scaleX = s; c.scaleY = s
            }
        }
        lidClosedTrack.at(t).let { (a, ty, rx) -> lidClosed.alpha = a; lidClosed.translationY = ty * u; lidClosed.rotationX = rx }
        lidOpenTrack.at(t).let { (a, rx) -> lidOpen.alpha = a; lidOpen.rotationX = rx }
        inside.alpha = insideTrack.at(t)[0]
        for ((v, tr) in listOf(budL to budLTrack, budR to budRTrack)) {
            val p = tr.at(t)
            v.alpha = if (handedOff) 0f else p[0]
            v.translationX = p[1]; v.translationY = p[2]; v.rotation = p[3]; v.scaleX = p[4]; v.scaleY = p[4]
        }
        glow.alpha = glowTrack.at(t)[0]
        contentTrack.at(t).let { (a, ty) -> for (c in content) { c.alpha = a; c.translationY = ty * u } }
        if (!handedOff && t >= 6.1f) {
            handedOff = true
            budL.alpha = 0f; budR.alpha = 0f
            heroL.alpha = 1f; heroR.alpha = 1f
            onHandOff()
        }
    }

    fun start(): Boolean {
        if (!build()) return false
        frame(0f)
        animator = ValueAnimator.ofFloat(0f, LENGTH).apply {
            duration = (LENGTH * 1000).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener { frame(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { finish() }
            })
            start()
        }
        return true
    }

    /** A still frame at [t] seconds (used for the screenshots). */
    fun showFrame(t: Float): Boolean {
        if (!build()) return false
        frame(t)
        return true
    }

    /** Ends at once in the final state (also used to skip). */
    fun finish() {
        if (finished) return
        finished = true
        animator?.removeAllUpdateListeners()
        animator?.cancel()
        host.removeView(overlay)
        heroL.alpha = 1f; heroR.alpha = 1f
        heroL.translationX = 0f; heroL.translationY = 0f
        glow.alpha = 1f
        for (c in content) { c.alpha = 1f; c.translationY = 0f }
        if (!handedOff) { handedOff = true; onHandOff() }
        onDone()
    }
}
