package com.android.abdullah.app.surahindex.quranulkarim.ui

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.android.abdullah.app.surahindex.quranulkarim.data.SafBatchEngine
import com.android.abdullah.app.surahindex.quranulkarim.data.SettingsRepository
import com.android.abdullah.app.surahindex.quranulkarim.domain.BatchFileItem
import com.android.abdullah.app.surahindex.quranulkarim.domain.PathScriptParser
import java.util.concurrent.Executors

class BatchTabView(
    private val context: Context,
    private val repository: SettingsRepository,
    private val onPickSourceFolder: () -> Unit,
    private val onPickDestinationRoot: () -> Unit
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var scannedItems: List<BatchFileItem> = emptyList()
    private var isBusy = false

    private lateinit var sourcePathTv: TextView
    private lateinit var destPathTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var prefixCheckBox: CheckBox
    private lateinit var scanBtn: Button
    private lateinit var executeBtn: Button
    private lateinit var selectAllMatchedBtn: Button
    private lateinit var itemsContainer: LinearLayout

    fun createView(): View {
        val scroll = ScrollView(context).apply {
            isFillViewport = true
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 16))
        }

        val folderCard = UiKit.makeSectionContainer(context)
        folderCard.addView(UiKit.makeSectionTitle(context, "SAF Folder Selection"))
        folderCard.addView(
            UiKit.makeBodyText(
                context,
                "Pick your source Surah audio folder and destination root (e.g. SD card) without storage permissions."
            )
        )

        sourcePathTv = UiKit.makeBodyText(context, "Source: Not selected", UiKit.COLOR_TEXT_PRIMARY).apply {
            setPadding(0, UiKit.dp(context, 8), 0, UiKit.dp(context, 4))
        }
        folderCard.addView(sourcePathTv)
        folderCard.addView(
            UiKit.makeActionButton(context, "Pick Source Folder") { onPickSourceFolder() }
        )

        destPathTv = UiKit.makeBodyText(context, "Destination Root: Not selected", UiKit.COLOR_TEXT_PRIMARY).apply {
            setPadding(0, UiKit.dp(context, 10), 0, UiKit.dp(context, 4))
        }
        folderCard.addView(destPathTv)
        folderCard.addView(
            UiKit.makeActionButton(context, "Pick Destination Root (SD Card / Internal)") {
                onPickDestinationRoot()
            }
        )
        root.addView(folderCard)

        val actionCard = UiKit.makeSectionContainer(context)
        actionCard.addView(UiKit.makeSectionTitle(context, "Batch Indexer & Transfer"))

        prefixCheckBox = CheckBox(context).apply {
            text = "Prefix filenames with 001_ .. 114_ for exact order"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            minHeight = UiKit.dp(context, 48)
            isChecked = repository.currentConfig.prefixWithIndex
            setOnCheckedChangeListener { _, checked ->
                repository.updateConfig { it.copy(prefixWithIndex = checked) }
            }
        }
        actionCard.addView(prefixCheckBox)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, UiKit.dp(context, 4), 0, UiKit.dp(context, 6))
        }
        scanBtn = UiKit.makeActionButton(context, "Scan Folder", primary = false) {
            runScan()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        }
        executeBtn = UiKit.makeActionButton(context, "Run Move/Copy", primary = true) {
            runTransfer()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnRow.addView(scanBtn)
        btnRow.addView(executeBtn)
        actionCard.addView(btnRow)

        selectAllMatchedBtn = UiKit.makeActionButton(context, "Select All Matched (1-114)") {
            scannedItems = scannedItems.map { item ->
                item.copy(selectedForTransfer = item.matchedSurah != null)
            }
            renderScannedList()
        }
        actionCard.addView(selectAllMatchedBtn)

        statusTv = UiKit.makeBodyText(context, "Ready. Pick a source folder and tap Scan Folder.").apply {
            setPadding(0, UiKit.dp(context, 8), 0, 0)
        }
        actionCard.addView(statusTv)
        root.addView(actionCard)

        val listCard = UiKit.makeSectionContainer(context)
        listCard.addView(UiKit.makeSectionTitle(context, "Scanned Files (Quranic Order 1-114)"))
        itemsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        listCard.addView(itemsContainer)
        root.addView(listCard)

        scroll.addView(root)
        refreshFromConfig()
        renderScannedList()
        return scroll
    }

    fun refreshFromConfig() {
        if (!::sourcePathTv.isInitialized) return
        val cfg = repository.currentConfig
        val parsed = PathScriptParser.parse(cfg.destinationScript)
        sourcePathTv.text = "Source: ${SafBatchEngine.describeTreeUri(cfg.sourceTreeUri)}"
        destPathTv.text = "Destination Root: ${SafBatchEngine.describeTreeUri(cfg.destinationRootUri)}\nSubfolder script: ${parsed.humanReadableTarget}"
        prefixCheckBox.isChecked = cfg.prefixWithIndex
        executeBtn.text = "Run ${cfg.operationMode.label}"
    }

    private fun runScan() {
        if (isBusy) return
        val cfg = repository.currentConfig
        val sourceUri = cfg.sourceTreeUri
        if (sourceUri.isNullOrBlank()) {
            Toast.makeText(context, "Pick a source folder first", Toast.LENGTH_SHORT).show()
            return
        }

        isBusy = true
        updateBusyState()
        statusTv.text = "Scanning source folder..."

        executor.execute {
            val result = runCatching {
                SafBatchEngine.scanSourceFolder(context, sourceUri, cfg) { count ->
                    mainHandler.post {
                        statusTv.text = "Scanned $count files..."
                    }
                }
            }
            mainHandler.post {
                isBusy = false
                updateBusyState()
                result.onSuccess { items ->
                    scannedItems = items
                    val matched = items.count { it.matchedSurah != null }
                    val unmatched = items.size - matched
                    statusTv.text = "Found ${items.size} files: $matched matched Surahs, $unmatched unmatched."
                    renderScannedList()
                }.onFailure { err ->
                    statusTv.text = "Scan failed: ${err.message ?: "Unknown error"}"
                }
            }
        }
    }

    private fun runTransfer() {
        if (isBusy) return
        val cfg = repository.currentConfig
        val destUri = cfg.destinationRootUri
        if (destUri.isNullOrBlank()) {
            Toast.makeText(context, "Pick a destination root folder first", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = scannedItems.filter { it.selectedForTransfer }
        if (selected.isEmpty()) {
            Toast.makeText(context, "No files selected. Scan folder first.", Toast.LENGTH_SHORT).show()
            return
        }

        isBusy = true
        updateBusyState()
        statusTv.text = "Starting ${cfg.operationMode.label} for ${selected.size} files..."

        executor.execute {
            val result = runCatching {
                SafBatchEngine.executeBatchTransfer(
                    context = context,
                    items = scannedItems,
                    destRootTreeUriString = destUri,
                    config = cfg
                ) { idx, total, surahLabel, targetName ->
                    mainHandler.post {
                        statusTv.text = "${cfg.operationMode.label} $idx/$total: $surahLabel -> $targetName"
                    }
                }
            }
            mainHandler.post {
                isBusy = false
                updateBusyState()
                result.onSuccess { (okCount, failCount) ->
                    val parsed = PathScriptParser.parse(cfg.destinationScript)
                    val summary = "${cfg.operationMode.label} $okCount files ($failCount failed)"
                    statusTv.text = "Done! $summary"
                    repository.appendLogAsync(
                        mode = "SAF ${cfg.operationMode.label}",
                        summary = summary,
                        countProcessed = okCount,
                        targetPath = parsed.humanReadableTarget,
                        isSuccess = failCount == 0
                    )
                    if (cfg.operationMode.name == "MOVE" && okCount > 0) {
                        runScan()
                    }
                }.onFailure { err ->
                    statusTv.text = "Transfer error: ${err.message ?: "Unknown error"}"
                    repository.appendLogAsync(
                        mode = "SAF ${cfg.operationMode.label}",
                        summary = "Error: ${err.message}",
                        countProcessed = 0,
                        targetPath = cfg.destinationScript,
                        isSuccess = false
                    )
                }
            }
        }
    }

    private fun updateBusyState() {
        scanBtn.isEnabled = !isBusy
        executeBtn.isEnabled = !isBusy
        selectAllMatchedBtn.isEnabled = !isBusy
    }

    private fun renderScannedList() {
        itemsContainer.removeAllViews()
        if (scannedItems.isEmpty()) {
            itemsContainer.addView(
                UiKit.makeBodyText(context, "No files scanned yet. Pick a folder and tap Scan Folder.")
            )
            return
        }

        scannedItems.forEachIndexed { index, item ->
            val row = CheckBox(context).apply {
                isChecked = item.selectedForTransfer
                minHeight = UiKit.dp(context, 48)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                val surahTag = item.matchedSurah?.let {
                    "[#${it.number.toString().padStart(3, '0')} ${it.name}]"
                } ?: "[Unmatched]"
                text = "$surahTag ${item.fileName}\n(${item.matchedVia})"
                setTextColor(
                    Color.parseColor(
                        if (item.matchedSurah != null) UiKit.COLOR_TEXT_PRIMARY else UiKit.COLOR_TEXT_SECONDARY
                    )
                )
                setPadding(UiKit.dp(context, 4), UiKit.dp(context, 6), UiKit.dp(context, 4), UiKit.dp(context, 6))
                setOnCheckedChangeListener { _, checked ->
                    scannedItems = scannedItems.toMutableList().also { list ->
                        list[index] = item.copy(selectedForTransfer = checked)
                    }
                }
            }
            itemsContainer.addView(row)
            if (index < scannedItems.lastIndex) {
                itemsContainer.addView(UiKit.makeDivider(context))
            }
        }
    }
}
