package com.focusscalpel.app.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.focusscalpel.app.data.InspectedNodeSnapshot

/**
 * Lightweight, native-View WindowManager overlay manager (zero Compose overhead inside AccessibilityService).
 * Prefers TYPE_ACCESSIBILITY_OVERLAY so banners work reliably even without SYSTEM_ALERT_WINDOW.
 */
class ShieldOverlayManager(private val service: AccessibilityService) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var bannerView: View? = null
    private var intentView: View? = null
    private var inspectorView: View? = null
    private var inspectorText: TextView? = null
    private var dismissBannerRunnable: Runnable? = null
    private var intentCountdownRunnable: Runnable? = null

    private fun overlayWindowType(): Int {
        return WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    }

    private fun canShowFallbackOverlay(): Boolean = Settings.canDrawOverlays(service)

    /** Displays a crisp 1.5-second dark-mode Focus Shield or Tamper banner. */
    fun showShieldBanner(
        title: String,
        subtitle: String,
        accentColorHex: Int = COLOR_EMERALD,
        durationMs: Long = 1_550L
    ) {
        mainHandler.post {
            dismissBannerImmediate()
            val container = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(42, 28, 42, 28)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 36f
                    setColor(COLOR_SLATE_ALPHA)
                    setStroke(3, accentColorHex)
                }
                elevation = 16f
            }
            val titleView = TextView(service).apply {
                text = title
                setTextColor(accentColorHex)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
            }
            val subtitleView = TextView(service).apply {
                text = subtitle
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = 12f
                setPadding(0, 6, 0, 0)
            }
            container.addView(titleView)
            container.addView(subtitleView)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 140
            }

            try {
                windowManager.addView(container, params)
                bannerView = container
                val runnable = Runnable { dismissBannerImmediate() }
                dismissBannerRunnable = runnable
                mainHandler.postDelayed(runnable, durationMs)
            } catch (_: Exception) {
                if (canShowFallbackOverlay()) {
                    try {
                        params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        windowManager.addView(container, params)
                        bannerView = container
                        val runnable = Runnable { dismissBannerImmediate() }
                        dismissBannerRunnable = runnable
                        mainHandler.postDelayed(runnable, durationMs)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /** Optional 5-second breathing / Intent Check overlay before entering selected apps. */
    fun showIntentPauseOverlay(
        appLabel: String,
        onConfirmIntent: () -> Unit,
        onExitHome: () -> Unit
    ) {
        mainHandler.post {
            if (intentView != null) return@post

            val root = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(72, 96, 72, 96)
                setBackgroundColor(COLOR_OLED_OVERLAY)
                isClickable = true
            }

            val badge = TextView(service).apply {
                text = "FOCUSSCALPEL • INTENT CHECK"
                setTextColor(COLOR_CYAN)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
            }
            val prompt = TextView(service).apply {
                text = "What are you opening $appLabel to find?"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, 32, 0, 20)
            }
            val timerText = TextView(service).apply {
                text = "Take a breath… 5s"
                setTextColor(COLOR_TEXT_MUTED)
                textSize = 15f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 48)
            }

            val confirmBtn = Button(service).apply {
                text = "Wait 5s…"
                isEnabled = false
                alpha = 0.5f
                setTextColor(COLOR_OLED)
                background = roundedBg(COLOR_EMERALD, 28f)
                setPadding(48, 28, 48, 28)
                setOnClickListener {
                    dismissIntentOverlay()
                    onConfirmIntent()
                }
            }

            val exitBtn = Button(service).apply {
                text = "Close & Return Home"
                setTextColor(COLOR_TEXT_PRIMARY)
                background = roundedBg(COLOR_SLATE, 28f, strokeColor = COLOR_RED)
                setPadding(48, 24, 48, 24)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 28 }
                layoutParams = lp
                setOnClickListener {
                    dismissIntentOverlay()
                    onExitHome()
                }
            }

            root.addView(badge)
            root.addView(prompt)
            root.addView(timerText)
            root.addView(confirmBtn)
            root.addView(exitBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )

            try {
                windowManager.addView(root, params)
                intentView = root
            } catch (_: Exception) {
                return@post
            }

            var remaining = 5
            val tick = object : Runnable {
                override fun run() {
                    if (intentView == null) return
                    if (remaining <= 0) {
                        timerText.text = "Ready. Grants a 15-min mindful session."
                        confirmBtn.isEnabled = true
                        confirmBtn.alpha = 1f
                        confirmBtn.text = "Proceed with Intent (15m)"
                    } else {
                        timerText.text = "Take a breath… ${remaining}s"
                        confirmBtn.text = "Wait ${remaining}s…"
                        remaining--
                        mainHandler.postDelayed(this, 1_000L)
                    }
                }
            }
            intentCountdownRunnable = tick
            mainHandler.post(tick)
        }
    }

    fun dismissIntentOverlay() {
        mainHandler.post {
            intentCountdownRunnable?.let { mainHandler.removeCallbacks(it) }
            intentCountdownRunnable = null
            intentView?.let {
                runCatching { windowManager.removeView(it) }
            }
            intentView = null
        }
    }

    /** Optional draggable floating Live Node Inspector Pill for building custom rules in seconds. */
    @SuppressLint("ClickableViewAccessibility")
    fun updateInspectorPill(enabled: Boolean, node: InspectedNodeSnapshot?) {
        mainHandler.post {
            if (!enabled) {
                dismissInspectorPill()
                return@post
            }
            if (inspectorView == null) {
                val pill = LinearLayout(service).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(24, 14, 24, 14)
                    background = roundedBg(COLOR_SLATE_ALPHA, 30f, strokeColor = COLOR_CYAN)
                    elevation = 14f
                }
                val label = TextView(service).apply {
                    text = "INSPECTOR • Tap to copy"
                    setTextColor(COLOR_CYAN)
                    textSize = 10f
                    typeface = Typeface.MONOSPACE
                }
                val info = TextView(service).apply {
                    text = "Waiting for node…"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    textSize = 10f
                    typeface = Typeface.MONOSPACE
                    maxLines = 3
                }
                pill.addView(label)
                pill.addView(info)

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = 24
                    y = 340
                }

                var initX = 0
                var initY = 0
                var touchX = 0f
                var touchY = 0f
                var moved = false
                pill.setOnTouchListener { _, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            initX = params.x
                            initY = params.y
                            touchX = event.rawX
                            touchY = event.rawY
                            moved = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = (event.rawX - touchX).toInt()
                            val dy = (event.rawY - touchY).toInt()
                            if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                            params.x = initX + dx
                            params.y = initY + dy
                            runCatching { windowManager.updateViewLayout(pill, params) }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (!moved) {
                                val textToCopy = info.text?.toString().orEmpty()
                                val cb = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cb?.setPrimaryClip(ClipData.newPlainText("FocusScalpel Node", textToCopy))
                                showShieldBanner(
                                    "Node Copied",
                                    "Paste into Scalpel → Custom Rules",
                                    accentColorHex = COLOR_CYAN,
                                    durationMs = 1_100L
                                )
                            }
                            true
                        }
                        else -> false
                    }
                }

                try {
                    windowManager.addView(pill, params)
                    inspectorView = pill
                    inspectorText = info
                } catch (_: Exception) {
                    return@post
                }
            }

            if (node != null) {
                val shortId = node.viewId.substringAfter(":id/", node.viewId).ifBlank { "(no id)" }
                val desc = node.contentDescription.ifBlank { node.text }.take(34)
                inspectorText?.text = "${node.packageName}\nid: $shortId\n${if (desc.isNotEmpty()) "txt: $desc" else "sel: ${node.isSelected}"}"
            }
        }
    }

    private var windDownView: View? = null

    /** Displays a non-blocking, touch-through warm dim veil during Evening Wind-Down bedtime window. */
    fun updateWindDownDimCue(active: Boolean) {
        mainHandler.post {
            if (!active) {
                windDownView?.let { runCatching { windowManager.removeView(it) } }
                windDownView = null
                return@post
            }
            if (windDownView != null) return@post
            val veil = View(service).apply {
                setBackgroundColor(Color.parseColor("#3D0A0C12"))
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            try {
                windowManager.addView(veil, params)
                windDownView = veil
            } catch (_: Exception) {
            }
        }
    }

    /** Adaptive Friction Gradient overlay: 5s or 15s pause with optional 30-min lockout button. */
    fun showFrictionPauseOverlay(
        platform: String,
        seconds: Int,
        offerLockout: Boolean,
        onContinue: () -> Unit,
        onLockout30m: () -> Unit,
        onExitHome: () -> Unit
    ) {
        mainHandler.post {
            if (intentView != null) return@post

            val root = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(72, 96, 72, 96)
                setBackgroundColor(COLOR_OLED_OVERLAY)
                isClickable = true
            }
            val badge = TextView(service).apply {
                text = "FRICTION GRADIENT • ${platform.uppercase()}"
                setTextColor(COLOR_AMBER)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
            }
            val heading = TextView(service).apply {
                text = if (offerLockout) "Multiple redirects detected.\nTake a slow breath." else "Redirected back to safety.\nPause before continuing."
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, 28, 0, 18)
            }
            val timer = TextView(service).apply {
                text = "Resuming in ${seconds}s…"
                setTextColor(COLOR_AMBER)
                textSize = 15f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 40)
            }
            val continueBtn = Button(service).apply {
                text = "Wait ${seconds}s…"
                isEnabled = false
                alpha = 0.45f
                setTextColor(COLOR_OLED)
                background = roundedBg(COLOR_EMERALD, 28f)
                setPadding(44, 24, 44, 24)
                setOnClickListener {
                    dismissIntentOverlay()
                    onContinue()
                }
            }
            root.addView(badge)
            root.addView(heading)
            root.addView(timer)
            root.addView(continueBtn)

            if (offerLockout) {
                val lockoutBtn = Button(service).apply {
                    text = "Enable 30-Min Lockout"
                    setTextColor(COLOR_OLED)
                    background = roundedBg(COLOR_AMBER, 28f)
                    setPadding(44, 24, 44, 24)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 24 }
                    setOnClickListener {
                        dismissIntentOverlay()
                        onLockout30m()
                    }
                }
                root.addView(lockoutBtn)
            }

            val exitBtn = Button(service).apply {
                text = "Return Home"
                setTextColor(COLOR_TEXT_PRIMARY)
                background = roundedBg(COLOR_SLATE, 28f, strokeColor = COLOR_RED)
                setPadding(44, 22, 44, 22)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 24 }
                setOnClickListener {
                    dismissIntentOverlay()
                    onExitHome()
                }
            }
            root.addView(exitBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            try {
                windowManager.addView(root, params)
                intentView = root
            } catch (_: Exception) {
                return@post
            }

            var remaining = seconds
            val tick = object : Runnable {
                override fun run() {
                    if (intentView == null) return
                    if (remaining <= 0) {
                        timer.text = "Pause complete."
                        continueBtn.isEnabled = true
                        continueBtn.alpha = 1f
                        continueBtn.text = "Continue"
                    } else {
                        timer.text = "Resuming in ${remaining}s…"
                        continueBtn.text = "Wait ${remaining}s…"
                        remaining--
                        mainHandler.postDelayed(this, 1_000L)
                    }
                }
            }
            intentCountdownRunnable = tick
            mainHandler.post(tick)
        }
    }

    fun dismissBlockingOverlays() {
        mainHandler.post {
            dismissBannerImmediate()
            dismissIntentOverlay()
            windDownView?.let { runCatching { windowManager.removeView(it) } }
            windDownView = null
        }
    }

    fun dismissAll() {
        mainHandler.post {
            dismissBannerImmediate()
            dismissIntentOverlay()
            dismissInspectorPill()
            windDownView?.let { runCatching { windowManager.removeView(it) } }
            windDownView = null
        }
    }

    private fun dismissBannerImmediate() {
        dismissBannerRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissBannerRunnable = null
        bannerView?.let { runCatching { windowManager.removeView(it) } }
        bannerView = null
    }

    private fun dismissInspectorPill() {
        inspectorView?.let { runCatching { windowManager.removeView(it) } }
        inspectorView = null
        inspectorText = null
    }

    private fun roundedBg(fillColor: Int, radius: Float, strokeColor: Int = Color.TRANSPARENT): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fillColor)
            if (strokeColor != Color.TRANSPARENT) setStroke(2, strokeColor)
        }
    }

    companion object {
        val COLOR_OLED = Color.parseColor("#07090C")
        val COLOR_OLED_OVERLAY = Color.parseColor("#EE07090C")
        val COLOR_SLATE = Color.parseColor("#11161D")
        val COLOR_SLATE_ALPHA = Color.parseColor("#EB11161D")
        val COLOR_EMERALD = Color.parseColor("#00E676")
        val COLOR_CYAN = Color.parseColor("#00E5FF")
        val COLOR_AMBER = Color.parseColor("#FFB300")
        val COLOR_RED = Color.parseColor("#FF3D57")
        val COLOR_TEXT_PRIMARY = Color.parseColor("#F1F5F9")
        val COLOR_TEXT_MUTED = Color.parseColor("#94A3B8")
    }
}
