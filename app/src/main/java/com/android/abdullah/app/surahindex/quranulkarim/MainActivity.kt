package com.android.abdullah.app.surahindex.quranulkarim

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.android.abdullah.app.surahindex.quranulkarim.data.SettingsRepository
import com.android.abdullah.app.surahindex.quranulkarim.domain.OperationMode
import com.android.abdullah.app.surahindex.quranulkarim.domain.PathScriptParser
import com.android.abdullah.app.surahindex.quranulkarim.service.SurahIndexerAccessibilityService
import com.android.abdullah.app.surahindex.quranulkarim.ui.BatchTabView
import com.android.abdullah.app.surahindex.quranulkarim.ui.DirectoryTabView
import com.android.abdullah.app.surahindex.quranulkarim.ui.UiKit

class MainActivity : Activity() {

    private lateinit var repository: SettingsRepository
    private var currentTab = 0

    private lateinit var tabButtons: List<TextView>
    private lateinit var contentFrame: FrameLayout
    private lateinit var tabViews: List<View>

    private lateinit var serviceStatusTv: TextView
    private lateinit var toggleOverlayBtn: Button
    private lateinit var scriptValidationTv: TextView
    private lateinit var scriptInputEt: EditText
    private lateinit var moveRadio: RadioButton
    private lateinit var copyRadio: RadioButton
    private lateinit var startSurahEt: EditText
    private lateinit var endSurahEt: EditText
    private lateinit var tapDelayLabel: TextView
    private lateinit var longPressLabel: TextView
    private lateinit var scrollWaitLabel: TextView
    private lateinit var tapDelayBar: SeekBar
    private lateinit var longPressBar: SeekBar
    private lateinit var scrollWaitBar: SeekBar
    private lateinit var autoScrollCheck: CheckBox
    private lateinit var autoActionCheck: CheckBox

    private lateinit var batchTabView: BatchTabView
    private lateinit var directoryTabView: DirectoryTabView
    private lateinit var logsContainer: LinearLayout

    private var suppressFieldWatchers = false

    private val repoListener: () -> Unit = {
        refreshAllUi()
    }

    private val serviceListener: () -> Unit = {
        refreshServiceStatusUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = SettingsRepository.getInstance(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(UiKit.COLOR_BG))
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                val top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                val bottom = insets.systemWindowInsetBottom
                v.setPadding(0, top, 0, bottom)
                insets
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(UiKit.COLOR_SURFACE))
            setPadding(UiKit.dp(this@MainActivity, 14), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 14), UiKit.dp(this@MainActivity, 8))
        }
        val titleTv = TextView(this).apply {
            text = getString(R.string.app_name)
            setTextColor(Color.parseColor(UiKit.COLOR_TEXT_PRIMARY))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val subtitleTv = UiKit.makeBodyText(this, "Quran Surah 1-114 Auto-Selector & SAF Batch Indexer")
        header.addView(titleTv)
        header.addView(subtitleTv)
        root.addView(header)

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor(UiKit.COLOR_SURFACE))
        }
        val tabTitles = listOf("Auto-Clicker", "Batch SAF", "114 Surahs", "Guide & Logs")
        tabButtons = tabTitles.mapIndexed { idx, label ->
            UiKit.makeTabButton(this, label) { selectTab(idx) }.also { tabBar.addView(it) }
        }
        root.addView(tabBar)
        root.addView(View(this).apply {
            setBackgroundColor(Color.parseColor(UiKit.COLOR_BORDER))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this@MainActivity, 1))
        })

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        batchTabView = BatchTabView(
            context = this,
            repository = repository,
            onPickSourceFolder = { openTreePicker(REQ_PICK_SOURCE) },
            onPickDestinationRoot = { openTreePicker(REQ_PICK_DEST) }
        )
        directoryTabView = DirectoryTabView(this, repository)

        val autoClickerView = buildAutoClickerTab()
        val batchView = batchTabView.createView()
        val directoryView = directoryTabView.createView()
        val guideLogsView = buildGuideLogsTab()

        tabViews = listOf(autoClickerView, batchView, directoryView, guideLogsView)
        tabViews.forEach { contentFrame.addView(it) }
        root.addView(contentFrame)

        setContentView(root)
        selectTab(0)
        refreshAllUi()
    }

    override fun onStart() {
        super.onStart()
        repository.addListener(repoListener)
        SurahIndexerAccessibilityService.addStateListener(serviceListener)
        refreshAllUi()
    }

    override fun onStop() {
        repository.removeListener(repoListener)
        SurahIndexerAccessibilityService.removeStateListener(serviceListener)
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentTab != 0) {
            selectTab(0)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun selectTab(index: Int) {
        currentTab = index
        tabViews.forEachIndexed { idx, view ->
            view.visibility = if (idx == index) View.VISIBLE else View.GONE
        }
        tabButtons.forEachIndexed { idx, btn ->
            if (idx == index) {
                btn.setTextColor(Color.parseColor(UiKit.COLOR_ACCENT))
                btn.setBackgroundColor(Color.parseColor(UiKit.COLOR_ACCENT_SOFT))
            } else {
                btn.setTextColor(Color.parseColor(UiKit.COLOR_TEXT_SECONDARY))
                btn.setBackgroundColor(Color.parseColor(UiKit.COLOR_SURFACE))
            }
        }
    }

    private fun buildAutoClickerTab(): View {
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 16))
        }

        val serviceCard = UiKit.makeSectionContainer(this)
        serviceCard.addView(UiKit.makeSectionTitle(this, "Accessibility Auto-Clicker"))
        serviceStatusTv = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 8))
        }
        serviceCard.addView(serviceStatusTv)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiKit.dp(this@MainActivity, 8), 0, UiKit.dp(this@MainActivity, 6))
        }
        val enableBtn = UiKit.makeActionButton(this, "Enable Service", primary = false) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 6)
            }
        }
        toggleOverlayBtn = UiKit.makeActionButton(this, "Show Floating HUD", primary = true) {
            if (!SurahIndexerAccessibilityService.isServiceEnabled(this)) {
                Toast.makeText(this, "Enable Surah Indexer in Accessibility Settings first", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } else {
                val toggled = SurahIndexerAccessibilityService.toggleOverlay()
                if (!toggled) {
                    Toast.makeText(this, "Service is still connecting; try again in a second", Toast.LENGTH_SHORT).show()
                }
                refreshServiceStatusUi()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnRow.addView(enableBtn)
        btnRow.addView(toggleOverlayBtn)
        serviceCard.addView(btnRow)

        serviceCard.addView(
            UiKit.makeActionButton(this, "Open File Manager") {
                launchFileManager()
            }
        )
        root.addView(serviceCard)

        val scriptCard = UiKit.makeSectionContainer(this)
        scriptCard.addView(UiKit.makeSectionTitle(this, "Post-Selection Action & Destination Script"))

        val modeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        moveRadio = RadioButton(this).apply {
            text = "Move"
            minHeight = UiKit.dp(this@MainActivity, 48)
            setPadding(0, 0, UiKit.dp(this@MainActivity, 18), 0)
        }
        copyRadio = RadioButton(this).apply {
            text = "Copy"
            minHeight = UiKit.dp(this@MainActivity, 48)
        }
        modeGroup.addView(moveRadio)
        modeGroup.addView(copyRadio)
        modeGroup.setOnCheckedChangeListener { _, checkedId ->
            if (suppressFieldWatchers) return@setOnCheckedChangeListener
            val mode = if (checkedId == copyRadio.id) OperationMode.COPY else OperationMode.MOVE
            repository.updateConfig { it.copy(operationMode = mode) }
        }
        scriptCard.addView(modeGroup)

        scriptInputEt = EditText(this).apply {
            hint = "e.g. %SDCARD%/Music"
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            minHeight = UiKit.dp(this@MainActivity, 48)
            background = UiKit.boxDrawable(this@MainActivity, UiKit.COLOR_SURFACE, UiKit.COLOR_BORDER, 4)
            setPadding(UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (suppressFieldWatchers) return
                    val raw = s?.toString().orEmpty()
                    repository.updateConfig { it.copy(destinationScript = raw) }
                    updateScriptValidationText(raw)
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        scriptCard.addView(scriptInputEt)

        scriptValidationTv = UiKit.makeBodyText(this, "").apply {
            setPadding(0, UiKit.dp(this@MainActivity, 6), 0, UiKit.dp(this@MainActivity, 6))
        }
        scriptCard.addView(scriptValidationTv)

        val presetScroll = HorizontalScrollView(this)
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        PathScriptParser.presetScripts.forEach { preset ->
            val btn = UiKit.makeActionButton(this, preset) {
                scriptInputEt.setText(preset)
            }.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = UiKit.dp(this@MainActivity, 6)
                }
            }
            presetRow.addView(btn)
        }
        presetScroll.addView(presetRow)
        scriptCard.addView(presetScroll)
        root.addView(scriptCard)

        val rangeCard = UiKit.makeSectionContainer(this)
        rangeCard.addView(UiKit.makeSectionTitle(this, "Surah Range (1-114) & Gesture Timing"))

        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiKit.dp(this@MainActivity, 4), 0, UiKit.dp(this@MainActivity, 8))
        }
        startSurahEt = EditText(this).apply {
            hint = "Start (1)"
            inputType = InputType.TYPE_CLASS_NUMBER
            minHeight = UiKit.dp(this@MainActivity, 48)
            background = UiKit.boxDrawable(this@MainActivity, UiKit.COLOR_SURFACE, UiKit.COLOR_BORDER, 4)
            setPadding(UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 6))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 6)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (suppressFieldWatchers) return
                    val v = s?.toString()?.toIntOrNull() ?: return
                    if (v in 1..114) repository.updateConfig { it.copy(startSurah = v) }
                }
            })
        }
        endSurahEt = EditText(this).apply {
            hint = "End (114)"
            inputType = InputType.TYPE_CLASS_NUMBER
            minHeight = UiKit.dp(this@MainActivity, 48)
            background = UiKit.boxDrawable(this@MainActivity, UiKit.COLOR_SURFACE, UiKit.COLOR_BORDER, 4)
            setPadding(UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 6))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (suppressFieldWatchers) return
                    val v = s?.toString()?.toIntOrNull() ?: return
                    if (v in 1..114) repository.updateConfig { it.copy(endSurah = v) }
                }
            })
        }
        rangeRow.addView(startSurahEt)
        rangeRow.addView(endSurahEt)
        rangeCard.addView(rangeRow)

        tapDelayLabel = UiKit.makeBodyText(this, "Tap delay: 320 ms", UiKit.COLOR_TEXT_PRIMARY)
        rangeCard.addView(tapDelayLabel)
        tapDelayBar = makeSeekBar(1900) { progress ->
            val ms = 100 + progress
            tapDelayLabel.text = "Tap delay: $ms ms"
            repository.updateConfig { it.copy(tapDelayMs = ms) }
        }
        rangeCard.addView(tapDelayBar)

        longPressLabel = UiKit.makeBodyText(this, "First Surah long-press: 650 ms", UiKit.COLOR_TEXT_PRIMARY)
        rangeCard.addView(longPressLabel)
        longPressBar = makeSeekBar(1700) { progress ->
            val ms = 300 + progress
            longPressLabel.text = "First Surah long-press: $ms ms"
            repository.updateConfig { it.copy(longPressMs = ms) }
        }
        rangeCard.addView(longPressBar)

        scrollWaitLabel = UiKit.makeBodyText(this, "Scroll wait: 550 ms", UiKit.COLOR_TEXT_PRIMARY)
        rangeCard.addView(scrollWaitLabel)
        scrollWaitBar = makeSeekBar(2350) { progress ->
            val ms = 150 + progress
            scrollWaitLabel.text = "Scroll wait: $ms ms"
            repository.updateConfig { it.copy(scrollWaitMs = ms) }
        }
        rangeCard.addView(scrollWaitBar)

        autoScrollCheck = CheckBox(this).apply {
            text = "Auto-scroll file manager list to find Surahs"
            minHeight = UiKit.dp(this@MainActivity, 48)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setOnCheckedChangeListener { _, checked ->
                if (!suppressFieldWatchers) {
                    repository.updateConfig { it.copy(autoScrollToFind = checked) }
                }
            }
        }
        autoActionCheck = CheckBox(this).apply {
            text = "Auto-tap Move/Copy & navigate script path after selection"
            minHeight = UiKit.dp(this@MainActivity, 48)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setOnCheckedChangeListener { _, checked ->
                if (!suppressFieldWatchers) {
                    repository.updateConfig { it.copy(autoTapActionAfterSelect = checked) }
                }
            }
        }
        rangeCard.addView(autoScrollCheck)
        rangeCard.addView(autoActionCheck)

        root.addView(rangeCard)
        scroll.addView(root)
        return scroll
    }

    private fun makeSeekBar(maxVal: Int, onStop: (Int) -> Unit): SeekBar {
        return SeekBar(this).apply {
            max = maxVal
            setPadding(UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 10))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) onStop(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
    }

    private fun buildGuideLogsTab(): View {
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 16))
        }

        val guideCard = UiKit.makeSectionContainer(this)
        guideCard.addView(UiKit.makeSectionTitle(this, "How to Use Surah Indexer"))
        guideCard.addView(
            UiKit.makeBodyText(
                this,
                "Method 1 — File Manager Auto-Clicker (Floating HUD):\n" +
                    "1. Tap 'Enable Service' and enable 'Surah Indexer Auto-Selector'.\n" +
                    "2. Choose Move or Copy and set your destination script (e.g. %SDCARD%/Music).\n" +
                    "3. Tap 'Show Floating HUD', open your File Manager folder containing Surah files, and tap Start on the HUD.\n" +
                    "4. The service long-presses Surah #1, single-taps #2..#114 in exact Quranic order, and runs Move/Copy.\n\n" +
                    "Method 2 — Direct SAF Batch Indexer:\n" +
                    "1. Open the 'Batch SAF' tab.\n" +
                    "2. Pick your Source Folder and Destination Root (e.g. SD card).\n" +
                    "3. Tap 'Scan Folder', optionally enable '001_..114_' filename prefixing, and run Move/Copy directly."
            )
        )
        root.addView(guideCard)

        val logsCard = UiKit.makeSectionContainer(this)
        val logsHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        logsHeader.addView(
            UiKit.makeSectionTitle(this, "Activity Logs").apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        logsHeader.addView(
            UiKit.makeActionButton(this, "Clear Logs") {
                repository.clearLogs()
            }
        )
        logsCard.addView(logsHeader)

        logsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, UiKit.dp(this@MainActivity, 6), 0, 0)
        }
        logsCard.addView(logsContainer)
        root.addView(logsCard)

        scroll.addView(root)
        return scroll
    }

    private fun refreshAllUi() {
        val cfg = repository.currentConfig
        suppressFieldWatchers = true

        if (cfg.operationMode == OperationMode.COPY) {
            copyRadio.isChecked = true
        } else {
            moveRadio.isChecked = true
        }
        if (scriptInputEt.text.toString() != cfg.destinationScript) {
            scriptInputEt.setText(cfg.destinationScript)
        }
        updateScriptValidationText(cfg.destinationScript)

        if (startSurahEt.text.toString() != cfg.startSurah.toString() && !startSurahEt.hasFocus()) {
            startSurahEt.setText(cfg.startSurah.toString())
        }
        if (endSurahEt.text.toString() != cfg.endSurah.toString() && !endSurahEt.hasFocus()) {
            endSurahEt.setText(cfg.endSurah.toString())
        }

        tapDelayBar.progress = (cfg.tapDelayMs - 100).coerceIn(0, tapDelayBar.max)
        tapDelayLabel.text = "Tap delay: ${cfg.tapDelayMs} ms"

        longPressBar.progress = (cfg.longPressMs - 300).coerceIn(0, longPressBar.max)
        longPressLabel.text = "First Surah long-press: ${cfg.longPressMs} ms"

        scrollWaitBar.progress = (cfg.scrollWaitMs - 150).coerceIn(0, scrollWaitBar.max)
        scrollWaitLabel.text = "Scroll wait: ${cfg.scrollWaitMs} ms"

        autoScrollCheck.isChecked = cfg.autoScrollToFind
        autoActionCheck.isChecked = cfg.autoTapActionAfterSelect

        suppressFieldWatchers = false

        refreshServiceStatusUi()
        batchTabView.refreshFromConfig()
        directoryTabView.refreshList()
        renderLogs()
    }

    private fun refreshServiceStatusUi() {
        val enabled = SurahIndexerAccessibilityService.isServiceEnabled(this)
        val overlayShowing = SurahIndexerAccessibilityService.isOverlayVisible()
        if (enabled) {
            serviceStatusTv.text = if (overlayShowing) {
                "Status: Accessibility ACTIVE • Floating HUD visible"
            } else {
                "Status: Accessibility ACTIVE • Ready to launch HUD"
            }
            serviceStatusTv.setTextColor(Color.parseColor(UiKit.COLOR_ACCENT))
            serviceStatusTv.background = UiKit.boxDrawable(this, UiKit.COLOR_ACCENT_SOFT, UiKit.COLOR_ACCENT, 4)
        } else {
            serviceStatusTv.text = "Status: Accessibility Service OFF — Tap 'Enable Service' below"
            serviceStatusTv.setTextColor(Color.parseColor(UiKit.COLOR_WARN_TEXT))
            serviceStatusTv.background = UiKit.boxDrawable(this, UiKit.COLOR_WARN_BG, UiKit.COLOR_WARN_TEXT, 4)
        }
        toggleOverlayBtn.text = if (overlayShowing) "Hide Floating HUD" else "Show Floating HUD"
    }

    private fun updateScriptValidationText(raw: String) {
        val parsed = PathScriptParser.parse(raw)
        scriptValidationTv.text = parsed.validationMessage
        scriptValidationTv.setTextColor(
            Color.parseColor(if (parsed.isValid) UiKit.COLOR_ACCENT else UiKit.COLOR_WARN_TEXT)
        )
    }

    private fun renderLogs() {
        if (!::logsContainer.isInitialized) return
        logsContainer.removeAllViews()
        val logs = repository.currentLogs
        if (logs.isEmpty()) {
            logsContainer.addView(UiKit.makeBodyText(this, "No automation or batch operations recorded yet."))
            return
        }
        logs.forEachIndexed { idx, entry ->
            val statusTag = if (entry.isSuccess) "OK" else "ERR"
            val tv = UiKit.makeBodyText(
                this,
                "[$statusTag] ${entry.timestampFormatted} • ${entry.mode}\n${entry.summary} (${entry.targetPath})",
                if (entry.isSuccess) UiKit.COLOR_TEXT_PRIMARY else UiKit.COLOR_WARN_TEXT
            )
            logsContainer.addView(tv)
            if (idx < logs.lastIndex) {
                logsContainer.addView(UiKit.makeDivider(this))
            }
        }
    }

    private fun openTreePicker(requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, requestCode)
        }.onFailure {
            Toast.makeText(this, "No document picker available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val treeUri = data.data ?: return

        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { contentResolver.takePersistableUriPermission(treeUri, flags) }

        when (requestCode) {
            REQ_PICK_SOURCE -> {
                repository.updateConfig { it.copy(sourceTreeUri = treeUri.toString()) }
                Toast.makeText(this, "Source folder selected", Toast.LENGTH_SHORT).show()
            }
            REQ_PICK_DEST -> {
                repository.updateConfig { it.copy(destinationRootUri = treeUri.toString()) }
                Toast.makeText(this, "Destination root selected", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun launchFileManager() {
        val candidates = listOf(
            "com.sec.android.app.myfiles",
            "com.google.android.apps.nbu.files",
            "com.google.android.documentsui",
            "com.android.documentsui",
            "pl.solidexplorer2",
            "com.mi.android.globalFileexplorer"
        )
        for (pkg in candidates) {
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                startActivity(launch)
                return
            }
        }
        val filesIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_FILES)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (filesIntent.resolveActivity(packageManager) != null) {
            startActivity(filesIntent)
            return
        }
        val docsIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                DocumentsContract.buildRootsUri("com.android.externalstorage.documents"),
                DocumentsContract.Root.MIME_TYPE_ITEM
            )
        }
        runCatching { startActivity(docsIntent) }.onFailure {
            Toast.makeText(this, "Open your preferred File Manager from the home screen", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val REQ_PICK_SOURCE = 2001
        private const val REQ_PICK_DEST = 2002
    }
}
