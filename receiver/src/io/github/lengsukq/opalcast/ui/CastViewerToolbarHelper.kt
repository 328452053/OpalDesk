package io.github.lengsukq.opalcast.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import io.github.lengsukq.opalcast.R
import io.github.lengsukq.opalcast.compat.AndroidApiCompat
import io.github.lengsukq.opalcast.net.OpalCastClient
import io.github.lengsukq.opalcast.prefs.ReceiverPrefs

internal data class CastViewerChromeViews(
    val collapsedHandle: TextView,
    val expandedToolbar: LinearLayout,
    val panel: ScrollView,
    val performanceBtn: TextView,
    val updateImeLabel: (String) -> Unit,
    val resetSecondaryControls: () -> Unit,
    val statusLabel: TextView,
    val modeBtn: TextView,
    val compactMode: TextView,
    val floatMirrorBtn: TextView,
    val bitrateBtn: TextView,
    val bitratePickerBar: HorizontalScrollView,
    val blackoutBtn: TextView,
    val imeBtn: TextView,
    val micBtn: TextView,
    val camBtn: TextView,
    val flipCamBtn: TextView,
    val fullscreenExitChip: TextView,
    val composingPill: TextView,
    val overlayCard: LinearLayout,
    val overlayTitle: TextView,
    val overlaySubtitle: TextView,
    val overlayRetryBtn: TextView,
)

internal data class CastViewerToolbarCallbacks(
    val onScheduleAutoCollapse: (Long) -> Unit,
    val onPanelOpened: () -> Unit,
    val onExpandToolbar: () -> Unit,
    val onCollapseToolbar: () -> Unit,
    val onBack: () -> Unit,
    val onHome: () -> Unit,
    val onToggleDisplayMode: () -> Unit,
    val onPopOutMirror: () -> Unit,
    val onSelectBitrateKbps: (Int) -> Unit,
    val onToggleBlackout: () -> Unit,
    val onToggleIme: () -> Unit,
    val onToggleMic: () -> Unit,
    val onToggleCamera: () -> Unit,
    val onFlipCamera: () -> Unit,
    val onOpenAppPicker: () -> Unit,
    val onRefreshKeyFrame: () -> Unit,
    val onTogglePerformance: () -> Unit,
    val onDisconnect: () -> Unit,
    val onExitFullscreen: () -> Unit,
    val onRetryConnect: () -> Unit,
)

/**
 * Pure Framework Views fullscreen toolbar, overlay card, and status state helper for [CastViewerActivity].
 */
internal object CastViewerToolbarHelper {
    fun attachChromeViews(
        activity: Activity,
        rootFrame: FrameLayout,
        initialPeerName: String,
        callbacks: CastViewerToolbarCallbacks,
    ): CastViewerChromeViews {
        val pal = OpalCastTheme.resolve(activity)
        val dp = { v: Int -> OpalCastTheme.dp(activity, v) }

        val collapsedHandle = TextView(activity).apply {
            minHeight = dp(48)
            text = activity.getString(R.string.viewer_toolbar_handle)
            setTextColor(0xE6E0FBF5.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = OpalCastTheme.roundedDrawable(activity, 0xCC171E29.toInt(), 99, 0x9952637C.toInt(), 1f)
            setPadding(dp(14), dp(5), dp(14), dp(5))
            visibility = View.GONE
            isFocusable = true
            setOnClickListener { callbacks.onExpandToolbar() }
        }

        val dragGrip = TextView(activity).apply {
            text = "⠿"
            setTextColor(0xFFE6FFFA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            contentDescription = activity.getString(R.string.viewer_drag_toolbar)
            minHeight = dp(48)
            setPadding(dp(3), dp(4), dp(3), dp(4))
        }
        rootFrame.addView(
            collapsedHandle,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply { topMargin = dp(10) },
        )

        val barInner = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        barInner.addView(dragGrip)

        val statusLabel = TextView(activity).apply {
            text = initialPeerName
            setTextColor(0xFFF0FDF9.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(4), 0, dp(8), 0)
        }


        fun addToolChip(
            label: String,
            tintBg: Int = 0x1FFFFFFF,
            tintText: Int = 0xFFE8EDF5.toInt(),
            parent: LinearLayout = barInner,
            onClick: () -> Unit,
        ): TextView {
            val tv = TextView(activity).apply {
                text = label
                setTextColor(tintText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                background = OpalCastTheme.roundedDrawable(activity, tintBg, 10, 0x2EFFFFFF, 0.8f)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                minHeight = dp(48)
                isFocusable = true
                setOnFocusChangeListener { _, focused ->
                    background = OpalCastTheme.roundedDrawable(activity, tintBg, 10, if (focused) 0xFF91ACED.toInt() else 0x2EFFFFFF, if (focused) 2f else 0.8f)
                    if (focused) callbacks.onScheduleAutoCollapse(60_000L)
                }
                setOnClickListener {
                    callbacks.onScheduleAutoCollapse(5_000L)
                    onClick()
                }
            }
            parent.addView(
                tv,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(3)
                },
            )
            return tv
        }

        val zh = activity.resources.configuration.locale.language == "zh"
        val extraControls = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        val panel = ScrollView(activity).apply {
            visibility = View.GONE
            addView(extraControls)
        }
        val expandedToolbar = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            background = OpalCastTheme.roundedDrawable(activity, 0xF2171E29.toInt(), 16, 0x9952637C.toInt(), 1f)
            addView(barInner)
            addView(panel, LinearLayout.LayoutParams(dp(344), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        rootFrame.addView(expandedToolbar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply { topMargin = dp(14); leftMargin = dp(8); rightMargin = dp(8); bottomMargin = dp(8) })

        lateinit var bitratePickerBar: HorizontalScrollView
        lateinit var moreChip: TextView
        var compact = false
        fun label(button: TextView, full: String, icon: String) {
            button.contentDescription = full
            if (android.os.Build.VERSION.SDK_INT >= 26) button.tooltipText = full
            button.text = if (compact) icon else full
        }
        val shield = View(activity).apply {
            visibility = View.GONE
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnGenericMotionListener { _, _ -> true }
        }
        rootFrame.addView(shield, rootFrame.indexOfChild(expandedToolbar))

        fun resetSecondaryControls() {
            val hadFocus = panel.hasFocus()
            panel.visibility = View.GONE
            moreChip.isSelected = false
            shield.visibility = View.GONE
            label(moreChip, activity.getString(R.string.workspace_more_controls), "•••")
            bitratePickerBar.visibility = View.GONE
            if (hadFocus) moreChip.requestFocus()
            callbacks.onScheduleAutoCollapse(5_000L)
        }

        shield.setOnClickListener { resetSecondaryControls() }
        val collapse = addToolChip(activity.getString(R.string.viewer_chip_collapse), onClick = callbacks.onCollapseToolbar)
        val back = addToolChip(if (zh) "远端返回" else "Remote back", onClick = callbacks.onBack)
        val home = addToolChip(activity.getString(R.string.common_home), onClick = callbacks.onHome)
        val imeBtn = addToolChip(activity.getString(R.string.viewer_chip_keyboard), onClick = callbacks.onToggleIme)
        val modeBtn = addToolChip(activity.getString(R.string.viewer_chip_to_mirror), onClick = callbacks.onToggleDisplayMode)
        moreChip = addToolChip(activity.getString(R.string.workspace_more_controls)) {
            if (panel.visibility == View.VISIBLE) {
                resetSecondaryControls()
            } else {
                callbacks.onPanelOpened()
                panel.visibility = View.VISIBLE
                panel.scrollTo(0, 0)
                moreChip.isSelected = true
                shield.visibility = View.VISIBLE
                label(moreChip, activity.getString(R.string.workspace_fewer_controls), "•••")
            }
        }
        val end = addToolChip(if (zh) "结束投屏" else "End cast",
            tintBg = 0x38EF4444, tintText = 0xFFFCA5A5.toInt(), onClick = callbacks.onDisconnect)

        extraControls.addView(statusLabel)
        fun heading(label: String) {
            extraControls.addView(TextView(activity).apply {
                text = label
                textSize = 12f
                setTextColor(0xFF9FC6D9.toInt())
                setPadding(dp(4), dp(10), 0, dp(4))
            })
        }
        fun pair(): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            extraControls.addView(this, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) })
        }
        fun tool(row: LinearLayout, id: Int, action: () -> Unit): TextView =
            addToolChip(activity.getString(id), parent = row, onClick = action).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) }
            }

        val compactActions = pair()
        tool(compactActions, R.string.common_home, callbacks.onHome)
        val compactMode = tool(compactActions, R.string.viewer_chip_to_mirror, callbacks.onToggleDisplayMode)

        heading(if (zh) "显示与画质" else "Display & quality")
        val display = pair()
        val bitrateBtn = tool(display, R.string.workspace_bitrate_auto) {
            bitratePickerBar.visibility = if (bitratePickerBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val performanceBtn = tool(display, R.string.workspace_performance, callbacks.onTogglePerformance)
        extraControls.addView(TextView(activity).apply {
            text = if (zh) "码率立即生效，并保存为下次投屏的默认值。" else "Bitrate changes apply now and to future casts."
            textSize = 12f
            setTextColor(0xFFB8C2D1.toInt())
            setPadding(dp(6), dp(6), dp(6), dp(4))
        })
        val refresh = pair()
        tool(refresh, R.string.common_refresh, callbacks.onRefreshKeyFrame)
        val fullscreenExitChip = tool(refresh, R.string.viewer_exit_fullscreen, callbacks.onExitFullscreen).apply { visibility = View.GONE }
        heading(if (zh) "音视频" else "Audio & video")
        val av = pair()
        val micBtn = tool(av, R.string.viewer_chip_mic, callbacks.onToggleMic)
        val camBtn = tool(av, R.string.viewer_chip_camera, callbacks.onToggleCamera)
        val flipCamBtn = tool(pair(), R.string.viewer_chip_flip_camera, callbacks.onFlipCamera).apply { visibility = View.GONE }
        heading(if (zh) "应用与窗口" else "Apps & windows")
        val apps = pair()
        tool(apps, R.string.viewer_chip_app_window, callbacks.onOpenAppPicker)
        val floatMirrorBtn = tool(apps, R.string.viewer_chip_float_window, callbacks.onPopOutMirror)
        heading(if (zh) "设备控制" else "Device controls")
        val blackoutBtn = tool(pair(), R.string.viewer_chip_screen_off, callbacks.onToggleBlackout)

        // Keep the full action name available to accessibility even on icon-only phone layouts.
        val icons = mapOf(collapse to "⌃", back to "↩", imeBtn to "⌨", moreChip to "•••", end to "■")
        icons.keys.forEach { it.contentDescription = it.text }
        fun adapt(width: Int) {
            if (width <= 0) return
            val config = activity.resources.configuration
            compact = compactCastToolbar(width / activity.resources.displayMetrics.density, config.fontScale)
            home.visibility = if (compact) View.GONE else View.VISIBLE
            modeBtn.visibility = home.visibility
            compactActions.visibility = if (compact) View.VISIBLE else View.GONE
            val chipWidth = ((width - dp(72)) / 5).coerceIn(dp(32), dp(60))
            icons.keys.forEach { button ->
                button.layoutParams = (button.layoutParams as LinearLayout.LayoutParams).apply {
                    this.width = if (compact) chipWidth else ViewGroup.LayoutParams.WRAP_CONTENT
                }
                val pad = dp(if (compact) 2 else 8)
                button.setPadding(pad, dp(6), pad, dp(6))
                button.textSize = if (compact) 16f else 11.5f
                label(button, button.contentDescription.toString(), icons.getValue(button))
            }
            panel.layoutParams = panel.layoutParams.apply { this.width = minOf(dp(344), (width - dp(24)).coerceAtLeast(1)) }
        }
        rootFrame.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) adapt(right - left)
        }
        adapt(rootFrame.width)

        val bitrateRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = OpalCastTheme.roundedDrawable(activity, 0xE60B1D26.toInt(), 16, 0x552DD4BF, 1f)
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        ReceiverPrefs.BITRATE_PRESETS_KBPS.forEachIndexed { idx, kbps ->
            val tv = TextView(activity).apply {
                tag = kbps
                text = if (kbps == 0) activity.getString(R.string.workspace_auto) else "${kbps / 1000} Mbps"
                setTextColor(0xFFE6FFFA.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                background = OpalCastTheme.roundedDrawable(activity, 0x1FFFFFFF, 10, 0x2EFFFFFF, 0.8f)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                isFocusable = true
                minHeight = dp(48)
                setOnFocusChangeListener { _, focused -> if (focused) callbacks.onScheduleAutoCollapse(60_000L) }
                setOnClickListener {
                    callbacks.onScheduleAutoCollapse(5_000L)
                    bitratePickerBar.visibility = View.GONE
                    callbacks.onSelectBitrateKbps(kbps)
                }
            }
            bitrateRow.addView(
                tv,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) leftMargin = dp(6)
                },
            )
        }
        bitratePickerBar = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(bitrateRow)
        }
        extraControls.addView(bitratePickerBar, extraControls.indexOfChild(display) + 1)
        bitratePickerBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val selected = (0 until bitrateRow.childCount).map { bitrateRow.getChildAt(it) }.firstOrNull { it.isSelected }
            if (selected != null) bitratePickerBar.scrollTo(
                (selected.left - (bitratePickerBar.width - selected.width) / 2).coerceAtLeast(0), 0,
            )
        }

        var relativeX = .5f
        var relativeY = 0f
        var safeTop = dp(14)
        fun applyPosition() {
            fun place(view: View) {
                if (view.width <= 0 || view.height <= 0) return
                val travelX = (rootFrame.width - view.width - dp(16)).coerceAtLeast(0)
                val travelY = (rootFrame.height - view.height - safeTop - dp(8)).coerceAtLeast(0)
                view.translationX = dp(8) + travelX * relativeX - view.left
                view.translationY = safeTop + travelY * relativeY - view.top
            }
            place(expandedToolbar)
            place(collapsedHandle)
        }
        listOf(rootFrame, expandedToolbar, collapsedHandle, bitratePickerBar).forEach { view ->
            view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPosition() }
        }
        var lastX = 0f
        var lastY = 0f
        var pointerId = -1
        dragGrip.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointerId = event.getPointerId(0)
                    lastX = event.rawX
                    lastY = event.rawY
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    callbacks.onScheduleAutoCollapse(60_000L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.getPointerId(0) == pointerId) {
                        val travelX = rootFrame.width - expandedToolbar.width - dp(16)
                        val travelY = rootFrame.height - expandedToolbar.height - safeTop - dp(8)
                        if (travelX > 0) relativeX = (relativeX + (event.rawX - lastX) / travelX).coerceIn(0f, 1f)
                        if (travelY > 0) relativeY = (relativeY + (event.rawY - lastY) / travelY).coerceIn(0f, 1f)
                        lastX = event.rawX; lastY = event.rawY
                        applyPosition()
                        callbacks.onScheduleAutoCollapse(60_000L)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                    pointerId = -1
                    view.parent.requestDisallowInterceptTouchEvent(false)
                    callbacks.onScheduleAutoCollapse(5_000L)
                    true
                }
                else -> true
            }
        }

        val composingPill = TextView(activity).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = OpalCastTheme.roundedDrawable(activity, 0xE60D9488.toInt(), 12, 0x66FFFFFF, 1f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            visibility = View.GONE
        }
        rootFrame.addView(
            composingPill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply { bottomMargin = dp(18) },
        )

        val overlayCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = OpalCastTheme.roundedDrawable(activity, 0xEB232B38.toInt(), 20, 0xFF52637C.toInt(), 1.1f)
            setPadding(dp(24), dp(22), dp(24), dp(22))
        }
        val overlayTitle = TextView(activity).apply {
            text = initialPeerName
            setTextColor(0xFFF0FDF9.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val overlaySubtitle = TextView(activity).apply {
            text = activity.getString(R.string.viewer_connecting_tls)
            setTextColor(0xFFB8C2D1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        val overlayBtnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val overlayRetryBtn = OpalCastTheme.buildPillButton(
            activity,
            activity.getString(R.string.common_reconnect),
            pal.accent,
            Color.WHITE,
        ) { callbacks.onRetryConnect() }.apply { visibility = View.GONE }
        val backBtn = OpalCastTheme.buildPillButton(
            activity,
            activity.getString(R.string.viewer_back_home),
            0x22FFFFFF,
            0xFFE6FFFA.toInt(),
            0x33FFFFFF,
        ) { callbacks.onDisconnect() }
        overlayBtnRow.addView(
            overlayRetryBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(10)
            },
        )
        overlayBtnRow.addView(backBtn)

        overlayCard.addView(overlayTitle)
        overlayCard.addView(
            overlaySubtitle,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
                bottomMargin = dp(16)
            },
        )
        overlayCard.addView(overlayBtnRow)
        rootFrame.addView(
            overlayCard,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )

        AndroidApiCompat.observeTopCutoutInset(rootFrame) { cutoutTop ->
            val topMargin = maxOf(dp(14), cutoutTop + dp(8))
            safeTop = topMargin
            (collapsedHandle.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                if (lp.topMargin != topMargin) {
                    lp.topMargin = topMargin
                    collapsedHandle.layoutParams = lp
                }
            }
            (expandedToolbar.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                if (lp.topMargin != topMargin) {
                    lp.topMargin = topMargin
                    expandedToolbar.layoutParams = lp
                }
            }
            applyPosition()
        }

        return CastViewerChromeViews(
            collapsedHandle = collapsedHandle,
            expandedToolbar = expandedToolbar,
            resetSecondaryControls = ::resetSecondaryControls,
            statusLabel = statusLabel,
            modeBtn = modeBtn,
            compactMode = compactMode,
            panel = panel,
            performanceBtn = performanceBtn,
            updateImeLabel = { label(imeBtn, it, "⌨") },
            floatMirrorBtn = floatMirrorBtn,
            bitrateBtn = bitrateBtn,
            bitratePickerBar = bitratePickerBar,
            blackoutBtn = blackoutBtn,
            imeBtn = imeBtn,
            micBtn = micBtn,
            camBtn = camBtn,
            flipCamBtn = flipCamBtn,
            fullscreenExitChip = fullscreenExitChip,
            composingPill = composingPill,
            overlayCard = overlayCard,
            overlayTitle = overlayTitle,
            overlaySubtitle = overlaySubtitle,
            overlayRetryBtn = overlayRetryBtn,
        )
    }

    fun refreshToolbarStates(
        activity: Activity,
        chrome: CastViewerChromeViews,
        displayMode: Int,
        remoteBlackout: Boolean,
        imeVis: Boolean,
        micEnabled: Boolean,
        cameraEnabled: Boolean,
        bitrateKbps: Int = 0,
    ) {
        val isMirror = (displayMode == OpalCastClient.DISPLAY_MODE_MIRROR)
        chrome.modeBtn.text = activity.getString(if (isMirror) R.string.viewer_chip_to_desktop else R.string.viewer_chip_to_mirror)
        chrome.compactMode.text = chrome.modeBtn.text
        chrome.floatMirrorBtn.visibility = if (isMirror) View.VISIBLE else View.GONE
        chrome.bitrateBtn.text = if (bitrateKbps <= 0) activity.getString(R.string.workspace_bitrate_auto) else activity.getString(R.string.workspace_bitrate_value, bitrateKbps / 1000)
        val presets = chrome.bitratePickerBar.getChildAt(0) as LinearLayout
        for (index in 0 until presets.childCount) {
            val chip = presets.getChildAt(index) as TextView
            chip.isSelected = chip.tag == bitrateKbps
            chip.setTextColor(if (chip.isSelected) 0xFF5EEAD4.toInt() else 0xFFE6FFFA.toInt())
        }
        chrome.bitrateBtn.background = OpalCastTheme.roundedDrawable(
            activity,
            if (bitrateKbps > 0) 0x4514B8A6 else 0x1FFFFFFF,
            10,
            if (bitrateKbps > 0) 0x882DD4BF.toInt() else 0x2EFFFFFF,
            0.8f,
        )
        chrome.blackoutBtn.text = activity.getString(if (remoteBlackout) R.string.viewer_chip_screen_on else R.string.viewer_chip_screen_off)
        chrome.blackoutBtn.background = OpalCastTheme.roundedDrawable(
            activity,
            if (remoteBlackout) 0x45F59E0B else 0x1FFFFFFF,
            10,
            if (remoteBlackout) 0x88F59E0B.toInt() else 0x2EFFFFFF,
            0.8f,
        )
        chrome.updateImeLabel(activity.getString(if (imeVis) R.string.viewer_chip_hide_keyboard else R.string.viewer_chip_keyboard))
        chrome.imeBtn.isSelected = imeVis
        chrome.imeBtn.setTextColor(if (imeVis) 0xFF5EEAD4.toInt() else 0xFFE8EDF5.toInt())
        chrome.micBtn.isSelected = micEnabled
        chrome.camBtn.isSelected = cameraEnabled
        chrome.blackoutBtn.isSelected = remoteBlackout
        chrome.micBtn.text = activity.getString(if (micEnabled) R.string.viewer_chip_mute_mic else R.string.viewer_chip_mic)
        chrome.micBtn.background = OpalCastTheme.roundedDrawable(
            activity,
            if (micEnabled) 0x4514B8A6 else 0x1FFFFFFF,
            10,
            if (micEnabled) 0x882DD4BF.toInt() else 0x2EFFFFFF,
            0.8f,
        )
        chrome.camBtn.text = activity.getString(if (cameraEnabled) R.string.viewer_chip_stop_camera else R.string.viewer_chip_camera)
        chrome.flipCamBtn.visibility = if (cameraEnabled) View.VISIBLE else View.GONE
    }
}
