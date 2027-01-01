package io.github.lengsukq.opalcast.ui

import android.content.Context
import android.content.res.ColorStateList
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import io.github.lengsukq.opalcast.R
import io.github.lengsukq.opaldesk.l10n.packString
import io.github.lengsukq.opaldesk.window.BitrateSteps

/** The home and session surfaces have different persistence owners. Only the callback may apply a change. */
internal class CastBitrateControl(
    context: Context, pal: OpalCastPalette, initial: Int, private val onCommit: (Int) -> Unit,
) : LinearLayout(context) {
    private var committed = initial
    private var manual = initial.takeIf { it > 0 } ?: BitrateSteps.INITIAL_MANUAL
    private var rates = BitrateSteps.choices(manual)
    private val title = context.packString(R.string.setting_bitrate)
    private val auto = Switch(context).apply {
        textSize = 15f
        minHeight = OpalCastTheme.dp(context, 48)
        setTextColor(pal.inkPrimary)
    }
    private val slider = object : SeekBar(context) {
        var cancelled = false
        override fun onTouchEvent(event: MotionEvent): Boolean {
            cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
            return super.onTouchEvent(event)
        }
    }.apply {
        progressTintList = ColorStateList.valueOf(pal.accent)
        thumbTintList = progressTintList
        keyProgressIncrement = 1
    }

    private val amount = android.widget.TextView(context).apply {
        textSize = 14f
        setTextColor(pal.inkSecondary)
        gravity = android.view.Gravity.END
    }

    init {
        orientation = VERTICAL
        addView(auto, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        addView(amount, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        addView(slider, LayoutParams.MATCH_PARENT, OpalCastTheme.dp(context, 48))
        render()
        auto.setOnClickListener { commit(if (auto.isChecked) 0 else manual) }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            var start: Int? = null
            override fun onStartTrackingTouch(bar: SeekBar) { start = committed }
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (start != null) label(rates[progress]) else commit(rates[progress])
            }
            override fun onStopTrackingTouch(bar: SeekBar) {
                if (slider.cancelled || start != committed) render() else commit(rates[bar.progress])
                start = null
            }
        })
    }

    private fun commit(rate: Int) {
        val changed = committed != rate
        committed = rate
        render()
        if (changed) onCommit(rate)
    }

    fun bind(rate: Int) {
        if (rate == committed) return
        committed = rate
        render()
    }

    private fun label(rate: Int) {
        val value = if (rate == 0) context.packString(R.string.workspace_auto) else BitrateSteps.label(rate)
        auto.text = "$title · " + context.packString(R.string.workspace_auto)
        slider.contentDescription = "$title $value"
        if (Build.VERSION.SDK_INT >= 30) slider.stateDescription = value
        if (rate > 0) amount.text = context.packString(R.string.setting_manual) + "   " + value
    }

    private fun render() {
        if (committed > 0) manual = committed
        rates = BitrateSteps.choices(manual)
        auto.isChecked = committed == 0
        slider.visibility = if (committed == 0) View.GONE else View.VISIBLE
        amount.visibility = slider.visibility
        slider.max = rates.lastIndex
        slider.progress = rates.indexOf(manual)
        label(committed)
    }
}
