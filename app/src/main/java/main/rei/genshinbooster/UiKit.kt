package com.rei.genshinbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Tema hitam-ungu: warna, tombol beranimasi, kartu, dan animasi masuk. */
object UiKit {
    val PURPLE = Color.parseColor("#9D4EDD")
    val PURPLE_LIGHT = Color.parseColor("#C77DFF")
    val CARD = Color.parseColor("#1A0B2E")
    val CARD_STROKE = Color.parseColor("#3C1A6E")
    val TEXT = Color.parseColor("#F3E8FF")
    val TEXT_MUTED = Color.parseColor("#9F8FBF")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    // ---------- Tombol ----------

    fun primaryButton(ctx: Context, text: String, onClick: () -> Unit): Button {
        val r = dp(ctx, 16).toFloat()
        val bg = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#7B2CBF"), Color.parseColor("#C77DFF"))
        ).apply { cornerRadius = r }
        return baseButton(ctx, text, bg, r, onClick)
    }

    fun secondaryButton(ctx: Context, text: String, onClick: () -> Unit): Button {
        val r = dp(ctx, 16).toFloat()
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#241040"))
            setStroke(dp(ctx, 1), PURPLE)
            cornerRadius = r
        }
        return baseButton(ctx, text, bg, r, onClick)
    }

    private fun baseButton(ctx: Context, label: String, bg: GradientDrawable, r: Float, onClick: () -> Unit): Button {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = r }
        val b = Button(ctx)
        b.text = label
        b.isAllCaps = false
        b.textSize = 15f
        b.setTextColor(Color.WHITE)
        b.typeface = Typeface.DEFAULT_BOLD
        b.stateListAnimator = null
        b.background = RippleDrawable(ColorStateList.valueOf(Color.parseColor("#55FFFFFF")), bg, mask)
        b.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 52)
        ).apply { topMargin = dp(ctx, 10) }
        pressAnim(b)
        b.setOnClickListener { onClick() }
        return b
    }

    /** Efek tekan: mengecil saat disentuh, membal saat dilepas. */
    @SuppressLint("ClickableViewAccessibility")
    fun pressAnim(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(OvershootInterpolator(3f)).start()
            }
            false
        }
    }

    // ---------- Komponen ----------

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 16))
        background = GradientDrawable().apply {
            setColor(CARD)
            cornerRadius = dp(ctx, 20).toFloat()
            setStroke(dp(ctx, 1), CARD_STROKE)
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(ctx, 6) }
    }

    fun sectionTitle(ctx: Context, title: String): TextView = TextView(ctx).apply {
        text = title.uppercase()
        textSize = 12f
        letterSpacing = 0.12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(PURPLE_LIGHT)
        setPadding(dp(ctx, 4), dp(ctx, 18), 0, dp(ctx, 8))
    }

    fun mutedLabel(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 12f
        setTextColor(TEXT_MUTED)
        setPadding(0, dp(ctx, 12), 0, 0)
    }

    fun styleEdit(et: EditText) {
        et.setTextColor(TEXT)
        et.setHintTextColor(TEXT_MUTED)
        et.textSize = 16f
        et.backgroundTintList = ColorStateList.valueOf(PURPLE)
    }

    fun styleCheckBox(cb: CheckBox) {
        cb.setTextColor(TEXT)
        cb.buttonTintList = ColorStateList.valueOf(PURPLE_LIGHT)
    }

    fun darkAdapter(ctx: Context, items: Array<String>): ArrayAdapter<String> {
        val a = object : ArrayAdapter<String>(ctx, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply { setTextColor(TEXT) }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(TEXT)
                    setBackgroundColor(Color.parseColor("#1E1033"))
                    setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
                }
        }
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        return a
    }

    // ---------- Pemilih game ----------

    /** Kartu kecil berisi ikon + nama game. isAdd = true untuk tombol "+ Tambah". */
    fun gameChip(ctx: Context, icon: Drawable?, label: String, selected: Boolean, isAdd: Boolean = false): LinearLayout {
        val c = LinearLayout(ctx)
        c.orientation = LinearLayout.VERTICAL
        c.gravity = Gravity.CENTER_HORIZONTAL
        c.setPadding(dp(ctx, 8), dp(ctx, 10), dp(ctx, 8), dp(ctx, 8))
        c.background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 16).toFloat()
            setColor(if (selected) Color.parseColor("#3A1B6B") else CARD)
            setStroke(dp(ctx, if (selected) 2 else 1), if (selected) PURPLE_LIGHT else CARD_STROKE)
        }
        c.layoutParams = LinearLayout.LayoutParams(dp(ctx, 78), ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { rightMargin = dp(ctx, 10) }

        val box = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44))
        if (isAdd) {
            val plus = TextView(ctx)
            plus.text = "+"
            plus.textSize = 28f
            plus.gravity = Gravity.CENTER
            plus.setTextColor(PURPLE_LIGHT)
            plus.layoutParams = box
            c.addView(plus)
        } else {
            val img = ImageView(ctx)
            img.setImageDrawable(icon ?: ctx.getDrawable(android.R.drawable.sym_def_app_icon))
            img.layoutParams = box
            c.addView(img)
        }
        val tv = TextView(ctx)
        tv.text = label
        tv.textSize = 11f
        tv.maxLines = 1
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.gravity = Gravity.CENTER
        tv.setTextColor(if (selected) Color.WHITE else TEXT_MUTED)
        tv.setPadding(0, dp(ctx, 6), 0, 0)
        c.addView(tv)
        pressAnim(c)
        return c
    }

    // ---------- Animasi masuk ----------

    /** Setiap anak langsung muncul bergantian: memudar masuk sambil naik. */
    fun entrance(root: ViewGroup) {
        val d = dp(root.context, 28).toFloat()
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            v.alpha = 0f
            v.translationY = d
        }
        root.post {
            for (i in 0 until root.childCount) {
                root.getChildAt(i).animate()
                    .alpha(1f).translationY(0f)
                    .setStartDelay(i * 60L).setDuration(380)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
    }
}
