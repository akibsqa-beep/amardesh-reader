package com.amardesh.reader

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amardesh.reader.databinding.ActivityMainBinding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var bookmarkStore: BookmarkStore

    private var currentTheme = ArticleHtmlBuilder.THEME_SEPIA
    private var sansFontEnabled = true
    private var isFullscreen = false
    private var activeCategory = AmarDeshApi.CATEGORIES.first()

    private val tabs = mutableListOf<ReaderTab>()
    private var activeTabIndex = -1
    private var currentScreen = Screen.HOME
    private val backStack = ArrayDeque<NavEntry>()

    private var articleWebView: WebView? = null
    private var hindRegular: Typeface? = null
    private var hindBold: Typeface? = null

    private val screenAwakeHandler = Handler(Looper.getMainLooper())
    private val clearKeepAwakeRunnable = Runnable {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    enum class Screen { HOME, READER }

    private sealed class NavEntry {
        data class Feed(val category: NewsCategory) : NavEntry()
        data class Article(val url: String, val title: String) : NavEntry()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        bookmarkStore = BookmarkStore(this)
        hindRegular = ResourcesCompat.getFont(this, R.font.hind_siliguri_regular)
        hindBold = ResourcesCompat.getFont(this, R.font.hind_siliguri_bold)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        currentTheme = prefs.getString(KEY_THEME, ArticleHtmlBuilder.THEME_SEPIA)
            ?: ArticleHtmlBuilder.THEME_SEPIA
        sansFontEnabled = prefs.getBoolean(KEY_SANS, true)

        tabs.add(ReaderTab(UUID.randomUUID().toString(), AmarDeshApi.BASE_ORIGIN, getString(R.string.app_name)))
        activeTabIndex = 0
        updateTabBadge()

        applyThemeChrome()
        setupListeners()
        setupBackNavigation()
        showFeed(activeCategory)
    }

    private fun setupListeners() {
        binding.navHome.setOnClickListener { showFeed(AmarDeshApi.CATEGORIES.first()) }
        binding.btnStyle.setOnClickListener { showStyleDialog() }
        binding.navBookmarks.setOnClickListener { showBookmarksSheet() }
        binding.navTabs.setOnClickListener { showTabsSheet() }
        binding.btnFullscreen.setOnClickListener { setFullscreen(true) }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isFullscreen) {
                    setFullscreen(false)
                    return
                }
                if (backStack.size > 1) {
                    backStack.removeLast()
                    when (val prev = backStack.last()) {
                        is NavEntry.Feed -> showFeed(prev.category, pushBack = false)
                        is NavEntry.Article -> openArticle(prev.url, prev.title, pushBack = false)
                    }
                    return
                }
                if (currentScreen != Screen.HOME) {
                    backStack.clear()
                    showFeed(activeCategory, pushBack = true)
                    return
                }
                finish()
            }
        })
    }

    private fun themeColors(): ThemeColors {
        return if (currentTheme == ArticleHtmlBuilder.THEME_SEPIA) {
            ThemeColors(
                canvas = Color.parseColor("#F2E8D5"),
                surface = Color.parseColor("#F7EFE0"),
                bar = Color.parseColor("#E7DBC3"),
                divider = Color.parseColor("#DACBB0"),
                accent = Color.parseColor("#0F5132"),
                text = Color.parseColor("#2C2216"),
                muted = Color.parseColor("#665540")
            )
        } else {
            ThemeColors(
                canvas = Color.parseColor("#F7F5F0"),
                surface = Color.parseColor("#FFFFFF"),
                bar = Color.parseColor("#F0EDE6"),
                divider = Color.parseColor("#E2DDD3"),
                accent = Color.parseColor("#0B4D3E"),
                text = Color.parseColor("#1B1F1E"),
                muted = Color.parseColor("#58615D")
            )
        }
    }

    private data class ThemeColors(
        val canvas: Int,
        val surface: Int,
        val bar: Int,
        val divider: Int,
        val accent: Int,
        val text: Int,
        val muted: Int
    )

    private fun applyThemeChrome() {
        val c = themeColors()
        binding.rootContainer.setBackgroundColor(c.canvas)
        binding.topBar.setBackgroundColor(c.bar)
        binding.bottomBar.setBackgroundColor(c.bar)
        binding.topDivider.setBackgroundColor(c.divider)
        binding.bottomDivider.setBackgroundColor(c.divider)
        binding.tvHeaderTitle.setTextColor(c.accent)
        binding.tvHeaderTitle.typeface = hindBold ?: Typeface.DEFAULT_BOLD
        binding.navHome.setTextColor(if (currentScreen == Screen.HOME) c.accent else c.muted)
        binding.navBookmarks.setColorFilter(c.muted)
    }

    private fun updateTabBadge() {
        binding.tvTabCount.text = tabs.size.toString()
    }

    private fun keepScreenAwakeForReading() {
        screenAwakeHandler.removeCallbacks(clearKeepAwakeRunnable)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screenAwakeHandler.postDelayed(clearKeepAwakeRunnable, TEN_MINUTES_MS)
    }

    private fun releaseKeepScreenAwake() {
        screenAwakeHandler.removeCallbacks(clearKeepAwakeRunnable)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun setFullscreen(enable: Boolean) {
        isFullscreen = enable
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enable) {
            binding.topBar.visibility = View.GONE
            binding.topDivider.visibility = View.GONE
            binding.bottomBar.visibility = View.GONE
            binding.bottomDivider.visibility = View.GONE
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            binding.topBar.visibility = View.VISIBLE
            binding.topDivider.visibility = View.VISIBLE
            binding.bottomBar.visibility = View.VISIBLE
            binding.bottomDivider.visibility = View.VISIBLE
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun showFeed(category: NewsCategory, pushBack: Boolean = true) {
        releaseKeepScreenAwake()
        activeCategory = category
        currentScreen = Screen.HOME
        if (pushBack) {
            val last = backStack.lastOrNull()
            if (last !is NavEntry.Feed || last.category.url != category.url) {
                if (category.url == AmarDeshApi.BASE_ORIGIN) backStack.clear()
                backStack.addLast(NavEntry.Feed(category))
            }
        }
        binding.tvHeaderTitle.text = if (category.url == AmarDeshApi.BASE_ORIGIN) {
            getString(R.string.app_name)
        } else {
            category.label
        }
        applyThemeChrome()

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val items = AmarDeshApi.fetchFeed(category.url)
                if (currentScreen == Screen.HOME && activeCategory.url == category.url) {
                    renderFeed(items)
                }
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "Failed to load news", Toast.LENGTH_SHORT).show()
            } finally {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun renderFeed(items: List<NewsItem>) {
        val c = themeColors()
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.canvas)
        }

        // Clean horizontal category chips
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(12), dp(10), dp(12), dp(6))
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for (cat in AmarDeshApi.CATEGORIES) {
            val active = cat.url == activeCategory.url
            val chip = TextView(this).apply {
                text = cat.label
                textSize = 13f
                typeface = hindBold ?: Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setTextColor(if (active) Color.parseColor("#FAF7F0") else c.text)
                setBackgroundColor(if (active) c.accent else c.surface)
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, dp(8), 0) }
                layoutParams = lp
                setOnClickListener { showFeed(cat) }
            }
            chipRow.addView(chip)
        }
        chipScroll.addView(chipRow)
        wrapper.addView(chipScroll)

        // Text-only News List
        val rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            setPadding(0, dp(4), 0, dp(16))
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val v = LayoutInflater.from(parent.context).inflate(R.layout.item_article, parent, false)
                    return object : RecyclerView.ViewHolder(v) {}
                }

                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val item = items[position]
                    holder.itemView.setBackgroundColor(c.surface)
                    val tvTitle = holder.itemView.findViewById<TextView>(R.id.tvArticleTitle)
                    val tvExcerpt = holder.itemView.findViewById<TextView>(R.id.tvArticleExcerpt)

                    tvTitle.text = item.title
                    tvTitle.typeface = hindBold ?: Typeface.DEFAULT_BOLD
                    tvTitle.setTextColor(c.accent)

                    if (!item.excerpt.isNullOrBlank()) {
                        tvExcerpt.visibility = View.VISIBLE
                        tvExcerpt.text = item.excerpt
                        tvExcerpt.typeface = hindRegular
                        tvExcerpt.setTextColor(c.muted)
                    } else {
                        tvExcerpt.visibility = View.GONE
                    }

                    holder.itemView.findViewById<ImageButton>(R.id.btnCardBookmark).setOnClickListener {
                        showAddBookmarkDialog(item.title, item.url)
                    }
                    holder.itemView.findViewById<TextView>(R.id.btnCardNewTab).setOnClickListener {
                        openArticle(item.url, item.title, newTab = true)
                    }
                    holder.itemView.setOnClickListener { openArticle(item.url, item.title) }
                }

                override fun getItemCount() = items.size
            }
        }
        wrapper.addView(rv)

        binding.contentContainer.removeAllViews()
        binding.contentContainer.addView(wrapper)
    }

    private fun openArticle(url: String, title: String, newTab: Boolean = false, pushBack: Boolean = true) {
        currentScreen = Screen.READER
        if (pushBack) {
            val last = backStack.lastOrNull()
            if (last !is NavEntry.Article || last.url != url) {
                backStack.addLast(NavEntry.Article(url, title))
            }
        }
        binding.tvHeaderTitle.text = title
        applyThemeChrome()

        val tab = if (newTab || tabs.isEmpty()) {
            val t = ReaderTab(UUID.randomUUID().toString(), url, title)
            tabs.add(t)
            activeTabIndex = tabs.lastIndex
            updateTabBadge()
            t
        } else {
            val existing = tabs[activeTabIndex]
            val t = ReaderTab(existing.id, url, title)
            tabs[activeTabIndex] = t
            t
        }

        val cached = tab.articleData
        if (cached != null) {
            renderArticle(cached)
            return
        }

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val article = AmarDeshApi.fetchArticle(url)
                tab.title = article.title
                tab.articleData = article
                if (tabs.getOrNull(activeTabIndex)?.id == tab.id && currentScreen == Screen.READER) {
                    binding.tvHeaderTitle.text = article.title
                    renderArticle(article)
                }
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "Failed to load article", Toast.LENGTH_SHORT).show()
            } finally {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun renderArticle(article: ArticleData) {
        val html = ArticleHtmlBuilder.build(article, currentTheme, sansFontEnabled)
        val webView = articleWebView ?: WebView(this).apply {
            settings.javaScriptEnabled = false
            // HARD BLOCK all network images inside WebView
            settings.loadsImagesAutomatically = false
            settings.blockNetworkImage = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            articleWebView = this
        }
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.scrollTo(0, 0)
        webView.loadDataWithBaseURL(AmarDeshApi.BASE_ORIGIN, html, "text/html", "UTF-8", null)
        binding.contentContainer.removeAllViews()
        binding.contentContainer.addView(webView)
        keepScreenAwakeForReading()
    }

    private fun showStyleDialog() {
        val labels = arrayOf("Sepia", "Paper", "Hind Siliguri (Sans)")
        val checked = booleanArrayOf(
            currentTheme == ArticleHtmlBuilder.THEME_SEPIA,
            currentTheme == ArticleHtmlBuilder.THEME_PAPER,
            sansFontEnabled
        )
        var selectedTheme = currentTheme
        var selectedSans = sansFontEnabled

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_style)
            .setMultiChoiceItems(labels, checked) { dialog, which, isChecked ->
                val listView = (dialog as? androidx.appcompat.app.AlertDialog)?.listView
                when (which) {
                    0 -> if (isChecked) {
                        selectedTheme = ArticleHtmlBuilder.THEME_SEPIA
                        listView?.setItemChecked(1, false)
                    }
                    1 -> if (isChecked) {
                        selectedTheme = ArticleHtmlBuilder.THEME_PAPER
                        listView?.setItemChecked(0, false)
                    }
                    2 -> selectedSans = isChecked
                }
            }
            .setPositiveButton(R.string.save) { _, _ ->
                currentTheme = selectedTheme
                sansFontEnabled = selectedSans
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                    .putString(KEY_THEME, currentTheme)
                    .putBoolean(KEY_SANS, sansFontEnabled)
                    .apply()
                applyThemeChrome()
                when (currentScreen) {
                    Screen.HOME -> showFeed(activeCategory, pushBack = false)
                    Screen.READER -> tabs.getOrNull(activeTabIndex)?.articleData?.let { renderArticle(it) }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showAddBookmarkDialog(defaultTitle: String? = null, targetUrl: String? = null) {
        val tab = tabs.getOrNull(activeTabIndex)
        val url = targetUrl ?: tab?.url ?: return
        val title = defaultTitle ?: tab?.title ?: getString(R.string.app_name)
        val input = EditText(this).apply {
            hint = getString(R.string.bookmark_name_hint)
            setText(title.take(60))
            selectAll()
            setSingleLine()
            val pad = dp(16)
            setPadding(pad, pad, pad, pad)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_bookmark)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { title }
                bookmarkStore.add(name, url)
                Toast.makeText(this, R.string.bookmark_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBookmarksSheet() {
        val dialog = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(16))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.bookmarks)
            textSize = 17f
            typeface = hindBold ?: Typeface.DEFAULT_BOLD
            setPadding(dp(16), 0, dp(16), dp(8))
        })
        val list = bookmarkStore.getAll().toMutableList()
        if (list.isEmpty()) {
            root.addView(TextView(this).apply {
                text = getString(R.string.no_bookmarks)
                setPadding(dp(20), dp(20), dp(20), dp(20))
            })
        } else {
            val rv = RecyclerView(this).apply {
                layoutManager = LinearLayoutManager(this@MainActivity)
                addItemDecoration(DividerItemDecoration(this@MainActivity, DividerItemDecoration.VERTICAL))
            }
            lateinit var adapter: RecyclerView.Adapter<RecyclerView.ViewHolder>
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val v = LayoutInflater.from(parent.context).inflate(R.layout.item_bookmark, parent, false)
                    return object : RecyclerView.ViewHolder(v) {}
                }
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val b = list[position]
                    holder.itemView.findViewById<TextView>(R.id.tvBookmarkName).text = b.name
                    holder.itemView.findViewById<TextView>(R.id.tvBookmarkUrl).text = b.url
                    holder.itemView.setOnClickListener {
                        openArticle(b.url, b.name, newTab = true)
                        dialog.dismiss()
                    }
                    holder.itemView.findViewById<ImageButton>(R.id.btnDeleteBookmark).setOnClickListener {
                        bookmarkStore.remove(b.id)
                        val idx = list.indexOfFirst { it.id == b.id }
                        if (idx >= 0) {
                            list.removeAt(idx)
                            adapter.notifyItemRemoved(idx)
                        }
                        if (list.isEmpty()) dialog.dismiss()
                    }
                }
                override fun getItemCount() = list.size
            }
            rv.adapter = adapter
            root.addView(rv)
        }
        dialog.setContentView(root)
        dialog.show()
    }

    private fun showTabsSheet() {
        val dialog = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(16))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        header.addView(TextView(this).apply {
            text = getString(R.string.tabs)
            textSize = 17f
            typeface = hindBold ?: Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_add)
            background = null
            setOnClickListener {
                tabs.add(ReaderTab(UUID.randomUUID().toString(), AmarDeshApi.BASE_ORIGIN, getString(R.string.app_name)))
                activeTabIndex = tabs.lastIndex
                updateTabBadge()
                showFeed(AmarDeshApi.CATEGORIES.first())
                dialog.dismiss()
            }
        })
        root.addView(header)

        val rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            addItemDecoration(DividerItemDecoration(this@MainActivity, DividerItemDecoration.VERTICAL))
        }
        lateinit var adapter: RecyclerView.Adapter<RecyclerView.ViewHolder>
        adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val v = LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false)
                return object : RecyclerView.ViewHolder(v) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val tab = tabs[position]
                val tvTitle = holder.itemView.findViewById<TextView>(R.id.tvTabTitle)
                val tvUrl = holder.itemView.findViewById<TextView>(R.id.tvTabUrl)
                tvTitle.text = if (position == activeTabIndex) "• ${tab.title}" else tab.title
                tvUrl.text = tab.url
                holder.itemView.setOnClickListener {
                    activeTabIndex = position
                    if (tab.url == AmarDeshApi.BASE_ORIGIN) {
                        showFeed(AmarDeshApi.CATEGORIES.first())
                    } else {
                        openArticle(tab.url, tab.title)
                    }
                    dialog.dismiss()
                }
                holder.itemView.findViewById<ImageButton>(R.id.btnCloseTab).setOnClickListener {
                    tabs.removeAt(position)
                    if (tabs.isEmpty()) {
                        tabs.add(ReaderTab(UUID.randomUUID().toString(), AmarDeshApi.BASE_ORIGIN, getString(R.string.app_name)))
                        activeTabIndex = 0
                        showFeed(AmarDeshApi.CATEGORIES.first())
                    } else {
                        activeTabIndex = activeTabIndex.coerceAtMost(tabs.lastIndex)
                    }
                    updateTabBadge()
                    adapter.notifyDataSetChanged()
                }
            }
            override fun getItemCount() = tabs.size
        }
        rv.adapter = adapter
        root.addView(rv)
        dialog.setContentView(root)
        dialog.show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        releaseKeepScreenAwake()
        articleWebView?.destroy()
        articleWebView = null
        super.onDestroy()
    }

    companion object {
        private const val PREFS_NAME = "amardesh_reader_prefs"
        private const val KEY_THEME = "reader_theme"
        private const val KEY_SANS = "sans_font_enabled"
        private const val TEN_MINUTES_MS = 10 * 60 * 1000L
    }
}
