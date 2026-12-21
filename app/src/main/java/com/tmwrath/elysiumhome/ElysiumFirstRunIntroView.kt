package com.tmwrath.elysiumhome

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class ElysiumFirstRunIntroView(
    context: Context,
    /**
     * Called synchronously the moment the final page is confirmed, BEFORE the exit fade starts.
     * The chosen home style must be committed and the first Home hierarchy built here, while the
     * intro is still opaque — otherwise the fade reveals a home built for the wrong mode.
     */
    private val onModeCommit: (String) -> Unit,
    /** Called after the exit fade ends; the host removes this view and restores chrome. */
    private val onDismissed: () -> Unit,
) : FrameLayout(context) {
    private val ink = Color.BLACK
    private val silver = Color.rgb(132, 136, 145)
    private val coolWhite = Color.rgb(218, 220, 224)
    private val silverMuted = Color.rgb(88, 92, 100)
    private val session = ElysiumIntroSession()
    private val stage = FrameLayout(context)
    private val dots = LinearLayout(context)
    private val next = TextView(context)
    private var modeCards = listOf<Pair<String, View>>()

    init {
        setBackgroundColor(ink)
        isClickable = true
        clipChildren = false

        addView(stage, LayoutParams(-1, -1).apply {
            leftMargin = dp(34); rightMargin = dp(34); topMargin = dp(76); bottomMargin = dp(178)
        })

        dots.orientation = LinearLayout.HORIZONTAL
        dots.gravity = Gravity.CENTER
        addView(dots, LayoutParams(-1, dp(24), Gravity.BOTTOM).apply { bottomMargin = dp(116) })

        next.apply {
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(silver)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.16f
            background = GradientDrawable().apply {
                setColor(Color.argb(3, 255, 255, 255))
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.argb(48, 199, 202, 210))
            }
            setOnClickListener { advance() }
        }
        addView(next, LayoutParams(-1, dp(56), Gravity.BOTTOM).apply {
            leftMargin = dp(34); rightMargin = dp(34); bottomMargin = dp(42)
        })
        renderPage(initial = true)
    }

    private fun renderPage(initial: Boolean = false) {
        val pageIndex = session.pageIndex
        val page = ElysiumFirstRunIntro.pages[pageIndex]
        modeCards = emptyList()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER

            if (page.artwork == ElysiumIntroArtwork.ELYSIUM_LOGO) {
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.elysium_intro_logo)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    contentDescription = "Elysium Home logo"
                    adjustViewBounds = true
                }, LinearLayout.LayoutParams(-1, dp(210)).apply {
                    bottomMargin = dp(22)
                })
            }

            if (page.symbol.isNotEmpty()) {
                addView(TextView(context).apply {
                    text = page.symbol
                    gravity = Gravity.CENTER
                    textSize = 78f
                    setTextColor(silver)
                    typeface = Typeface.create("serif", Typeface.NORMAL)
                    setShadowLayer(dp(10).toFloat(), 0f, 0f, Color.argb(32, 199, 202, 210))
                    setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                }, LinearLayout.LayoutParams(-1, dp(150)))
            }
            addView(TextView(context).apply {
                text = page.title
                gravity = Gravity.CENTER
                textSize = if (ElysiumFirstRunIntro.isFinalPage(pageIndex)) 43f else 30f
                setTextColor(coolWhite)
                typeface = Typeface.create("serif", Typeface.NORMAL)
                setPadding(0, if (page.symbol.isEmpty()) 0 else dp(30), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
            if (page.body.isNotEmpty()) {
                addView(TextView(context).apply {
                    text = page.body
                    gravity = Gravity.CENTER
                    textSize = 16f
                    setTextColor(silverMuted)
                    setLineSpacing(0f, 1.18f)
                    setPadding(dp(10), dp(20), dp(10), 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            if (page.artwork == ElysiumIntroArtwork.MODE_SELECTION) {
                val simple = modeChoice("Simple", "Clock, search, folders, and a clean text-only app list.", ElysiumFirstRunIntro.MODE_SIMPLE)
                val normal = modeChoice("Normal", "The complete Elysium home with widgets, dock, gestures, workspaces, and Sideblade.", ElysiumFirstRunIntro.MODE_NORMAL)
                modeCards = listOf(ElysiumFirstRunIntro.MODE_SIMPLE to simple, ElysiumFirstRunIntro.MODE_NORMAL to normal)
                addView(simple, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28) })
                addView(normal, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            }
        }
        content.alpha = 0f
        content.translationX = if (initial) dp(22).toFloat() else dp(54).toFloat()
        content.scaleX = 0.97f
        content.scaleY = 0.97f
        stage.removeAllViews()
        stage.addView(content, LayoutParams(-1, -1))
        content.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
            .setDuration(620L).setInterpolator(DecelerateInterpolator()).start()

        dots.removeAllViews()
        ElysiumFirstRunIntro.pages.indices.forEach { index ->
            dots.addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (index == pageIndex) silver else Color.rgb(30, 31, 35))
                }
            }, LinearLayout.LayoutParams(dp(if (index == pageIndex) 9 else 7), dp(if (index == pageIndex) 9 else 7)).apply {
                leftMargin = dp(5); rightMargin = dp(5)
            })
        }
        next.text = if (ElysiumFirstRunIntro.isFinalPage(pageIndex)) "Enter Elysium" else "Continue"
        refreshNextButton()
    }

    private fun modeCardBackground(selected: Boolean): GradientDrawable = GradientDrawable().apply {
        setColor(if (selected) Color.rgb(18, 19, 22) else Color.rgb(8, 9, 11))
        cornerRadius = dp(18).toFloat()
        setStroke(dp(if (selected) 2 else 1), if (selected) coolWhite else Color.argb(52, 199, 202, 210))
    }

    private fun refreshNextButton() {
        next.isEnabled = !ElysiumFirstRunIntro.isFinalPage(session.pageIndex) || session.selectedMode != null
        next.alpha = if (next.isEnabled) 1f else 0.38f
    }

    /** In-place selection refresh: card highlights + CTA state, with no page rebuild or animation. */
    private fun refreshModeSelection() {
        modeCards.forEach { (mode, card) -> card.background = modeCardBackground(session.selectedMode == mode) }
        refreshNextButton()
    }

    private fun modeChoice(title: String, body: String, mode: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = modeCardBackground(session.selectedMode == mode)
        addView(TextView(context).apply {
            text = title
            textSize = 18f
            setTextColor(coolWhite)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        addView(TextView(context).apply {
            text = body
            textSize = 14f
            setTextColor(silverMuted)
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(7), 0, 0)
        })
        setOnClickListener {
            if (session.selectMode(mode) == ElysiumIntroAction.RefreshModeSelection) refreshModeSelection()
        }
    }

    private fun advance() {
        when (val action = session.advance()) {
            is ElysiumIntroAction.Complete -> {
                isEnabled = false
                // Commit + build Home behind the still-opaque intro, then fade out.
                onModeCommit(action.mode)
                animate().alpha(0f).scaleX(1.035f).scaleY(1.035f).setDuration(540L)
                    .setInterpolator(DecelerateInterpolator()).withEndAction { onDismissed() }.start()
            }
            is ElysiumIntroAction.ShowPage -> {
                stage.animate().alpha(0f).translationX(-dp(48).toFloat()).setDuration(220L).withEndAction {
                    stage.alpha = 1f
                    stage.translationX = 0f
                    renderPage()
                }.start()
            }
            ElysiumIntroAction.RefreshModeSelection, ElysiumIntroAction.Ignored -> Unit
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
