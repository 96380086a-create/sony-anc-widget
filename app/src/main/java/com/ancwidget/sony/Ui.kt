package com.ancwidget.sony

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** What a settings screen can ask of the activity hosting it. */
interface Host {
    val ctx: Context
    fun state(): HeadphoneState
    fun push(screen: Screen)
    fun pop()
    fun exec(action: AncController.Action)
    fun openEqualizer()
    fun toast(text: String)
    val expanded: MutableSet<String>
    fun refresh()
    fun requestActivityPermission(then: () -> Unit)
    fun choose(title: String, options: List<String>, selected: Int = -1, onPick: (Int) -> Unit)
    fun confirm(title: String, message: String, yes: String, onYes: () -> Unit)
}

/** A settings page: a title and a function that fills the body for the current state. */
class Screen(
    val title: String,
    val onShow: ((Host) -> Unit)? = null,
    val onHide: ((Host) -> Unit)? = null,
    val build: Ui.(HeadphoneState) -> Unit,
)

/** Small builder for settings pages so every screen shares one look. */
class Ui(val host: Host, val body: LinearLayout) {
    val ctx: Context get() = host.ctx
    private val d = ctx.resources.displayMetrics.density
    fun dp(v: Number) = (v.toFloat() * d).toInt()
    private fun c(id: Int) = ctx.getColor(id)
    var interacting = false

    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(w, h)

    private fun tv(text: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        this.text = text
        textSize = sp
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(0f, 1.08f)
    }

    /** Where views go: the page body, or the card of the section being built. */
    private var target: LinearLayout = body
    /** Card that collects consecutive list items (rows, options) into one rounded group. */
    private var group: LinearLayout? = null

    private fun add(v: View, params: LinearLayout.LayoutParams = lp()) { group = null; target.addView(v, params) }

    private fun newCard() = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = ctx.getDrawable(R.drawable.card_white)
        clipToOutline = true
    }

    private fun cardLp(top: Int = 8) = lp().apply { setMargins(dp(12), dp(top), dp(12), 0) }

    /** Adds a list item; outside a section, consecutive items share one rounded card. */
    private fun addGrouped(v: View) {
        if (target !== body) { target.addView(v, lp()); return }
        val g = group ?: newCard().also { body.addView(it, cardLp()); group = it }
        if (g.childCount > 0) g.addView(View(ctx).apply { setBackgroundColor(c(R.color.hairline)) },
            lp(h = maxOf(1, dp(0.6f))).apply { marginStart = dp(16); marginEnd = dp(16) })
        g.addView(v, lp())
    }

    private fun selectable(): android.graphics.drawable.Drawable? {
        val tv = android.util.TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        return ctx.getDrawable(tv.resourceId)
    }

    fun spacer(h: Int) = add(View(ctx), lp(h = dp(h)))

    fun paragraph(text: CharSequence, top: Int = 12) =
        add(tv(text, 15f, c(R.color.ink_soft)).apply { setPaddingRelative(dp(20), dp(top), dp(20), 0) })

    fun note(text: CharSequence, top: Int = 10) =
        add(tv(text, 13f, c(R.color.text_secondary)).apply { setPaddingRelative(dp(20), dp(top), dp(20), 0) })

    fun heading(text: CharSequence, top: Int = 20) =
        add(tv(text, 14f, c(R.color.caption)).apply {
            typeface = ctx.resources.getFont(R.font.heebo_medium)
            setPaddingRelative(dp(24), dp(top), dp(24), dp(2))
        })

    /** Separates blocks of a page; on the grouped design this is just a little space. */
    fun divider(top: Int = 0, start: Int = 0) {
        add(View(ctx), lp(h = dp(6 + top)))
    }

    fun link(text: String, onClick: () -> Unit) = add(tv(text, 15f, c(R.color.accent)).apply {
        setPaddingRelative(dp(20), dp(12), dp(20), dp(6))
        paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        setOnClickListener { onClick() }
    })

    fun image(res: Int, heightDp: Int = 150) = add(ImageView(ctx).apply {
        setImageResource(res)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPaddingRelative(dp(16), dp(8), dp(16), dp(4))
    }, lp(h = dp(heightDp)))

    fun loading(text: String) = add(tv(text, 14f, c(R.color.text_secondary)).apply {
        gravity = Gravity.CENTER
        setPaddingRelative(dp(20), dp(24), dp(20), dp(24))
    })

    /** Collapsible category header (blue icon + title + chevron), with its rows when open. */
    fun section(key: String, icon: Int, title: String, open: Boolean = key in host.expanded, rows: Ui.() -> Unit) {
        val card = newCard()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(14), dp(12), dp(16), dp(12))
            background = selectable()
            setOnClickListener {
                if (key in host.expanded) host.expanded.remove(key) else host.expanded.add(key)
                host.refresh()
            }
        }
        row.addView(ImageView(ctx).apply {
            setImageResource(icon)
            setColorFilter(c(R.color.accent))
            background = ctx.getDrawable(R.drawable.icon_tile)
            setPaddingRelative(dp(7), dp(7), dp(7), dp(7))
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        row.addView(tv(title, 15.5f, c(R.color.ink)).apply {
            typeface = ctx.resources.getFont(R.font.heebo_medium)
            setPaddingRelative(dp(12), 0, dp(8), 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_down)
            setColorFilter(c(R.color.text_secondary))
            rotation = if (open) 180f else 0f
        }, LinearLayout.LayoutParams(dp(18), dp(18)))
        card.addView(row, lp())
        group = null
        body.addView(card, cardLp(if (body.childCount == 0) 12 else 8))
        if (open) {
            card.addView(View(ctx).apply { setBackgroundColor(c(R.color.hairline)) }, lp(h = maxOf(1, dp(0.6f))))
            val saved = target
            target = card
            rows()
            target = saved
            card.addView(View(ctx), lp(h = dp(4)))
        }
        group = null
    }

    /** Settings row: title, current value underneath, chevron. */
    fun row(title: String, value: String? = null, onClick: (() -> Unit)? = null) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(18), dp(11), dp(14), dp(11))
            minimumHeight = dp(54)
            if (onClick != null) {
                background = selectable()
                setOnClickListener { onClick() }
            }
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(title, 15f, c(R.color.ink)))
        if (!value.isNullOrEmpty()) col.addView(tv(value, 13f, c(R.color.accent_text)).apply { setPaddingRelative(0, dp(2), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (onClick != null) row.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_end)
            setColorFilter(c(R.color.chevron))
        }, LinearLayout.LayoutParams(dp(16), dp(16)))
        addGrouped(row)
    }

    /** Grey rounded box with a title and a switch, used at the top of on/off screens. */
    fun toggleBox(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.getDrawable(R.drawable.card_white)
            setPaddingRelative(dp(18), dp(14), dp(14), dp(14))
        }
        box.addView(tv(title, 16f, c(R.color.ink)).apply { typeface = ctx.resources.getFont(R.font.heebo_medium) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(ctx)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        box.setOnClickListener { sw.toggle() }
        box.addView(sw)
        add(box, lp().apply { setMargins(dp(12), dp(12), dp(12), dp(4)) })
    }

    /** Radio option with optional description. */
    fun radio(title: String, desc: String? = null, selected: Boolean, onClick: () -> Unit) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPaddingRelative(dp(16), dp(12), dp(18), dp(12))
            background = selectable()
            setOnClickListener { onClick() }
        }
        row.addView(View(ctx).apply { setBackgroundResource(if (selected) R.drawable.radio_on else R.drawable.radio_off) },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { topMargin = dp(1) })
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(16), 0, 0, 0) }
        col.addView(tv(title, 15f, c(R.color.ink)))
        if (!desc.isNullOrEmpty()) col.addView(tv(desc, 13f, c(R.color.ink_soft)).apply { setPaddingRelative(0, dp(3), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addGrouped(row)
    }

    fun check(title: String, checked: Boolean, onClick: () -> Unit) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(20), dp(10), dp(20), dp(10))
            background = selectable()
            setOnClickListener { onClick() }
        }
        row.addView(View(ctx).apply { setBackgroundResource(if (checked) R.drawable.check_on else R.drawable.check_off) },
            LinearLayout.LayoutParams(dp(18), dp(18)))
        row.addView(tv(title, 15f, c(R.color.ink)).apply { setPaddingRelative(dp(16), 0, 0, 0) })
        addGrouped(row)
    }

    /** Row for arranging a list: checkbox + title, then move-up / move-down buttons. */
    fun orderRow(
        title: String, sub: String?, checked: Boolean, canUp: Boolean, canDown: Boolean,
        onCheck: () -> Unit, onUp: () -> Unit, onDown: () -> Unit,
    ) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(8), dp(2), dp(8), dp(2))
        }
        val main = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(12), dp(10), dp(8), dp(10))
            background = selectable()
            setOnClickListener { onCheck() }
        }
        main.addView(View(ctx).apply { setBackgroundResource(if (checked) R.drawable.check_on else R.drawable.check_off) },
            LinearLayout.LayoutParams(dp(18), dp(18)))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(16), 0, 0, 0) }
        col.addView(tv(title, 15f, c(R.color.ink)))
        if (!sub.isNullOrEmpty()) col.addView(tv(sub, 12f, c(R.color.ink_soft)).apply { setPaddingRelative(0, dp(2), 0, 0) })
        main.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(main, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun arrow(up: Boolean, enabled: Boolean, onClick: () -> Unit) = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_down)
            rotation = if (up) 180f else 0f
            setColorFilter(c(R.color.accent))
            alpha = if (enabled) 1f else 0.25f
            setPaddingRelative(dp(9), dp(9), dp(9), dp(9))
            if (enabled) {
                background = selectable()
                setOnClickListener { onClick() }
            }
            contentDescription = if (up) "הזזה למעלה" else "הזזה למטה"
        }
        row.addView(arrow(true, canUp, onUp), LinearLayout.LayoutParams(dp(42), dp(42)))
        row.addView(arrow(false, canDown, onDown), LinearLayout.LayoutParams(dp(42), dp(42)))
        addGrouped(row)
    }

    /** Gesture explanation row: grey tile with dots, gesture name, what it does. */
    fun gesture(icon: Int, name: String, action: String, red: Boolean = false) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(20), dp(8), dp(20), dp(8))
        }
        val tile = FrameLayout(ctx).apply { background = ctx.getDrawable(R.drawable.gesture_bg) }
        tile.addView(ImageView(ctx).apply {
            setImageResource(icon)
            setColorFilter(if (red) 0xFFE53935.toInt() else c(R.color.ink))
        }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        row.addView(tile, LinearLayout.LayoutParams(dp(34), dp(34)))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(14), 0, 0, 0) }
        col.addView(tv(name, 15f, c(R.color.ink)))
        col.addView(tv(action, 13f, c(R.color.ink_soft)))
        row.addView(col)
        addGrouped(row)
    }

    /** Two tabs (e.g. Left / Right) with an underline under the selected one. */
    fun tabs(labels: List<Pair<String, Int>>, selected: Int, onSelect: (Int) -> Unit) {
        // Left earbud on the left, right earbud on the right, as they are worn
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        labels.forEachIndexed { i, (label, badge) ->
            val t = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPaddingRelative(0, dp(10), 0, dp(10))
                if (i == selected) background = ctx.getDrawable(R.drawable.tab_underline)
                setOnClickListener { onSelect(i) }
            }
            t.addView(TextView(ctx).apply {
                text = if (badge == 0) "L" else "R"
                textSize = 9f
                gravity = Gravity.CENTER
                includeFontPadding = false
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (badge == 0) 0xFFFFFFFF.toInt() else 0xFFFFFFFF.toInt())
                setBackgroundResource(if (badge == 0) R.drawable.badge_dark else R.drawable.badge_r)
            }, LinearLayout.LayoutParams(dp(14), dp(14)))
            t.addView(tv(label, 15f, c(if (i == selected) R.color.ink else R.color.text_secondary)).apply { setPaddingRelative(dp(8), 0, 0, 0) })
            bar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        add(bar, lp().apply { setMargins(dp(12), dp(4), dp(12), 0) })
        add(View(ctx).apply { setBackgroundColor(c(R.color.hairline)) }, lp(h = dp(1)))
    }

    /** Discrete slider with value labels under it (e.g. -2 .. +2). */
    fun steps(min: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
        val sb = SeekBar(ctx).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            progressDrawable = ctx.getDrawable(R.drawable.seek_track)
            thumb = ctx.getDrawable(R.drawable.seek_thumb)
            splitTrack = false
            setPaddingRelative(dp(30), dp(8), dp(30), dp(8))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar) { interacting = true }
                override fun onStopTrackingTouch(s: SeekBar) { interacting = false; onChange(s.progress + min) }
            })
        }
        add(sb, lp().apply { topMargin = dp(8) })
        val labels = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPaddingRelative(dp(18), 0, dp(18), 0)
        }
        for (v in min..max) labels.addView(tv(if (v > 0) "+$v" else "$v", 13f, c(R.color.ink_soft)).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        add(labels)
    }

    /** Boxed segmented selector (e.g. Noise cancelling | Ambient | Off). */
    fun segments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ctx.getDrawable(R.drawable.seg_box)
            setPaddingRelative(dp(3), dp(3), dp(3), dp(3))
        }
        labels.forEachIndexed { i, label ->
            bar.addView(tv(label, 13.5f, c(if (i == selected) R.color.accent else R.color.ink_soft)).apply {
                gravity = Gravity.CENTER
                if (i == selected) typeface = ctx.resources.getFont(R.font.heebo_bold)
                setPaddingRelative(dp(4), dp(8), dp(4), dp(8))
                setBackgroundResource(if (i == selected) R.drawable.seg_box_on else R.drawable.seg_box_cell)
                setOnClickListener { onSelect(i) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        add(bar, lp().apply { setMargins(dp(14), dp(10), dp(14), dp(4)) })
    }

    /** Plain slider (no labels). */
    fun slider(min: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
        val sb = SeekBar(ctx).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            progressDrawable = ctx.getDrawable(R.drawable.seek_track)
            thumb = ctx.getDrawable(R.drawable.seek_thumb)
            splitTrack = false
            setPaddingRelative(dp(30), dp(8), dp(30), dp(8))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar) { interacting = true }
                override fun onStopTrackingTouch(s: SeekBar) { interacting = false; onChange(s.progress + min) }
            })
        }
        add(sb, lp().apply { topMargin = dp(6) })
    }

    fun spinner() = add(android.widget.ProgressBar(ctx).apply { isIndeterminate = true },
        lp(w = dp(36), h = dp(36)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(16) })

    /** Result line with a coloured mark (good / needs attention). */
    fun result(badge: String, good: Boolean, title: String, text: String) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPaddingRelative(dp(20), dp(10), dp(20), dp(10))
        }
        row.addView(TextView(ctx).apply {
            this.text = badge
            textSize = 11f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(if (badge == "R") R.drawable.badge_r else R.drawable.badge_dark)
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(14), 0, 0, 0) }
        col.addView(tv(title, 15f, if (good) 0xFF2E9E5B.toInt() else 0xFFD9822B.toInt(), bold = true))
        col.addView(tv(text, 13f, c(R.color.ink_soft)).apply { setPaddingRelative(0, dp(2), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addGrouped(row)
    }

    /** Read-only equalizer chart. */
    fun chart(bands: List<Int>, dimmed: Boolean = false) = add(EqChartView(ctx).apply {
        this.bands = bands
        this.dimmed = dimmed
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setPaddingRelative(dp(12), 0, dp(16), 0)
    }, lp(h = dp(104)).apply { topMargin = dp(12) })

    fun custom(v: View, params: LinearLayout.LayoutParams = lp()) = add(v, params)

    /** Big centered text (titles inside a step-by-step flow). */
    fun title(text: CharSequence, top: Int = 14) =
        add(tv(text, 18f, c(R.color.ink)).apply { setPaddingRelative(dp(20), dp(top), dp(20), 0) })

    fun outlineButton(text: String, onClick: () -> Unit) = add(TextView(ctx).apply {
        this.text = text
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(c(R.color.accent))
        background = ctx.getDrawable(R.drawable.btn_outline)
        setPaddingRelative(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { onClick() }
    }, lp().apply { setMargins(dp(40), dp(10), dp(40), dp(4)) })

    fun button(text: String, onClick: () -> Unit) = add(TextView(ctx).apply {
        this.text = text
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(0xFFFFFFFF.toInt())
        background = ctx.getDrawable(R.drawable.btn_filled)
        setPaddingRelative(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { onClick() }
    }, lp().apply { setMargins(dp(40), dp(18), dp(40), dp(4)) })

    companion object {
        /** Builds the page chrome (back arrow + title) around a scrolling body. */
        fun page(host: Host, title: String, onBack: () -> Unit): Pair<View, LinearLayout> {
            val ctx = host.ctx
            val d = ctx.resources.displayMetrics.density
            fun dp(v: Int) = (v * d).toInt()
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(ctx.getColor(R.color.page_light))
            }
            val bar = LinearLayout(ctx).apply {
                setBackgroundColor(ctx.getColor(R.color.page_light))
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(6), 0, dp(12), 0)
            }
            bar.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ctx.getColor(R.color.ink_soft))
                setPaddingRelative(dp(14), dp(14), dp(14), dp(14))
                val tv = android.util.TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
                background = ctx.getDrawable(tv.resourceId)
                setOnClickListener { onBack() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            bar.addView(TextView(ctx).apply {
                text = title
                textSize = 19f
                typeface = ctx.resources.getFont(R.font.heebo_medium)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(ctx.getColor(R.color.ink))
                setPaddingRelative(dp(12), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
            val scroll = ScrollView(ctx).apply { isFillViewport = true }
            val body = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(0, 0, 0, dp(24))
            }
            scroll.addView(body)
            root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            return root to body
        }
    }
}
