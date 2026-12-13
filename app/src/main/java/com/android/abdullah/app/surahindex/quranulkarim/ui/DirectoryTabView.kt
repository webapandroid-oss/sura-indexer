package com.android.abdullah.app.surahindex.quranulkarim.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.android.abdullah.app.surahindex.quranulkarim.data.SettingsRepository
import com.android.abdullah.app.surahindex.quranulkarim.domain.SurahCatalog
import com.android.abdullah.app.surahindex.quranulkarim.domain.SurahEntry

class DirectoryTabView(
    private val context: Context,
    private val repository: SettingsRepository
) {
    private var filteredSurahs: List<SurahEntry> = SurahCatalog.allSurahs
    private lateinit var adapter: SurahListAdapter

    fun createView(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 8))
        }

        val headerCard = UiKit.makeSectionContainer(context)
        headerCard.addView(UiKit.makeSectionTitle(context, "114 Surahs Directory & Aliases"))
        headerCard.addView(
            UiKit.makeBodyText(
                context,
                "Tap any Surah to add custom filename keywords so unusual MP3 names still match 1-114."
            )
        )

        val searchBox = EditText(context).apply {
            hint = "Search by number, English, Arabic, or meaning..."
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            minHeight = UiKit.dp(context, 48)
            background = UiKit.boxDrawable(context, UiKit.COLOR_SURFACE, UiKit.COLOR_BORDER, 4)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = UiKit.dp(context, 8)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    applyFilter(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        headerCard.addView(searchBox)
        root.addView(headerCard)

        adapter = SurahListAdapter()
        val listView = ListView(context).apply {
            dividerHeight = UiKit.dp(context, 1)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            this.adapter = this@DirectoryTabView.adapter
            setOnItemClickListener { _, _, position, _ ->
                val surah = filteredSurahs.getOrNull(position) ?: return@setOnItemClickListener
                showAliasDialog(surah)
            }
        }
        root.addView(listView)
        return root
    }

    fun refreshList() {
        if (::adapter.isInitialized) {
            adapter.notifyDataSetChanged()
        }
    }

    private fun applyFilter(query: String) {
        val q = query.trim().lowercase()
        val customAliases = repository.currentConfig.customAliases
        filteredSurahs = if (q.isEmpty()) {
            SurahCatalog.allSurahs
        } else {
            SurahCatalog.allSurahs.filter { s ->
                s.number.toString() == q ||
                    s.number.toString().padStart(3, '0').contains(q) ||
                    s.name.lowercase().contains(q) ||
                    s.arabicName.contains(q) ||
                    s.englishMeaning.lowercase().contains(q) ||
                    s.aliases.any { it.lowercase().contains(q) } ||
                    (customAliases[s.number]?.any { it.lowercase().contains(q) } == true)
            }
        }
        adapter.notifyDataSetChanged()
    }

    private fun showAliasDialog(surah: SurahEntry) {
        val currentExtras = repository.currentConfig.customAliases[surah.number].orEmpty()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 18), UiKit.dp(context, 12), UiKit.dp(context, 18), UiKit.dp(context, 8))
        }
        val infoTv = UiKit.makeBodyText(
            context,
            "${surah.arabicName} • ${surah.englishMeaning} • ${surah.ayahCount} ayahs (${surah.revelationType})\n" +
                "Built-in aliases: ${surah.aliases.take(4).joinToString(", ")}"
        )
        layout.addView(infoTv)

        val input = EditText(context).apply {
            hint = "Comma-separated custom aliases (e.g. surah_${surah.number}, my_recitation)"
            setText(currentExtras.joinToString(", "))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            minHeight = UiKit.dp(context, 48)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = UiKit.dp(context, 10)
            }
        }
        layout.addView(input)

        AlertDialog.Builder(context)
            .setTitle("#${surah.number.toString().padStart(3, '0')} ${surah.name}")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                val parsed = input.text.toString()
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                repository.updateConfig { cfg ->
                    val nextMap = cfg.customAliases.toMutableMap()
                    if (parsed.isEmpty()) nextMap.remove(surah.number) else nextMap[surah.number] = parsed
                    cfg.copy(customAliases = nextMap)
                }
                Toast.makeText(context, "Saved aliases for ${surah.name}", Toast.LENGTH_SHORT).show()
                adapter.notifyDataSetChanged()
            }
            .setNeutralButton("Clear") { _, _ ->
                repository.updateConfig { cfg ->
                    val nextMap = cfg.customAliases.toMutableMap().apply { remove(surah.number) }
                    cfg.copy(customAliases = nextMap)
                }
                adapter.notifyDataSetChanged()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private inner class SurahListAdapter : BaseAdapter() {
        override fun getCount(): Int = filteredSurahs.size
        override fun getItem(position: Int): Any = filteredSurahs[position]
        override fun getItemId(position: Int): Long = filteredSurahs[position].number.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val tv = (convertView as? TextView) ?: TextView(context).apply {
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10))
                minHeight = UiKit.dp(context, 52)
                setBackgroundColor(Color.WHITE)
            }
            val surah = filteredSurahs[position]
            val extras = repository.currentConfig.customAliases[surah.number].orEmpty()
            val numStr = surah.number.toString().padStart(3, '0')
            val extraLine = if (extras.isNotEmpty()) "\nCustom: ${extras.joinToString(", ")}" else ""
            tv.text = "#$numStr  ${surah.name} (${surah.arabicName})\n" +
                "${surah.englishMeaning} • ${surah.ayahCount} ayahs • ${surah.revelationType}$extraLine"
            tv.setTextColor(Color.parseColor(UiKit.COLOR_TEXT_PRIMARY))
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            return tv
        }
    }
}
