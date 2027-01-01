package dev.omalauncher

import dev.omalauncher.overlay.ChatHeadController
import dev.omalauncher.overlay.ChatHeadEyeDetect
import dev.omalauncher.overlay.ChatHeadEyes
import dev.omalauncher.overlay.EyeDetection
import dev.omalauncher.overlay.ChatHeadIcon
import dev.omalauncher.overlay.ChatHeadStore
import dev.omalauncher.overlay.ChatHeadVisibility
import dev.omalauncher.graphics.decodeIcon
import dev.omalauncher.system.registerNotExported
import dev.omalauncher.ui.overlay.ChatHeadBubbleView
import dev.omalauncher.ui.overlay.ChatHeadPanelView

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

class ChatHeadService : Service(), ChatHeadController.ServiceHooks {
    private val runtime by lazy { (application as App).runtime }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private val density by lazy { resources.displayMetrics.density }
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop.toFloat() }

    private var bubbleView: ChatHeadBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var dismissView: View? = null
    private var dismissParams: WindowManager.LayoutParams? = null

    private var panelView: ChatHeadPanelView? = null
    private var panelParams: WindowManager.LayoutParams? = null

    private var menuView: View? = null

    private var snapAnimator: ValueAnimator? = null

    private var insetWatcher: View? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var statusBarVisible = true
    private var screenOn = true
    private var autoHidden = false
    private var foregroundPackage: String? = null
    private var loadedIconKey: String? = null
    private val eyeDetectionCache = HashMap<String, EyeDetection>()

    private val foregroundPoll =
        object : Runnable {
            override fun run() {
                val apps = runtime.chatHead.store.hiddenApps
                foregroundPackage = if (apps.isEmpty()) null else ScreenAgent.foregroundPackage()
                applyAutoHide()
                if (apps.isNotEmpty()) main.postDelayed(this, FOREGROUND_POLL_MS)
            }
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel())
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            runtime.chatHead.disable()
            stopSelf()
            return START_NOT_STICKY
        }

        if (!runtime.chatHead.available || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }

        runtime.chatHead.running = true
        runtime.chatHead.serviceHooks = this
        ensureBubbleShown()
        startWatchers()
        refreshAppearance()
        return START_STICKY
    }

    override fun onDestroy() {
        snapAnimator?.cancel()
        removeMenu()
        removePanel()
        removeDismissTarget()
        removeBubble()
        stopWatchers()
        if (runtime.chatHead.serviceHooks === this) runtime.chatHead.serviceHooks = null
        runtime.chatHead.expanded = false
        runtime.chatHead.running = false
        super.onDestroy()
    }

    override fun expand() {
        removeMenu()
        bubbleView?.clearPulse()
        if (panelView != null) {
            panelView?.refreshBinding()
            return
        }
        showPanel()
    }

    override fun collapse() {
        removePanel()
    }

    override fun pulse() {
        if (panelView != null) return
        bubbleView?.triggerPulse()
    }

    override fun onWindowListChanged() {
        panelView?.refreshBinding()
        loadAppIcon()
    }

    override fun refreshAppearance() {
        val bubble = bubbleView
        val store = runtime.chatHead.store
        bubble?.setEyes(store.eyesEnabled, store.eyeStyle, store.manualEyePlacement)
        loadAppIcon()
        main.removeCallbacks(foregroundPoll)
        main.post(foregroundPoll)
        applyAutoHide()
    }

    private fun loadAppIcon() {
        val key = runtime.chatHead.pinnedApp + "|" + runtime.chatHead.pinnedCommand
        if (key == loadedIconKey) return
        loadedIconKey = key
        val rootfs = runtime.chatHead.rootfs()
        val app = runtime.chatHead.pinnedApp
        val command = runtime.chatHead.pinnedCommand
        Thread {
            val file = runCatching { ChatHeadIcon.resolve(rootfs, app, command) }.getOrNull()
            val bitmap: Bitmap? = file?.let { runCatching { decodeIcon(it, ICON_DECODE_PX) }.getOrNull() }
            val detection = bitmap?.let { icon ->
                val cacheKey = "${file?.path}:${file?.lastModified()}:${icon.width}x${icon.height}"
                eyeDetectionCache[cacheKey] ?: runCatching {
                    val pixels = IntArray(icon.width * icon.height)
                    icon.getPixels(pixels, 0, icon.width, 0, 0, icon.width, icon.height)
                    ChatHeadEyeDetect.detect(icon.width, icon.height, pixels)
                }.getOrNull()?.also { eyeDetectionCache[cacheKey] = it }
            }
            android.util.Log.i("chathead", detection?.summary ?: "eyes: no icon to inspect")
            android.util.Log.i("chathead", "bubble icon app=$app file=${file?.path ?: "none"} decoded=${bitmap != null}")
            main.post {
                if (loadedIconKey != key) return@post
                if (bitmap == null) loadedIconKey = null
                bubbleView?.setAppIcon(bitmap, detection)
            }
        }.start()
    }

    private fun startWatchers() {
        if (insetWatcher == null) {
            val watcher =
                View(this).apply {
                    setOnApplyWindowInsetsListener { v, insets ->
                        statusBarVisible =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                insets.isVisible(WindowInsets.Type.statusBars())
                            } else {
                                @Suppress("DEPRECATION")
                                insets.systemWindowInsetTop > 0
                            }
                        applyAutoHide()
                        v.onApplyWindowInsets(insets)
                    }
                }
            val params =
                WindowManager.LayoutParams(
                    1,
                    1,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    alpha = 0f
                }
            runCatching { wm.addView(watcher, params) }.onSuccess {
                insetWatcher = watcher
                watcher.requestApplyInsets()
            }
        }
        if (screenReceiver == null) {
            screenReceiver =
                registerNotExported(
                    IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) },
                ) {
                    screenOn = it.action != Intent.ACTION_SCREEN_OFF
                    updateAnimation()
                }
        }
    }

    private fun stopWatchers() {
        main.removeCallbacks(foregroundPoll)
        insetWatcher?.let { runCatching { wm.removeView(it) } }
        insetWatcher = null
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
    }

    private fun applyAutoHide() {
        val store = runtime.chatHead.store
        val hide =
            ChatHeadVisibility.hidden(
                immersiveAutoHide = store.hideInImmersive,
                statusBarVisible = statusBarVisible,
                foregroundPackage = foregroundPackage,
                hiddenApps = store.hiddenApps,
            )
        if (hide == autoHidden) {
            updateAnimation()
            return
        }
        autoHidden = hide
        android.util.Log.i("chathead", "autoHide=$hide statusBarVisible=$statusBarVisible foreground=${foregroundPackage ?: "-"}")
        if (hide) {
            removeMenu()
            removePanel()
            removeDismissTarget()
            bubbleView?.visibility = View.GONE
        } else {
            bubbleView?.visibility = View.VISIBLE
        }
        updateAnimation()
    }

    private fun updateAnimation() {
        bubbleView?.setAnimating(screenOn && !autoHidden)
    }

    private fun screenSize(): Pair<Int, Int> {
        val m = resources.displayMetrics
        return m.widthPixels to m.heightPixels
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureBubbleShown() {
        if (bubbleView != null) return
        val sizePx = (BUBBLE_SIZE_DP * density).toInt()
        val marginPx = (EDGE_MARGIN_DP * density).toInt()
        val (screenW, screenH) = screenSize()

        val initialX =
            if (runtime.chatHead.store.bubbleOnRight) {
                (screenW - sizePx - marginPx).coerceAtLeast(marginPx)
            } else {
                marginPx
            }
        val initialY = (screenH * runtime.chatHead.store.bubbleYFraction).toInt().coerceIn(marginPx, (screenH - sizePx - marginPx).coerceAtLeast(marginPx))

        val params =
            WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = initialX
                y = initialY
            }

        val view = ChatHeadBubbleView(this)
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        var longPressed = false

        val longPressRunnable =
            Runnable {
                if (!dragging) {
                    longPressed = true
                    showBotSwitcherMenu()
                }
            }

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    longPressed = false
                    view.setDragging(false)
                    main.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && !longPressed && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        dragging = true
                        main.removeCallbacks(longPressRunnable)
                        removeMenu()
                        showDismissTarget()
                    }
                    if (dragging) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(view, params) }
                        view.inDismissZone = isBubbleInDismissZone(params, sizePx)
                        val (sw, sh) = screenSize()
                        view.setDragging(
                            true,
                            ChatHeadEyes.dragGaze(
                                bubbleCenterX = params.x + sizePx / 2f,
                                bubbleCenterY = params.y + sizePx / 2f,
                                dragDx = dx,
                                dragDy = dy,
                                screenWidth = sw.toFloat(),
                                screenHeight = sh.toFloat(),
                            ),
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.setDragging(false)
                    main.removeCallbacks(longPressRunnable)
                    if (dragging) {
                        val shouldDismiss = event.actionMasked == MotionEvent.ACTION_UP && isBubbleInDismissZone(params, sizePx)
                        view.inDismissZone = false
                        removeDismissTarget()
                        dragging = false
                        if (shouldDismiss) {
                            runtime.chatHead.disable()
                            stopSelf()
                        } else {
                            snapBubbleToEdge(view, params, sizePx)
                        }
                    } else if (!longPressed && event.actionMasked == MotionEvent.ACTION_UP) {
                        if (menuView != null) {
                            removeMenu()
                        } else if (panelView != null) {
                            collapse()
                        } else {
                            expand()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = view
        bubbleParams = params
        if (autoHidden) view.visibility = View.GONE
        wm.addView(view, params)
        loadedIconKey = null
        refreshAppearance()
    }

    private fun snapBubbleToEdge(
        view: ChatHeadBubbleView,
        params: WindowManager.LayoutParams,
        sizePx: Int,
    ) {
        val (screenW, screenH) = screenSize()
        val marginPx = (EDGE_MARGIN_DP * density).toInt()
        val (targetX, onRight) = ChatHeadStore.snapEdgeX(params.x, sizePx, screenW, marginPx)
        val clampedY = params.y.coerceIn(marginPx, (screenH - sizePx - marginPx).coerceAtLeast(marginPx))
        val fromX = params.x
        val fromY = params.y

        runtime.chatHead.store.bubbleOnRight = onRight
        runtime.chatHead.store.bubbleYFraction = clampedY.toFloat() / screenH.coerceAtLeast(1)

        snapAnimator?.cancel()
        snapAnimator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 220L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    params.x = fromX + ((targetX - fromX) * t).toInt()
                    params.y = fromY + ((clampedY - fromY) * t).toInt()
                    if (view.isAttachedToWindow) runCatching { wm.updateViewLayout(view, params) }
                }
                start()
            }
    }

    private fun showDismissTarget() {
        if (dismissView != null) return
        val sizePx = (DISMISS_SIZE_DP * density).toInt()
        val (screenW, screenH) = screenSize()
        val params =
            WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (screenW - sizePx) / 2
                y = screenH - sizePx - (DISMISS_BOTTOM_MARGIN_DP * density).toInt()
            }

        val target =
            TextView(this).apply {
                text = "×"
                setTextColor(0xFFFF7B72.toInt())
                textSize = 24f
                gravity = Gravity.CENTER
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xCC1C1113.toInt())
                        setStroke((2 * density).toInt(), 0xCCF85149.toInt())
                    }
            }

        dismissView = target
        dismissParams = params
        wm.addView(target, params)
    }

    private fun isBubbleInDismissZone(
        bParams: WindowManager.LayoutParams,
        bubbleSize: Int,
    ): Boolean {
        val dParams = dismissParams ?: return false
        val dSize = (DISMISS_SIZE_DP * density)
        return ChatHeadStore.isInDismissZone(
            bubbleCenterX = bParams.x + bubbleSize / 2f,
            bubbleCenterY = bParams.y + bubbleSize / 2f,
            targetCenterX = dParams.x + dSize / 2f,
            targetCenterY = dParams.y + dSize / 2f,
            radius = DISMISS_RADIUS_DP * density,
        )
    }

    private fun removeDismissTarget() {
        val v = dismissView ?: return
        dismissView = null
        dismissParams = null
        runCatching { wm.removeView(v) }
    }

    private fun showPanel() {
        val (screenW, screenH) = screenSize()
        val minW = (ChatHeadStore.MIN_PANEL_W_DP * density).toInt()
        val minH = (ChatHeadStore.MIN_PANEL_H_DP * density).toInt()
        val maxW = (screenW * 0.96f).toInt()
        val maxH = (screenH * 0.85f).toInt()

        val (initW, initH) =
            ChatHeadStore.clampPanelSize(
                widthPx = (runtime.chatHead.store.panelWidthDp * density).toInt(),
                heightPx = (runtime.chatHead.store.panelHeightDp * density).toInt(),
                minW = minW,
                minH = minH,
                maxW = maxW,
                maxH = maxH,
            )

        val savedX = runtime.chatHead.store.panelX
        val savedY = runtime.chatHead.store.panelY
        val initX = if (savedX == ChatHeadStore.UNSET_POS) (screenW - initW) / 2 else savedX.coerceIn(0, (screenW - initW).coerceAtLeast(0))
        val initY = if (savedY == ChatHeadStore.UNSET_POS) (screenH - initH) / 3 else savedY.coerceIn(0, (screenH - initH).coerceAtLeast(0))

        val params =
            WindowManager.LayoutParams(
                initW,
                initH,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = initX
                y = initY
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }

        val panel =
            ChatHeadPanelView(
                context = this,
                runtime = runtime,
                onCollapse = { collapse() },
                onFullScreen = { window ->
                    collapse()
                    runtime.openLinuxWindow(window)
                },
                onMoveDelta = { dx, dy ->
                    val (sw, sh) = screenSize()
                    params.x = (params.x + dx).coerceIn(0, (sw - params.width).coerceAtLeast(0))
                    params.y = (params.y + dy).coerceIn(0, (sh - params.height).coerceAtLeast(0))
                    panelView?.let { runCatching { wm.updateViewLayout(it, params) } }
                },
                onResizeDelta = { dw, dh ->
                    val (sw, sh) = screenSize()
                    val (cw, ch) =
                        ChatHeadStore.clampPanelSize(
                            params.width + dw,
                            params.height + dh,
                            minW = (ChatHeadStore.MIN_PANEL_W_DP * density).toInt(),
                            minH = (ChatHeadStore.MIN_PANEL_H_DP * density).toInt(),
                            maxW = (sw * 0.96f).toInt(),
                            maxH = (sh * 0.85f).toInt(),
                        )
                    params.width = cw
                    params.height = ch
                    panelView?.let { runCatching { wm.updateViewLayout(it, params) } }
                },
                onMoveFinished = {
                    runtime.chatHead.store.panelX = params.x
                    runtime.chatHead.store.panelY = params.y
                },
                onResizeFinished = {
                    runtime.chatHead.store.panelWidthDp = (params.width / density).toInt()
                    runtime.chatHead.store.panelHeightDp = (params.height / density).toInt()
                },
            )

        panelView = panel
        panelParams = params
        runtime.chatHead.expanded = true
        bubbleView?.expanded = true
        wm.addView(panel, params)
    }

    private fun removePanel() {
        val v = panelView ?: return
        panelView = null
        panelParams = null
        runtime.chatHead.expanded = false
        bubbleView?.expanded = false
        runCatching { wm.removeView(v) }
    }

    private fun showBotSwitcherMenu() {
        removeMenu()
        val bParams = bubbleParams ?: return
        val (screenW, screenH) = screenSize()
        val menuW = (220 * density).toInt()

        val box =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((10 * density).toInt(), (10 * density).toInt(), (10 * density).toInt(), (10 * density).toInt())
                background =
                    GradientDrawable().apply {
                        setColor(0xF5161B22.toInt())
                        cornerRadius = 14f * density
                        setStroke((1 * density).toInt(), 0x8058A6FF.toInt())
                    }
                elevation = 12f * density
            }

        box.addView(menuHeader("Switch Bot"))

        val bots = runtime.chatHead.bots
        if (bots.isEmpty()) {
            box.addView(
                TextView(this).apply {
                    text = "No bots configured yet.\nAdd them in Settings > Linux."
                    setTextColor(0xFF8B949E.toInt())
                    textSize = 11f
                    typeface = Typeface.MONOSPACE
                    setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
                },
            )
        } else {
            for (bot in bots) {
                box.addView(
                    menuItem("▸ ${bot.name}") {
                        removeMenu()
                        runtime.chatHead.launchBot(bot)
                    },
                )
            }
        }

        box.addView(menuDivider())
        box.addView(
            menuItem("Settings") {
                removeMenu()
                runtime.chatHead.openSettings()
            },
        )
        box.addView(
            menuItem("Hide bubble", color = 0xFFFF7B72.toInt()) {
                removeMenu()
                runtime.chatHead.disable()
                stopSelf()
            },
        )

        val onRight = bParams.x > screenW / 2
        val targetX =
            if (onRight) {
                (bParams.x - menuW - (8 * density).toInt()).coerceAtLeast((8 * density).toInt())
            } else {
                (bParams.x + (BUBBLE_SIZE_DP * density).toInt() + (8 * density).toInt()).coerceAtMost((screenW - menuW - (8 * density).toInt()).coerceAtLeast(0))
            }
        val targetY = bParams.y.coerceIn((16 * density).toInt(), (screenH - (260 * density).toInt()).coerceAtLeast((16 * density).toInt()))

        val params =
            WindowManager.LayoutParams(
                menuW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = targetX
                y = targetY
            }

        box.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                removeMenu()
                true
            } else {
                false
            }
        }

        menuView = box
        wm.addView(box, params)
    }

    private fun removeMenu() {
        val v = menuView ?: return
        menuView = null
        runCatching { wm.removeView(v) }
    }

    private fun removeBubble() {
        val v = bubbleView ?: return
        bubbleView = null
        bubbleParams = null
        runCatching { wm.removeView(v) }
    }

    private fun menuHeader(title: String): TextView =
        TextView(this).apply {
            text = title
            setTextColor(0xFF79C0FF.toInt())
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setPadding((8 * density).toInt(), (2 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
        }

    private fun menuItem(
        label: String,
        color: Int = 0xFFE6EDF3.toInt(),
        onClick: () -> Unit,
    ): TextView =
        TextView(this).apply {
            text = label
            setTextColor(color)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setPadding((8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
            setOnClickListener { onClick() }
        }

    private fun menuDivider(): View =
        View(this).apply {
            setBackgroundColor(0x338B949E)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * density).toInt().coerceAtLeast(1))
            lp.topMargin = (4 * density).toInt()
            lp.bottomMargin = (4 * density).toInt()
            layoutParams = lp
        }

    private fun channel() =
        NotificationChannel(
            CHANNEL,
            getString(R.string.chathead_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ChatHeadService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification
            .Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.chathead_notification_title))
            .setContentText(getString(R.string.chathead_notification_text, runtime.chatHead.pinnedApp))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.chathead_notification_hide),
                    stopPending,
                ).build(),
            )
            .build()
    }

    companion object {
        const val ACTION_START = "dev.omalauncher.overlay.START"
        const val ACTION_STOP = "dev.omalauncher.overlay.STOP"

        private const val CHANNEL = "chathead"
        private const val NOTIFICATION_ID = 4601
        private const val BUBBLE_SIZE_DP = 64
        private const val EDGE_MARGIN_DP = 8
        private const val DISMISS_SIZE_DP = 60
        private const val DISMISS_BOTTOM_MARGIN_DP = 44
        private const val DISMISS_RADIUS_DP = 68
        private const val FOREGROUND_POLL_MS = 800L
        private const val ICON_DECODE_PX = 256
    }
}
