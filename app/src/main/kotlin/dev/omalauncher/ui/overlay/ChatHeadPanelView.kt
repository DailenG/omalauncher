package dev.omalauncher.ui.overlay

import dev.omalauncher.overlay.ChatHeadStore

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.util.Log
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import dev.omalauncher.Runtime
import dev.omalauncher.ui.KeyboardSink
import dev.omalauncher.wayland.AXIS_SOURCE_FINGER
import dev.omalauncher.wayland.BTN_LEFT
import dev.omalauncher.wayland.SurfaceHit
import dev.omalauncher.wayland.WindowRenderer
import dev.omalauncher.wayland.Geometry
import dev.omalauncher.wayland.XdgToplevel
import kotlin.math.abs
import kotlin.math.hypot

@SuppressLint("ViewConstructor")
class ChatHeadPanelView(
    context: Context,
    private val runtime: Runtime,
    private val onCollapse: () -> Unit,
    private val onFullScreen: (XdgToplevel) -> Unit,
    private val onMoveDelta: (dx: Int, dy: Int) -> Unit,
    private val onResizeDelta: (dw: Int, dh: Int) -> Unit,
    private val onResizeFinished: () -> Unit,
    private val onMoveFinished: () -> Unit,
) : FrameLayout(context),
    dev.omalauncher.ui.WindowDisplay {
    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val main = Handler(Looper.getMainLooper())

    private val titleView: TextView
    private val contentFrame: FrameLayout
    private val textureView: TextureView
    private val emptyBox: LinearLayout
    private val emptyStatus: TextView
    private val emptyAction: TextView
    private val keyboardSink: KeyboardSink

    private var boundWindow: XdgToplevel? = null
    private var renderer: WindowRenderer? = null
    private var textureSurface: Surface? = null
    private var surfaceW = 0
    private var surfaceH = 0
    private var manuallySelected: XdgToplevel? = null

    private val pollRunnable =
        object : Runnable {
            override fun run() {
                refreshBinding()
                adaptToClientMinSize()
                if (isAttachedToWindow) main.postDelayed(this, POLL_MS)
            }
        }

    init {
        background =
            GradientDrawable().apply {
                setColor(0xF50D1117.toInt())
                cornerRadius = 16f * density
                setStroke((1.5f * density).toInt(), 0x8058A6FF.toInt())
            }
        clipToOutline = true
        elevation = 14f * density

        val rootCol =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            }

        val header =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(0xFF161B22.toInt())
                setPadding((12 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (42 * density).toInt())
            }

        titleView =
            TextView(context).apply {
                setTextColor(0xFFE6EDF3.toInt())
                textSize = 13f
                typeface = Typeface.MONOSPACE
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { showWindowPicker(it) }
            }

        val kbBtn =
            headerButton("KB") {
                keyboardSink.toggle()
            }

        val fullBtn =
            headerButton("Full") {
                boundWindow?.let(onFullScreen)
            }

        val collapseBtn =
            headerButton("—") {
                onCollapse()
            }

        header.addView(titleView)
        header.addView(kbBtn)
        header.addView(fullBtn)
        header.addView(collapseBtn)
        attachDragToMove(header)

        contentFrame =
            FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                setBackgroundColor(0xFF0D1117.toInt())
            }

        keyboardSink =
            KeyboardSink(context, runtime.keyboard).apply {
                layoutParams = LayoutParams(1, 1)
            }

        textureView =
            TextureView(context).apply {
                isOpaque = true
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surface: SurfaceTexture,
                            width: Int,
                            height: Int,
                        ) {
                            surfaceW = width
                            surfaceH = height
                            textureSurface?.release()
                            textureSurface = Surface(surface)
                            attachRendererSurface()
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surface: SurfaceTexture,
                            width: Int,
                            height: Int,
                        ) {
                            surfaceW = width
                            surfaceH = height
                            attachRendererSurface()
                        }

                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                            renderer?.detach()
                            textureSurface?.release()
                            textureSurface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                    }
            }
        attachWaylandTouch(textureView)

        emptyBox =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding((20 * density).toInt(), (20 * density).toInt(), (20 * density).toInt(), (20 * density).toInt())
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            }

        emptyStatus =
            TextView(context).apply {
                setTextColor(0xFF8B949E.toInt())
                textSize = 13f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
            }

        emptyAction =
            TextView(context).apply {
                setTextColor(0xFF0D1117.toInt())
                textSize = 13f
                typeface = Typeface.MONOSPACE
                setPadding((16 * density).toInt(), (8 * density).toInt(), (16 * density).toInt(), (8 * density).toInt())
                background =
                    GradientDrawable().apply {
                        setColor(0xFF58A6FF.toInt())
                        cornerRadius = 8f * density
                    }
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.topMargin = (14 * density).toInt()
                layoutParams = lp
                setOnClickListener { runtime.chatHead.launchPinnedApp() }
            }

        emptyBox.addView(emptyStatus)
        emptyBox.addView(emptyAction)

        val resizeGrip =
            TextView(context).apply {
                text = "◢"
                setTextColor(0xB379C0FF.toInt())
                textSize = 14f
                gravity = Gravity.CENTER
                val size = (28 * density).toInt()
                layoutParams = LayoutParams(size, size, Gravity.BOTTOM or Gravity.END)
            }
        attachDragToResize(resizeGrip)

        contentFrame.addView(keyboardSink)
        contentFrame.addView(textureView)
        contentFrame.addView(emptyBox)
        contentFrame.addView(resizeGrip)

        rootCol.addView(header)
        rootCol.addView(contentFrame)
        addView(rootCol)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshBinding()
        main.postDelayed(pollRunnable, POLL_MS)
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(pollRunnable)
        if (keyboardSink.showing) keyboardSink.hide()
        main.removeCallbacks(applySize)
        main.removeCallbacks(adaptSize)
        detachWindow()
        textureSurface?.release()
        textureSurface = null
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && !keyboardSink.showing) {
            onCollapse()
            return true
        }
        if (boundWindow != null && runtime.keyboard.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    fun refreshBinding() {
        val windows = runtime.wm.appWindows.toList()
        val chosen =
            manuallySelected?.takeIf { it in windows }
                ?: windows.lastOrNull { ChatHeadStore.matchesWindow(it.appId, it.title, runtime.chatHead.pinnedApp) }

        if (chosen !== boundWindow) {
            detachWindow()
            if (chosen != null) bindWindow(chosen)
        }

        if (chosen != null) {
            val label = runtime.displayName(chosen.appId, chosen.title).ifBlank { runtime.chatHead.pinnedApp }
            titleView.text = "$label ▾"
            emptyBox.visibility = View.GONE
            textureView.visibility = View.VISIBLE
        } else {
            titleView.text = "${runtime.chatHead.pinnedApp} ▾"
            textureView.visibility = View.INVISIBLE
            emptyBox.visibility = View.VISIBLE
            if (!runtime.linux.running) {
                emptyStatus.text = "Linux session is starting..."
                emptyAction.text = "Start Linux"
            } else {
                emptyStatus.text = "No open window matching '${runtime.chatHead.pinnedApp}'."
                emptyAction.text = "Launch ${runtime.chatHead.pinnedApp}"
            }
        }
    }

    override val displayWindow: XdgToplevel
        get() = boundWindow ?: error("panel has no window")

    private var ownsDisplay = false
    private var configuredW = 0
    private var configuredH = 0
    private var configuredLogicalW = 0
    private var configuredLogicalH = 0
    private var geometryBeforeConfigure: Geometry? = null
    private var lastEvent = "attach"

    private val adaptSize =
        Runnable {
            adaptToClientMinSize()
        }

    private val applySize =
        Runnable {
            val r = renderer ?: return@Runnable
            val w = boundWindow ?: return@Runnable
            val surface = textureSurface ?: return@Runnable
            if (!ownsDisplay || surfaceW <= 0 || surfaceH <= 0) return@Runnable
            val scale = runtime.wm.scale.coerceAtLeast(1)
            val logicalW = (surfaceW / scale).coerceAtLeast(1)
            val logicalH = (surfaceH / scale).coerceAtLeast(1)
            textureView.surfaceTexture?.setDefaultBufferSize(surfaceW, surfaceH)
            r.visibleHeight = surfaceH
            r.attach(surface, surfaceW, surfaceH)
            geometryBeforeConfigure = synchronized(runtime.server) { w.xdg.effectiveGeometry }
            configuredW = surfaceW
            configuredH = surfaceH
            configuredLogicalW = logicalW
            configuredLogicalH = logicalH
            runtime.wm.applyAppLayout(w, surfaceW, surfaceH)
            r.requestFrame()
            logLayout(lastEvent, w, logicalW, logicalH, scale)
            main.removeCallbacks(adaptSize)
            main.postDelayed(adaptSize, ADAPT_DELAY_MS)
        }

    private fun adaptToClientMinSize() {
        val r = renderer ?: return
        val w = boundWindow ?: return
        if (!ownsDisplay || surfaceW <= 0 || surfaceH <= 0) return
        val scale = runtime.wm.scale.coerceAtLeast(1)
        val baseW = (surfaceW / scale).coerceAtLeast(1)
        val baseH = (surfaceH / scale).coerceAtLeast(1)
        val g = synchronized(runtime.server) { w.xdg.effectiveGeometry }
        if (g == geometryBeforeConfigure && g.width > baseW && g.height > baseH) return
        val (targetW, targetH) = ChatHeadStore.panelConfigureSize(surfaceW, surfaceH, scale, g.width, g.height)
        if (targetW == configuredLogicalW && targetH == configuredLogicalH) return
        configuredLogicalW = targetW
        configuredLogicalH = targetH
        runtime.wm.applyAppLayout(w, targetW * scale, targetH * scale)
        r.requestFrame()
        logLayout("adapt", w, targetW, targetH, scale)
    }

    private fun logLayout(
        event: String,
        w: XdgToplevel,
        logicalW: Int,
        logicalH: Int,
        scale: Int,
    ) {
        val (bufW, bufH, bufScale, g) =
            synchronized(runtime.server) {
                Quad(w.surface.bufferWidth, w.surface.bufferHeight, w.surface.bufferScale, w.xdg.effectiveGeometry)
            }
        Log.d(
            TAG,
            "$event contentRect=(${contentFrame.left},${contentFrame.top},${contentFrame.right},${contentFrame.bottom} ${contentFrame.width}x${contentFrame.height}) " +
                "textureView=(${textureView.width}x${textureView.height} surface=${surfaceW}x${surfaceH}) " +
                "configuredLogical=(${logicalW}x${logicalH}) scale=$scale " +
                "committedBuffer=(${bufW}x${bufH} bufScale=$bufScale) " +
                "windowGeometry=(${g.x},${g.y} ${g.width}x${g.height})",
        )
    }

    private data class Quad(
        val bufW: Int,
        val bufH: Int,
        val bufScale: Int,
        val geom: Geometry,
    )

    private fun scheduleSize(
        immediate: Boolean,
        event: String = if (immediate) "attach" else "resize",
    ) {
        lastEvent = event
        main.removeCallbacks(applySize)
        main.removeCallbacks(adaptSize)
        main.removeCallbacks(adaptSize)
        if (immediate) applySize.run() else main.postDelayed(applySize, RESIZE_DEBOUNCE_MS)
    }

    private fun bindWindow(window: XdgToplevel) {
        val r =
            WindowRenderer(runtime.server, window, display = ::getDisplay).apply {
                background = 0xFF0D1117.toInt()
            }
        boundWindow = window
        renderer = r
        ownsDisplay = false
        runtime.wm.displays.panelClaims(this)
    }

    private fun detachWindow() {
        main.removeCallbacks(applySize)
        main.removeCallbacks(adaptSize)
        val w = boundWindow
        val r = renderer
        if (w != null) runtime.wm.displays.panelReleased(this)
        boundWindow = null
        renderer = null
        ownsDisplay = false
        r?.release()
    }

    override fun claimDisplay() {
        val w = boundWindow ?: return
        val r = renderer ?: return
        ownsDisplay = true
        w.renderer = r
        scheduleSize(immediate = true)
        runtime.wm.focus(w)
    }

    override fun yieldDisplay() {
        ownsDisplay = false
        main.removeCallbacks(applySize)
        main.removeCallbacks(adaptSize)
        val w = boundWindow
        val r = renderer ?: return
        if (w != null && w.renderer === r) w.renderer = null
        r.detach()
    }

    private fun attachRendererSurface() {
        if (surfaceW <= 0 || surfaceH <= 0) return
        textureView.surfaceTexture?.setDefaultBufferSize(surfaceW, surfaceH)
        if (!ownsDisplay) return
        val first = configuredW == 0 || configuredH == 0
        scheduleSize(immediate = first, event = if (first) "attach" else "resize")
    }

    private fun showWindowPicker(anchor: View) {
        val windows = runtime.wm.appWindows.toList()
        val menu = PopupMenu(context, anchor)
        if (windows.isEmpty()) {
            menu.menu.add(0, 0, 0, "No open Linux windows").isEnabled = false
        } else {
            windows.forEachIndexed { index, win ->
                val label = runtime.displayName(win.appId, win.title).ifBlank { win.appId.ifBlank { "Window #${index + 1}" } }
                val mark = if (win === boundWindow) "✓ " else ""
                menu.menu.add(0, index + 1, index, "$mark$label")
            }
        }
        if (boundWindow != null) {
            val pinId = 1000
            menu.menu.add(1, pinId, 100, "Pin current window as default")
        }
        menu.setOnMenuItemClickListener { item ->
            when {
                item.itemId == 1000 -> {
                    val w = boundWindow ?: return@setOnMenuItemClickListener true
                    val query = w.appId.ifBlank { w.title }
                    if (query.isNotBlank()) runtime.chatHead.setPinned(query)
                    true
                }
                item.itemId in 1..windows.size -> {
                    manuallySelected = windows[item.itemId - 1]
                    refreshBinding()
                    true
                }
                else -> false
            }
        }
        menu.show()
    }

    private fun headerButton(
        label: String,
        onClick: () -> Unit,
    ): TextView =
        TextView(context).apply {
            text = label
            setTextColor(0xFFC9D1D9.toInt())
            textSize = 12f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            setOnClickListener { onClick() }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragToMove(target: View) {
        var lastRawX = 0f
        var lastRawY = 0f
        var dragging = false
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    dragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - lastRawX
                    val dy = event.rawY - lastRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        dragging = true
                    }
                    if (dragging) {
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        onMoveDelta(dx.toInt(), dy.toInt())
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        onMoveFinished()
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragToResize(target: View) {
        var lastRawX = 0f
        var lastRawY = 0f
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    if (dx != 0 || dy != 0) {
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        onResizeDelta(dx, dy)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onResizeFinished()
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachWaylandTouch(view: View) {
        var activeTouchId = -1
        var startX = 0f
        var startY = 0f
        var lastX = 0f
        var lastY = 0f
        var scrolling = false
        var startHit: SurfaceHit? = null

        view.setOnTouchListener { _, event ->
            if (!ownsDisplay) return@setOnTouchListener false
            val window = boundWindow ?: return@setOnTouchListener false
            val r = renderer ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    lastX = event.x
                    lastY = event.y
                    scrolling = false
                    val hit = r.hitTest(event.x, event.y)
                    startHit = hit
                    if (!runtime.wm.onPress(window, hit) || hit == null) {
                        activeTouchId = -1
                        return@setOnTouchListener true
                    }
                    if (runtime.wm.wantsTouch(hit.surface)) {
                        activeTouchId = event.getPointerId(0)
                        runtime.wm.touchDown(hit, activeTouchId)
                    } else {
                        activeTouchId = -1
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (activeTouchId >= 0) {
                        val hit = r.hitTest(event.x, event.y)
                        if (hit != null) {
                            runtime.wm.touchMotion(activeTouchId, hit.x, hit.y)
                        }
                    } else if (startHit != null) {
                        val dx = event.x - lastX
                        val dy = event.y - lastY
                        if (!scrolling && (abs(event.x - startX) > touchSlop || abs(event.y - startY) > touchSlop)) {
                            scrolling = true
                        }
                        if (scrolling && (dx != 0f || dy != 0f)) {
                            val scale = startHit?.scale ?: 1f
                            runtime.wm.scroll(-dx / scale, -dy / scale, AXIS_SOURCE_FINGER)
                        }
                        lastX = event.x
                        lastY = event.y
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (activeTouchId >= 0) {
                        runtime.wm.touchUp(activeTouchId)
                        activeTouchId = -1
                    } else if (scrolling) {
                        runtime.wm.scrollStop()
                    } else {
                        val hit = r.hitTest(event.x, event.y) ?: startHit
                        if (hit != null) {
                            runtime.wm.click(hit, BTN_LEFT)
                            if (runtime.wm.onTextCursorRow(hit) && !keyboardSink.showing) {
                                keyboardSink.show()
                            }
                        }
                    }
                    scrolling = false
                    startHit = null
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (activeTouchId >= 0) {
                        runtime.wm.touchUp(activeTouchId)
                        activeTouchId = -1
                    } else if (scrolling) {
                        runtime.wm.scrollStop()
                    }
                    scrolling = false
                    startHit = null
                    true
                }
                else -> false
            }
        }
    }

    companion object {
        private const val POLL_MS = 1000L
        private const val TAG = "chathead"
        private const val RESIZE_DEBOUNCE_MS = 90L
        private const val ADAPT_DELAY_MS = 250L
    }
}
