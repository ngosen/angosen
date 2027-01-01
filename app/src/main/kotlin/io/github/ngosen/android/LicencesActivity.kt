package io.github.ngosen.android

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Layout
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.IOException

/**
 * Where the source is, and where the dictionaries and libraries come from under which licences.
 * Lists the notices the build packs into the assets, so a new data file or crate shows up without
 * a change here; with [EXTRA_ASSET] it shows one of them in full.
 */
class LicencesActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_licences)
        content = findViewById(R.id.content)
        scroll = findViewById(R.id.scroll)
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        applyInsets(scroll)
        val asset = intent.getStringExtra(EXTRA_ASSET)
        if (asset == null) {
            showList()
        } else {
            showText(asset, intent.getStringExtra(EXTRA_TITLE) ?: asset, savedInstanceState?.getInt(STATE_SCROLL) ?: 0)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SCROLL, scroll.scrollY)
    }

    private fun showList() {
        title(getString(R.string.licences_title))
        findViewById<TextView>(R.id.lead).apply {
            visibility = View.VISIBLE
            setText(R.string.licences_lead)
        }

        // The exact commits this build is made from: the source a licence asks to point to.
        section(R.string.licences_source)
        for (source in read(SOURCES)?.let(LicenceText::sources).orEmpty()) {
            val name = SOURCE_NAMES[source.name]?.let(::getString) ?: source.name
            val summary = listOf(source.repository.removePrefix("https://"), source.commit.take(7), source.licence)
                .filter { it.isNotEmpty() }.joinToString(" · ")
            row(name, summary) { open(source.url) }
        }

        section(R.string.licences_data)
        // A file both shipped and compiled in is listed once.
        val shipped = notices("words") + notices("emoji") + notices("sounds") + notices("fonts")
        val names = shipped.map { it.substringAfterLast('/') }.toSet()
        for (path in shipped + notices("licenses/data").filter { it.substringAfterLast('/') !in names }) {
            val file = path.substringAfterLast('/').removeSuffix(".license")
            val name = DATA_NAMES[file]?.let(::getString) ?: file
            row(name, read(path)?.let(LicenceText::spdx)) { showAsset(path, name) }
        }

        section(R.string.licences_libraries)
        val libraries = getString(R.string.libraries)
        val crates = read(CRATES)?.let(LicenceText::crates) ?: 0
        row(libraries, if (crates > 0) getString(R.string.libraries_summary, crates) else null) {
            showAsset(CRATES, libraries)
        }
        val std = getString(R.string.libraries_std)
        row(std, getString(R.string.libraries_std_summary)) { showAsset(RUST_STD, std) }
        val runtime = getString(R.string.libraries_runtime)
        row(runtime, getString(R.string.libraries_runtime_summary)) { showAsset(RUNTIME, runtime) }
        val adapted = getString(R.string.libraries_adapted)
        row(adapted, getString(R.string.libraries_adapted_summary)) { showAsset(ADAPTED, adapted) }

        section(R.string.licences_texts)
        for (file in list(TEXTS)) {
            val id = file.removeSuffix(".txt")
            val name = TEXT_NAMES[id]?.let(::getString) ?: id
            row(name, id) { showAsset("$TEXTS/$file", name) }
        }
    }

    // Layout's line break constants: LineBreaker, which lint asks for, has the same values from API 29.
    @SuppressLint("WrongConstant")
    private fun showText(asset: String, name: String, restoreY: Int) {
        title(name)
        val text = read(asset)?.let(LicenceText::reflow) ?: getString(R.string.licences_unreadable)
        // Laying out a long text at once holds the page back (the Rust notices are 225 KB): it
        // goes in a piece per frame instead, with plain line breaks, the balanced ones cost more.
        val parts = LicenceText.chunks(text, CHUNK)
        fun add(i: Int) {
            val view = layoutInflater.inflate(R.layout.licence_text, content, false) as TextView
            view.text = parts[i]
            if (parts.size > 1) {
                view.breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
                view.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                if (i > 0) (view.layoutParams as ViewGroup.MarginLayoutParams).topMargin = 0
            }
            content.addView(view)
            if (i + 1 < parts.size) {
                content.postOnAnimation { if (!isDestroyed) add(i + 1) }
            } else if (restoreY > 0) {
                // The scroll view restored its place before the text was all in, and fell short.
                scroll.post { scroll.scrollTo(0, restoreY) }
            }
        }
        add(0)
    }

    private fun notices(dir: String) = list(dir).filter { it.endsWith(".license") }.map { "$dir/$it" }

    // The build packs these files; a missing one must not take the screen down with it.
    private fun list(dir: String): List<String> =
        try { assets.list(dir).orEmpty().sorted() } catch (_: IOException) { emptyList() }

    private fun read(path: String): String? =
        try { assets.open(path).bufferedReader().use { it.readText() } } catch (_: IOException) { null }

    private fun showAsset(path: String, name: String) {
        startActivity(
            Intent(this, LicencesActivity::class.java)
                .putExtra(EXTRA_ASSET, path)
                .putExtra(EXTRA_TITLE, name),
        )
    }

    /** In the browser: the app itself has no network access. */
    private fun open(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.licences_no_browser, url), Toast.LENGTH_LONG).show()
        }
    }

    private fun title(text: String) {
        val view = findViewById<TextView>(R.id.title)
        view.text = text
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) view.isAccessibilityHeading = true
        setTitle(text)
    }

    private fun section(text: Int) {
        val view = layoutInflater.inflate(R.layout.licence_section, content, false) as TextView
        view.setText(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) view.isAccessibilityHeading = true
        content.addView(view)
    }

    private fun row(title: String, summary: String?, onClick: () -> Unit) {
        val row = layoutInflater.inflate(R.layout.licence_row, content, false)
        row.findViewById<TextView>(R.id.row_title).text = title
        row.findViewById<TextView>(R.id.row_summary).apply {
            text = summary
            visibility = if (summary.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        row.setOnClickListener { onClick() }
        // Each row opens something: say so, as a button would.
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
        content.addView(row)
    }

    /** Edge to edge on Android 11+, as the settings screen is: content stays clear of the bars. */
    private fun applyInsets(scroll: ScrollView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        window.setDecorFitsSystemWindows(false)
        val base = scroll.paddingTop
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, base + bars.top, bars.right, bars.bottom)
            insets
        }
    }

    companion object {
        const val EXTRA_ASSET = "io.github.ngosen.android.extra.ASSET"
        const val EXTRA_TITLE = "io.github.ngosen.android.extra.TITLE"

        private const val SOURCES = "licenses/source.txt"
        private const val CRATES = "licenses/crates.txt"
        private const val RUST_STD = "licenses/rust-std.txt"
        private const val RUNTIME = "licenses/runtime.txt"
        private const val ADAPTED = "licenses/adapted.txt"
        private const val CHUNK = 8_000
        private const val STATE_SCROLL = "scroll"
        private const val TEXTS = "licenses/texts"

        private val SOURCE_NAMES = mapOf(
            "ngosen-android" to R.string.source_app,
            "ngosen-bamboo" to R.string.source_core,
            "timsen" to R.string.source_timsen,
        )

        /** Names for the data files users meet; others show their file name. */
        private val DATA_NAMES = mapOf(
            "diacritics.timsen" to R.string.data_timsen,
            "diacritics.names" to R.string.data_names,
            "english-common.txt" to R.string.data_english_common,
            "english-offers.txt" to R.string.data_english_offers,
            "keep-words.txt" to R.string.data_keep_words,
            "chat-shorthand.tsv" to R.string.data_chat_shorthand,
            "emoji.txt" to R.string.data_emoji,
            "nunito.ttf" to R.string.data_font_nunito,
            "baloo2.ttf" to R.string.data_font_baloo,
            "lora.ttf" to R.string.data_font_lora,
            "patrickhand.ttf" to R.string.data_font_patrick,
            "kbsim" to R.string.data_sounds,
            "vietnamese.cm.dict" to R.string.data_vietnamese_dict,
        )

        private val TEXT_NAMES = mapOf(
            "DATA-CREDITS" to R.string.licences_data_credits,
            "NOTICE" to R.string.text_notice,
            "PolyForm-Noncommercial-1.0.0" to R.string.text_polyform,
            "LGPL-2.1-or-later" to R.string.text_lgpl21,
            "CC-BY-SA-4.0" to R.string.text_cc_by_sa4,
            "ODC-By-1.0" to R.string.text_odc_by1,
            "Unicode-3.0" to R.string.text_unicode3,
        )
    }
}
