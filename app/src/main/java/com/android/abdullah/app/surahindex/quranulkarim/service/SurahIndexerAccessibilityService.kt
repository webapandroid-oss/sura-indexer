package com.android.abdullah.app.surahindex.quranulkarim.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.android.abdullah.app.surahindex.quranulkarim.data.SettingsRepository
import com.android.abdullah.app.surahindex.quranulkarim.domain.IndexerConfig
import com.android.abdullah.app.surahindex.quranulkarim.domain.OperationMode
import com.android.abdullah.app.surahindex.quranulkarim.domain.PathScriptParser
import com.android.abdullah.app.surahindex.quranulkarim.domain.SurahMatcher
import java.util.concurrent.CopyOnWriteArrayList

class SurahIndexerAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var repository: SettingsRepository
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null

    private var hudStatusText: TextView? = null
    private var hudProgressText: TextView? = null
    private var hudStartStopBtn: Button? = null

    private var isRunning = false
    private var currentSurah = 1
    private var selectedCount = 0
    private var hasLongPressedFirst = false
    private var scrollingForward = true
    private var unchangedScrollCount = 0
    private var lastScreenSignature = ""
    private var phase = AutomationPhase.SELECTING
    private var scriptStepIndex = -1
    private var postActionRetries = 0
    private val selectedSurahs = mutableSetOf<Int>()

    private enum class AutomationPhase {
        SELECTING,
        TAPPING_MODE_ACTION,
        NAVIGATING_STORAGE_ROOT,
        NAVIGATING_SUBFOLDER,
        CONFIRMING_PASTE
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        repository = SettingsRepository.getInstance(applicationContext)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        instance = this
        notifyStateChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Automation ticks are driven safely on a controlled Handler loop.
    }

    override fun onInterrupt() {
        stopAutomation("Interrupted by system")
    }

    override fun onDestroy() {
        stopAutomation("Service disconnected")
        hideOverlayInternal()
        if (instance === this) {
            instance = null
        }
        notifyStateChanged()
        super.onDestroy()
    }

    fun isOverlayShowing(): Boolean = overlayView != null

    fun showOverlayInternal() {
        if (overlayView != null) return
        val wm = windowManager ?: return
        val config = repository.currentConfig

        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F5FFFFFF"))
                setStroke(dp(1), Color.parseColor("#2E5C45"))
                cornerRadius = dp(6).toFloat()
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            text = "Surah HUD"
            setTextColor(Color.parseColor("#133A27"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = Button(this).apply {
            text = "X"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            minWidth = dp(36)
            minHeight = dp(32)
            setOnClickListener {
                stopAutomation("HUD hidden")
                hideOverlayInternal()
            }
        }
        headerRow.addView(titleTv)
        headerRow.addView(closeBtn)
        root.addView(headerRow)

        val statusTv = TextView(this).apply {
            text = "Idle (${config.operationMode.label})"
            setTextColor(Color.parseColor("#333333"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, dp(2))
        }
        hudStatusText = statusTv
        root.addView(statusTv)

        val progressTv = TextView(this).apply {
            text = "Target: #${config.startSurah.toString().padStart(3, '0')}..#${config.endSurah.toString().padStart(3, '0')}"
            setTextColor(Color.parseColor("#555555"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, 0, 0, dp(6))
        }
        hudProgressText = progressTv
        root.addView(progressTv)

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val startStopBtn = Button(this).apply {
            text = if (isRunning) "Stop" else "Start"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            minHeight = dp(40)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            }
            setOnClickListener {
                if (isRunning) {
                    stopAutomation("Stopped by user")
                } else {
                    startAutomation()
                }
            }
        }
        hudStartStopBtn = startStopBtn

        val resetBtn = Button(this).apply {
            text = "Reset"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            minHeight = dp(40)
            setOnClickListener {
                stopAutomation("Reset")
                val cfg = repository.currentConfig
                currentSurah = cfg.startSurah
                selectedCount = 0
                hasLongPressedFirst = false
                selectedSurahs.clear()
                updateHudLabels("Ready (#${cfg.startSurah}..#${cfg.endSurah})")
            }
        }
        controlsRow.addView(startStopBtn)
        controlsRow.addView(resetBtn)
        root.addView(controlsRow)

        val params = WindowManager.LayoutParams(
            dp(210),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(140)
        }

        headerRow.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchStartX = 0f
            private var touchStartY = 0f

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                val p = overlayParams ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = p.x
                        startY = p.y
                        touchStartX = event.rawX
                        touchStartY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        p.x = startX + (event.rawX - touchStartX).toInt()
                        p.y = startY + (event.rawY - touchStartY).toInt()
                        runCatching { wm.updateViewLayout(overlayView, p) }
                        return true
                    }
                }
                return false
            }
        })

        runCatching {
            wm.addView(root, params)
            overlayView = root
            overlayParams = params
            notifyStateChanged()
        }
    }

    fun hideOverlayInternal() {
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
        overlayParams = null
        hudStatusText = null
        hudProgressText = null
        hudStartStopBtn = null
        notifyStateChanged()
    }

    fun startAutomation() {
        val cfg = repository.currentConfig
        if (isRunning) return
        isRunning = true
        currentSurah = cfg.startSurah
        selectedCount = 0
        hasLongPressedFirst = false
        scrollingForward = true
        unchangedScrollCount = 0
        lastScreenSignature = ""
        phase = AutomationPhase.SELECTING
        scriptStepIndex = -1
        postActionRetries = 0
        selectedSurahs.clear()
        updateHudLabels("Starting #${currentSurah}...")
        notifyStateChanged()
        handler.postDelayed(tickRunnable, 350L)
    }

    fun stopAutomation(reason: String) {
        if (isRunning && selectedCount > 0) {
            val cfg = repository.currentConfig
            repository.appendLogAsync(
                mode = "HUD ${cfg.operationMode.label}",
                summary = "$reason ($selectedCount selected)",
                countProcessed = selectedCount,
                targetPath = cfg.destinationScript,
                isSuccess = true
            )
        }
        isRunning = false
        handler.removeCallbacks(tickRunnable)
        updateHudLabels(reason)
        notifyStateChanged()
    }

    private fun updateHudLabels(status: String) {
        val cfg = repository.currentConfig
        hudStatusText?.text = status
        hudProgressText?.text = "Selected: $selectedCount | Next: #${
            currentSurah.coerceAtMost(cfg.endSurah).toString().padStart(3, '0')
        }"
        hudStartStopBtn?.text = if (isRunning) "Stop" else "Start"
    }

    private val tickRunnable = Runnable {
        if (!isRunning) return@Runnable
        runAutomationStep()
    }

    private fun runAutomationStep() {
        if (!isRunning) return
        val cfg = repository.currentConfig
        val root = rootInActiveWindow
        if (root == null) {
            updateHudLabels("Waiting for file manager...")
            handler.postDelayed(tickRunnable, 500L)
            return
        }

        if (root.packageName?.toString() == packageName && phase == AutomationPhase.SELECTING) {
            updateHudLabels("Open a File Manager first")
            handler.postDelayed(tickRunnable, 700L)
            return
        }

        when (phase) {
            AutomationPhase.SELECTING -> handleSelectingPhase(root, cfg)
            AutomationPhase.TAPPING_MODE_ACTION -> handleTapModeAction(root, cfg)
            AutomationPhase.NAVIGATING_STORAGE_ROOT -> handleNavigateStorageRoot(root, cfg)
            AutomationPhase.NAVIGATING_SUBFOLDER -> handleNavigateSubfolder(root, cfg)
            AutomationPhase.CONFIRMING_PASTE -> handleConfirmPaste(root, cfg)
        }
    }

    private fun handleSelectingPhase(root: AccessibilityNodeInfo, cfg: IndexerConfig) {
        if (currentSurah > cfg.endSurah) {
            if (cfg.autoTapActionAfterSelect && selectedCount > 0) {
                phase = AutomationPhase.TAPPING_MODE_ACTION
                postActionRetries = 0
                updateHudLabels("Finding ${cfg.operationMode.label} button...")
                handler.postDelayed(tickRunnable, cfg.tapDelayMs.toLong())
            } else {
                stopAutomation("Completed selection ($selectedCount items)")
            }
            return
        }

        val candidates = collectVisibleCandidates(root, cfg)
        val screenSig = candidates.joinToString("|") { "${it.surahNumber}:${it.bounds.top}" }

        val targetMatch = candidates.firstOrNull {
            it.surahNumber == currentSurah && !selectedSurahs.contains(it.surahNumber)
        }

        if (targetMatch != null) {
            unchangedScrollCount = 0
            scrollingForward = true
            val isFirst = !hasLongPressedFirst
            val cx = targetMatch.bounds.centerX().toFloat()
            val cy = targetMatch.bounds.centerY().toFloat()
            val duration = if (isFirst) cfg.longPressMs.toLong() else 65L

            updateHudLabels(
                if (isFirst) "Long-press #${currentSurah.toString().padStart(3, '0')}"
                else "Tap #${currentSurah.toString().padStart(3, '0')}"
            )

            dispatchTapOrLongPress(cx, cy, duration) {
                selectedSurahs.add(currentSurah)
                selectedCount++
                hasLongPressedFirst = true
                currentSurah++
                val delay = if (isFirst) (cfg.tapDelayMs + 220).toLong() else cfg.tapDelayMs.toLong()
                handler.postDelayed(tickRunnable, delay)
            }
            return
        }

        if (!cfg.autoScrollToFind) {
            currentSurah++
            handler.postDelayed(tickRunnable, 120L)
            return
        }

        if (screenSig == lastScreenSignature) {
            unchangedScrollCount++
        } else {
            unchangedScrollCount = 0
            lastScreenSignature = screenSig
        }

        if (unchangedScrollCount >= 2) {
            if (scrollingForward) {
                scrollingForward = false
                unchangedScrollCount = 0
                updateHudLabels("Scanning upward for #$currentSurah...")
            } else {
                unchangedScrollCount = 0
                scrollingForward = true
                updateHudLabels("Skipped missing #$currentSurah")
                currentSurah++
                handler.postDelayed(tickRunnable, 150L)
                return
            }
        }

        val scrolled = scrollContainer(root, forward = scrollingForward)
        if (!scrolled) {
            val dm = resources.displayMetrics
            val x = dm.widthPixels * 0.5f
            val yStart = if (scrollingForward) dm.heightPixels * 0.72f else dm.heightPixels * 0.30f
            val yEnd = if (scrollingForward) dm.heightPixels * 0.30f else dm.heightPixels * 0.72f
            dispatchSwipe(x, yStart, x, yEnd, 280L) {
                handler.postDelayed(tickRunnable, cfg.scrollWaitMs.toLong())
            }
        } else {
            handler.postDelayed(tickRunnable, cfg.scrollWaitMs.toLong())
        }
    }

    private fun handleTapModeAction(root: AccessibilityNodeInfo, cfg: IndexerConfig) {
        val actionNode = findClickableByKeywords(root, cfg.operationMode.actionButtonKeywords)
        if (actionNode != null) {
            clickNode(actionNode) {
                val parsed = PathScriptParser.parse(cfg.destinationScript)
                if (parsed.isValid) {
                    phase = AutomationPhase.NAVIGATING_STORAGE_ROOT
                    postActionRetries = 0
                    scriptStepIndex = 0
                    updateHudLabels("Opening ${parsed.rootType.displayLabel}...")
                    handler.postDelayed(tickRunnable, (cfg.tapDelayMs + 350).toLong())
                } else {
                    stopAutomation("Selected $selectedCount & tapped ${cfg.operationMode.label}")
                }
            }
            return
        }

        postActionRetries++
        if (postActionRetries > 6) {
            stopAutomation("Selected $selectedCount (tap ${cfg.operationMode.label} manually)")
        } else {
            handler.postDelayed(tickRunnable, 450L)
        }
    }

    private fun handleNavigateStorageRoot(root: AccessibilityNodeInfo, cfg: IndexerConfig) {
        val parsed = PathScriptParser.parse(cfg.destinationScript)
        val directConfirm = findClickableByKeywords(root, listOf("Move here", "Copy here", "Paste"))
        if (directConfirm != null && parsed.folderSegments.isEmpty()) {
            phase = AutomationPhase.CONFIRMING_PASTE
            handler.postDelayed(tickRunnable, 200L)
            return
        }

        val storageNode = findClickableByKeywords(root, parsed.rootType.fileManagerKeywords)
        if (storageNode != null) {
            clickNode(storageNode) {
                phase = if (parsed.folderSegments.isNotEmpty()) {
                    AutomationPhase.NAVIGATING_SUBFOLDER
                } else {
                    AutomationPhase.CONFIRMING_PASTE
                }
                postActionRetries = 0
                handler.postDelayed(tickRunnable, (cfg.tapDelayMs + 350).toLong())
            }
            return
        }

        if (parsed.folderSegments.isNotEmpty()) {
            val firstFolder = findClickableByKeywords(root, listOf(parsed.folderSegments.first()))
            if (firstFolder != null) {
                phase = AutomationPhase.NAVIGATING_SUBFOLDER
                postActionRetries = 0
                handler.postDelayed(tickRunnable, 150L)
                return
            }
        }

        postActionRetries++
        if (postActionRetries > 5) {
            phase = AutomationPhase.CONFIRMING_PASTE
            postActionRetries = 0
        }
        handler.postDelayed(tickRunnable, 450L)
    }

    private fun handleNavigateSubfolder(root: AccessibilityNodeInfo, cfg: IndexerConfig) {
        val parsed = PathScriptParser.parse(cfg.destinationScript)
        if (scriptStepIndex !in parsed.folderSegments.indices) {
            phase = AutomationPhase.CONFIRMING_PASTE
            postActionRetries = 0
            handler.postDelayed(tickRunnable, 250L)
            return
        }

        val targetFolder = parsed.folderSegments[scriptStepIndex]
        updateHudLabels("Opening /$targetFolder...")
        val folderNode = findClickableByKeywords(root, listOf(targetFolder))
        if (folderNode != null) {
            clickNode(folderNode) {
                scriptStepIndex++
                postActionRetries = 0
                if (scriptStepIndex >= parsed.folderSegments.size) {
                    phase = AutomationPhase.CONFIRMING_PASTE
                }
                handler.postDelayed(tickRunnable, (cfg.tapDelayMs + 350).toLong())
            }
            return
        }

        postActionRetries++
        if (postActionRetries > 4) {
            phase = AutomationPhase.CONFIRMING_PASTE
            postActionRetries = 0
        }
        handler.postDelayed(tickRunnable, 450L)
    }

    private fun handleConfirmPaste(root: AccessibilityNodeInfo, cfg: IndexerConfig) {
        val confirmKeywords = when (cfg.operationMode) {
            OperationMode.MOVE -> listOf("Move here", "Paste", "Move", "OK", "Done")
            OperationMode.COPY -> listOf("Copy here", "Paste", "Copy", "OK", "Done")
        }
        val confirmNode = findClickableByKeywords(root, confirmKeywords)
        if (confirmNode != null) {
            clickNode(confirmNode) {
                stopAutomation("Finished ${cfg.operationMode.label} ($selectedCount items)")
            }
            return
        }

        postActionRetries++
        if (postActionRetries > 5) {
            stopAutomation("Navigated target; tap Move/Copy here")
        } else {
            handler.postDelayed(tickRunnable, 450L)
        }
    }

    private data class CandidateRow(
        val surahNumber: Int,
        val bounds: Rect
    )

    private fun collectVisibleCandidates(
        root: AccessibilityNodeInfo,
        cfg: IndexerConfig
    ): List<CandidateRow> {
        val out = mutableListOf<CandidateRow>()
        val seenCenters = mutableSetOf<Long>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = gatherNodeText(node)
            if (text.isNotBlank() && node.isVisibleToUser) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.width() > 24 && bounds.height() > 24 &&
                    bounds.height() < resources.displayMetrics.heightPixels * 0.35
                ) {
                    val match = SurahMatcher.match(text, cfg.customAliases)
                    if (match != null && match.surah.number in cfg.startSurah..cfg.endSurah) {
                        val key = (bounds.centerX().toLong() shl 32) or (bounds.centerY().toLong() and 0xffffffffL)
                        if (seenCenters.add(key)) {
                            out.add(CandidateRow(match.surah.number, bounds))
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return out
    }

    private fun gatherNodeText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        node.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
        node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
        if (sb.isEmpty()) {
            for (i in 0 until node.childCount.coerceAtMost(4)) {
                val child = node.getChild(i) ?: continue
                child.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
            }
        }
        return sb.toString().trim()
    }

    private fun findClickableByKeywords(
        root: AccessibilityNodeInfo,
        keywords: List<String>
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser) {
                val text = buildString {
                    node.text?.let { append(it).append(' ') }
                    node.contentDescription?.let { append(it) }
                }.trim()
                if (text.isNotBlank() && keywords.any { kw ->
                        text.equals(kw, ignoreCase = true) || text.contains(kw, ignoreCase = true)
                    }
                ) {
                    return node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun scrollContainer(root: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isScrollable && node.isVisibleToUser) {
                if (node.performAction(action)) return true
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun clickNode(node: AccessibilityNodeInfo, onDone: () -> Unit) {
        var clickable: AccessibilityNodeInfo? = node
        while (clickable != null && !clickable.isClickable) {
            clickable = clickable.parent
        }
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            onDone()
            return
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
            dispatchTapOrLongPress(bounds.centerX().toFloat(), bounds.centerY().toFloat(), 65L, onDone)
        } else {
            onDone()
        }
    }

    private fun dispatchTapOrLongPress(
        x: Float,
        y: Float,
        durationMs: Long,
        onCompleted: () -> Unit
    ) {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                onCompleted()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                onCompleted()
            }
        }, null)
        if (!dispatched) {
            onCompleted()
        }
    }

    private fun dispatchSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
        onCompleted: () -> Unit
    ) {
        val path = Path().apply {
            moveTo(x1.coerceAtLeast(1f), y1.coerceAtLeast(1f))
            lineTo(x2.coerceAtLeast(1f), y2.coerceAtLeast(1f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                onCompleted()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                onCompleted()
            }
        }, null)
        if (!dispatched) {
            onCompleted()
        }
    }

    companion object {
        @Volatile
        private var instance: SurahIndexerAccessibilityService? = null
        private val stateListeners = CopyOnWriteArrayList<() -> Unit>()
        private val mainHandler = Handler(Looper.getMainLooper())

        fun addStateListener(listener: () -> Unit) {
            stateListeners.addIfAbsent(listener)
        }

        fun removeStateListener(listener: () -> Unit) {
            stateListeners.remove(listener)
        }

        private fun notifyStateChanged() {
            mainHandler.post {
                for (l in stateListeners) {
                    l.invoke()
                }
            }
        }

        fun isServiceEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val targetName = "${context.packageName}/${SurahIndexerAccessibilityService::class.java.name}"
            val shortName = "${context.packageName}/.service.SurahIndexerAccessibilityService"
            return enabled.split(':').any {
                it.equals(targetName, ignoreCase = true) ||
                    it.equals(shortName, ignoreCase = true) ||
                    it.contains(SurahIndexerAccessibilityService::class.java.simpleName, ignoreCase = true)
            }
        }

        fun isOverlayVisible(): Boolean = instance?.isOverlayShowing() == true

        fun toggleOverlay(): Boolean {
            val svc = instance ?: return false
            if (svc.isOverlayShowing()) {
                svc.stopAutomation("HUD hidden")
                svc.hideOverlayInternal()
            } else {
                svc.showOverlayInternal()
            }
            return true
        }
    }
}
