// Created by ruoyi.sjd on 2024/12/25.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.GravityCompat
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.drawerlayout.widget.DrawerLayout
import androidx.appcompat.app.ActionBarDrawerToggle
import com.alibaba.mnnllm.android.widgets.FullScreenDrawerLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import com.alibaba.mls.api.download.ModelDownloadManager
import com.alibaba.mls.api.source.ModelSources
import com.alibaba.mnnllm.android.R
import com.alibaba.mnnllm.android.benchmark.BenchmarkFragment
import com.alibaba.mnnllm.android.chat.ChatRouter
import com.alibaba.mnnllm.android.history.ChatHistoryFragment
import com.alibaba.mnnllm.android.mainsettings.MainSettingsActivity
import com.alibaba.mnnllm.android.modelist.ModelListFragment
import com.alibaba.mnnllm.android.modelmarket.ModelMarketFragment
import com.alibaba.mnnllm.android.modelmarket.ModelRepository
import com.alibaba.mnnllm.android.update.UpdateChecker
import com.alibaba.mnnllm.android.utils.AnalyticsTracker
import com.alibaba.mnnllm.android.utils.CrashUtil
import com.alibaba.mnnllm.android.utils.GithubUtils
import com.alibaba.mnnllm.android.utils.PreferenceUtils
import com.alibaba.mnnllm.android.utils.RouterUtils.startActivity
import com.alibaba.mnnllm.android.utils.Searchable
import com.alibaba.mnnllm.android.widgets.BottomTabBar
import com.alibaba.mnnllm.android.widgets.ModelSwitcherView
import com.alibaba.mnnllm.android.mainsettings.MainSettings
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.appbar.MaterialToolbar
import com.alibaba.mnnllm.android.chat.SelectSourceFragment
import android.content.Intent
import com.alibaba.mnnllm.android.MnnLlmApplication
import com.alibaba.mnnllm.android.BuildConfig
import com.alibaba.mnnllm.android.qnn.QnnModule
import com.alibaba.mnnllm.android.privacy.CrashConsentGate
import com.alibaba.mnnllm.android.privacy.PrivacyPolicyManager
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import com.alibaba.mnnllm.android.privacy.PrivacyPolicyDialogFragment
import java.lang.reflect.Method
import kotlin.math.abs

class MainActivity : AppCompatActivity(), MainFragmentManager.FragmentLifecycleListener,
    com.alibaba.mnnllm.android.modelist.OnModelListChangeListener {
    private lateinit var drawerLayout: FullScreenDrawerLayout
    private var isDrawerOpen = false
        private lateinit var appBarLayout: AppBarLayout
    private lateinit var materialToolbar: MaterialToolbar
    private lateinit var mainTitleSwitcher: ModelSwitcherView
    private var toolbarHeightPx: Int = 0
    private var offsetChangedListener: AppBarLayout.OnOffsetChangedListener? = null
    private var chatHistoryFragment: ChatHistoryFragment? = null
    private var updateChecker: UpdateChecker? = null
    private lateinit var expandableFabLayout: View
    private lateinit var historyDrawerView: View
    
    // Add field to track current search view
    private var currentSearchView: SearchView? = null

    private lateinit var bottomNav: BottomTabBar
    private lateinit var mainFragmentManager: MainFragmentManager

    private val currentFragment: Fragment?
        get() {
            return mainFragmentManager.activeFragment
        }

    private val menuProvider: MenuProvider = object : MenuProvider {
        override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
            menuInflater.inflate(R.menu.menu_main, menu)
            setupSearchView(menu)
            setupOtherMenuItems(menu)
        }

        override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
            return true
        }


        override fun onPrepareMenu(menu: Menu) {
            Log.d(TAG, "onPrepareMenu")
            super.onPrepareMenu(menu)
            val searchItem = menu.findItem(R.id.action_search)
            val reportCrashMenu = menu.findItem(R.id.action_report_crash)
            reportCrashMenu.isVisible = CrashUtil.hasCrash()
            
            // Show/hide search based on current fragment
            searchItem.isVisible = when (bottomNav.getSelectedTab()) {
                BottomTabBar.Tab.LOCAL_MODELS, BottomTabBar.Tab.MODEL_MARKET -> true
                else -> false
            }

            // Show "filter downloaded only" only on LOCAL_MODELS tab
            val filterDownloadedItem = menu.findItem(R.id.action_filter_downloaded)
            filterDownloadedItem.isVisible = bottomNav.getSelectedTab() == BottomTabBar.Tab.LOCAL_MODELS
            filterDownloadedItem.isChecked = PreferenceUtils.isFilterDownloaded(this@MainActivity)
        }
    }

    private fun setupSearchView(menu: Menu) {
        val searchItem = menu.findItem(R.id.action_search)
        val searchView = searchItem.actionView as SearchView?
        if (searchView != null) {
            currentSearchView = searchView
            searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String): Boolean {
                    handleSearch(query)
                    return false
                }

                override fun onQueryTextChange(query: String): Boolean {
                    handleSearch(query)
                    return true
                }
            })
            searchItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
                override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                    Log.d(TAG, "SearchView expanded")
                    return true
                }

                override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                    Log.d(TAG, "SearchView collapsed")
                    handleSearchCleared()
                    return true
                }
            })
        }
    }

    private fun setupOtherMenuItems(menu: Menu) {
        val issueMenu = menu.findItem(R.id.action_github_issue)
        issueMenu.setOnMenuItemClickListener { 
            onReportIssue(null)
            true
        }
        
        val settingsMenu = menu.findItem(R.id.action_settings)
        settingsMenu.setOnMenuItemClickListener {
            startActivity(this@MainActivity, MainSettingsActivity::class.java)
            true
        }

        val starGithub = menu.findItem(R.id.action_star_project)
        starGithub.setOnMenuItemClickListener { 
            onStarProject(null)
            true
        }
        
        val reportCrashMenu = menu.findItem(R.id.action_report_crash)
        reportCrashMenu.setOnMenuItemClickListener {
            if (CrashUtil.hasCrash()) {
                CrashUtil.shareLatestCrash(this@MainActivity)
            }
            true
        }

        val filterDownloadedItem = menu.findItem(R.id.action_filter_downloaded)
        filterDownloadedItem.setOnMenuItemClickListener {
            val newValue = !PreferenceUtils.isFilterDownloaded(this@MainActivity)
            PreferenceUtils.setFilterDownloaded(this@MainActivity, newValue)
            val activeModelListFragment = currentFragment
            if (activeModelListFragment is ModelListFragment) {
                activeModelListFragment.refreshFilterDownloadedState()
            }
            invalidateOptionsMenu()
            true
        }
    }

    private fun handleSearch(query: String) {
        val searchableFragment = currentFragment as? Searchable
        searchableFragment?.onSearchQuery(query)
    }

    private fun handleSearchCleared() {
        val searchableFragment = currentFragment as? Searchable
        searchableFragment?.onSearchCleared()
    }

    /**
     * Set the SearchView query and expand it if needed
     */
    fun setSearchQuery(query: String) {
        if (query.isEmpty()) return
        
        val menu = materialToolbar.menu
        val searchItem = menu?.findItem(R.id.action_search)
        
        if (searchItem != null && searchItem.isVisible) {
            try {
                // Expand the search view first
                searchItem.expandActionView()
                
                // Set the query after expansion
                currentSearchView?.let { searchView ->
                    searchView.setQuery(query, false)
                    searchView.clearFocus() // Prevent automatic keyboard popup
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to set search query: $query", e)
            }
        }
    }
    
    /**
     * Get the current search query
     */
    fun getCurrentSearchQuery(): String {
        return currentSearchView?.query?.toString() ?: ""
    }
    
    /**
     * Clear the search query and collapse the SearchView
     */
    fun clearSearch() {
        val menu = materialToolbar.menu
        val searchItem = menu?.findItem(R.id.action_search)
        searchItem?.collapseActionView()
    }

    private fun setupAppBar() {
        appBarLayout = findViewById(R.id.app_bar)
        materialToolbar = findViewById(R.id.toolbar)
        mainTitleSwitcher = findViewById(R.id.main_title_switcher)

        // Initially hide the dropdown arrow and make it non-clickable
        updateMainTitleSwitcherMode(false)

        toolbarHeightPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            48f, // Toolbar height in DP from your XML
            resources.displayMetrics
        ).toInt()

        materialToolbar.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                materialToolbar.viewTreeObserver.removeOnGlobalLayoutListener(this)
                val measuredHeight = materialToolbar.height
                if (measuredHeight > 0) {
                    toolbarHeightPx = measuredHeight
                }
            }
        })

        offsetChangedListener = AppBarLayout.OnOffsetChangedListener { appBarLayout, verticalOffset ->
            if (toolbarHeightPx <= 0) {
                val currentToolbarHeight = materialToolbar.height
                if (currentToolbarHeight > 0) {
                    toolbarHeightPx = currentToolbarHeight
                } else {
                    toolbarHeightPx = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP, 48f, resources.displayMetrics).toInt()
                    if (toolbarHeightPx == 0) return@OnOffsetChangedListener // Still zero, cannot proceed
                }
            }
            val absVerticalOffset = Math.abs(verticalOffset)
            var alpha = 1.0f - (absVerticalOffset.toFloat() / toolbarHeightPx.toFloat())
            alpha = alpha.coerceIn(0.0f, 1.0f)
            materialToolbar.alpha = alpha
        }
        //appBarLayout.addOnOffsetChangedListener(offsetChangedListener)
    }

    /**
     * Update the mode of the main title switcher
     * @param isSourceSwitcherMode Whether it is in source switcher mode (shows dropdown arrow and is clickable)
     */
    private fun updateMainTitleSwitcherMode(isSourceSwitcherMode: Boolean) {
        val dropdownArrow = mainTitleSwitcher.findViewById<View>(R.id.iv_dropdown_arrow)
        if (isSourceSwitcherMode) {
            // Source switcher mode: show dropdown arrow, clickable
            dropdownArrow?.visibility = View.VISIBLE
            mainTitleSwitcher.isClickable = true
            mainTitleSwitcher.isFocusable = true
            mainTitleSwitcher.setOnClickListener {
                // Show source selection dialog
                showSourceSelectionDialog()
            }
        } else {
            // Title display mode: hide dropdown arrow, not clickable
            dropdownArrow?.visibility = View.GONE
            mainTitleSwitcher.isClickable = false
            mainTitleSwitcher.isFocusable = false
            mainTitleSwitcher.setOnClickListener(null)
        }
    }

    /**
     * Show source selection dialog
     */
    private fun showSourceSelectionDialog() {
        val availableSources = ModelSources.sourceList
        val displayNames = ModelSources.sourceDisPlayList
        val currentProvider = MainSettings.getDownloadProviderString(this)
        
        // Use SelectSourceFragment from ModelMarketFragment
        val fragment = SelectSourceFragment.newInstance(availableSources, displayNames, currentProvider)
        fragment.setOnSourceSelectedListener { selectedSource ->
            MainSettings.setDownloadProvider(this, selectedSource)
            // 同步更新 ModelSources 的下载源类型
            val sourceType = when (selectedSource) {
                ModelSources.sourceHuffingFace -> ModelSources.ModelSourceType.HUGGING_FACE
                ModelSources.sourceModelScope -> ModelSources.ModelSourceType.MODEL_SCOPE
                else -> ModelSources.ModelSourceType.MODELERS
            }
            ModelSources.setSourceType(sourceType)
            // 清除 ModelRepository 缓存以触发重新处理 modelId
            ModelRepository.clear()
            // Set title to display name
            val idx = ModelSources.sourceList.indexOf(selectedSource)
            val displayName = if (idx != -1) getString(ModelSources.sourceDisPlayList[idx]) else selectedSource
            mainTitleSwitcher.text = displayName
            // Notify ModelMarketFragment to update
            if (currentFragment is ModelMarketFragment) {
                (currentFragment as ModelMarketFragment).onSourceChanged()
            }
        }
        fragment.show(supportFragmentManager, "SourceSelectionDialog")
    }

    private fun updateExpandableFabLayout(newTab: BottomTabBar.Tab) {
        expandableFabLayout.visibility = if (newTab == BottomTabBar.Tab.LOCAL_MODELS) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mainFragmentManager.onSaveInstanceState(outState)
    }

    override fun onTabChanged(newTab: BottomTabBar.Tab) {
        Log.d(TAG, "Tab changed to $newTab, updating UI accordingly.")

        when (newTab) {
            BottomTabBar.Tab.LOCAL_MODELS -> {
                updateMainTitleSwitcherMode(false)
                mainTitleSwitcher.text = getString(R.string.nav_name_chats)
                AnalyticsTracker.logPageView(this, "local_models")
                setDrawerEnabled(true)
            }
            BottomTabBar.Tab.MODEL_MARKET -> {
                updateMainTitleSwitcherMode(true)
                val currentProvider = MainSettings.getDownloadProviderString(this)
                val idx = ModelSources.sourceList.indexOf(currentProvider)
                val displayName = if (idx != -1) getString(ModelSources.sourceDisPlayList[idx]) else currentProvider
                mainTitleSwitcher.text = displayName
                AnalyticsTracker.logPageView(this, "model_market")
                setDrawerEnabled(true)
            }
            BottomTabBar.Tab.BENCHMARK -> {
                updateMainTitleSwitcherMode(false)
                mainTitleSwitcher.text = getString(R.string.benchmark)
                AnalyticsTracker.logPageView(this, "benchmark")
                setDrawerEnabled(false)
            }
        }
        updateExpandableFabLayout(newTab)
        invalidateOptionsMenu()
    }

    private fun setDrawerEnabled(enabled: Boolean) {
        if (enabled) {
            drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.START)
        } else {
            drawerLayout.closeDrawer(GravityCompat.START)
            drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.START)
        }
    }

    override fun onDownloadedModelsChanged() {
        mainFragmentManager.notifyModelMarketDownloadedModelsChanged()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // 初始化下载源设置，同步到 ModelSources
        val provider = MainSettings.getDownloadProvider(this)
        ModelSources.setSourceType(provider)
        
        // Check privacy policy agreement first
        checkPrivacyPolicyAgreement()
        
        setContentView(R.layout.activity_main)
        if (!androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean(DeviceCheckActivity.PREF_DONE, false)) {
            startActivity(Intent(this, DeviceCheckActivity::class.java))
        }
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setupAppBar()
        bottomNav = findViewById(R.id.bottom_navigation)
        drawerLayout = findViewById(R.id.drawer_layout)
        historyDrawerView = findViewById(R.id.nav_view)
        expandableFabLayout = findViewById(R.id.expandable_fab_layout)
        updateChecker = UpdateChecker(this)
        updateChecker!!.checkForUpdates(this, false)
        mainFragmentManager = MainFragmentManager(this, R.id.main_fragment_container, bottomNav, this, this)
        mainFragmentManager.initialize(savedInstanceState)
        bottomNav.post { setDrawerEnabled(bottomNav.getSelectedTab() != BottomTabBar.Tab.BENCHMARK) }
        // History fragment is lazy-loaded when drawer is opened via DrawerListener
        Log.d(TAG, "onCreate: Before bottomNav.select, currentFragment: ${currentFragment?.javaClass?.simpleName}")

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowTitleEnabled(false)  // Disable default title display

        val toggle = ActionBarDrawerToggle(
            this, drawerLayout, toolbar,
            R.string.navigation_drawer_open, R.string.navigation_drawer_close
        )
        drawerLayout.addDrawerListener(toggle)
        toggle.syncState()

        drawerLayout.addDrawerListener(object : DrawerLayout.DrawerListener {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                if (slideOffset > 0f) {
                    ensureHistoryFragmentInitialized()
                }
            }
            override fun onDrawerOpened(drawerView: View) {
                isDrawerOpen = true
                ensureHistoryFragmentInitialized()
            }
            override fun onDrawerClosed(drawerView: View) {
                isDrawerOpen = false
            }
            override fun onDrawerStateChanged(newState: Int) {}
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    drawerLayout.closeDrawer(GravityCompat.START)
                    return
                }
                // GG: back never closes the app. It goes to the chat, which is the main screen.
                if (ggOpenChat()) return
                Toast.makeText(
                    this@MainActivity,
                    "الشات محتاج موديل. نزّل موديل الأول من السوق.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
        
        val menuHost: MenuHost = this
        menuHost.addMenuProvider(menuProvider, this, Lifecycle.State.RESUMED)
        
        // Handle intent extras for navigation from notification
        handleIntentExtras(intent)
        ggOpenChatOnLaunch()

        AnalyticsTracker.logAppOpen(this)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == ModelDownloadManager.REQUEST_CODE_POST_NOTIFICATIONS) {
            ModelDownloadManager.getInstance(this).tryStartForegroundService()
        }
    }

    override fun onResume() {
        super.onResume()
        ensureHistoryFragmentInitialized()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    fun onAddModelButtonClick(view: View) {
        bottomNav.select(BottomTabBar.Tab.MODEL_MARKET)
    }

    private fun ensureHistoryFragmentInitialized() {
        val cached = chatHistoryFragment
        if (cached != null && cached.isAdded && cached.view != null) {
            return
        }
        val existing = supportFragmentManager.findFragmentById(R.id.history_fragment_container)
        if (existing is ChatHistoryFragment && existing.isAdded && existing.view != null) {
            chatHistoryFragment = existing
            return
        }
        chatHistoryFragment = (existing as? ChatHistoryFragment) ?: ChatHistoryFragment()
        if (supportFragmentManager.isStateSaved) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.history_fragment_container, chatHistoryFragment!!)
                .commitNowAllowingStateLoss()
        } else {
            supportFragmentManager.beginTransaction()
                .replace(R.id.history_fragment_container, chatHistoryFragment!!)
                .commitNow()
        }
    }

    // ---- GG: the chat is the main screen -------------------------------------
    // On launch, and on back, the app goes to the chat with the downloaded model
    // instead of closing. Nothing is removed: the model list is still reachable,
    // and every other screen is under "إعدادات جي جي".
    private val ggHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var ggOpenTries = 0

    private fun ggPrefs() = getSharedPreferences("gg_prefs", MODE_PRIVATE)

    private fun ggFirstModel(): Pair<String, String?>? {
        // GG: the model this app opens is the one he used last, and if that one does not fit any
        // more, the biggest one that does fit. It used to be whatever came first in the list,
        // which on this phone meant a model that opened and then died.
        try {
            val list = com.alibaba.mnnllm.android.modelist.ModelListManager.getCurrentModels()
            if (list != null && list.isNotEmpty()) {
                val here = list.filter { !it.modelItem.localPath.isNullOrEmpty() }
                val sizeOf = { w: com.alibaba.mnnllm.android.modelist.ModelItemWrapper ->
                    if (w.downloadSize > 0L) w.downloadSize
                    else com.alibaba.mnnllm.android.main.GgFit.dirBytes(w.modelItem.localPath)
                }
                val fits = { w: com.alibaba.mnnllm.android.modelist.ModelItemWrapper ->
                    val b = sizeOf(w)
                    b <= 0L || com.alibaba.mnnllm.android.main.GgFit.verdict(this, b) !=
                        com.alibaba.mnnllm.android.main.GgFit.Verdict.TOO_BIG
                }
                if (here.isNotEmpty()) {
                    val lastId = com.alibaba.mnnllm.android.main.GgPick.lastModelId(this)
                    val last = here.firstOrNull { it.modelItem.modelId == lastId }
                    if (last != null && fits(last)) {
                        val id = last.modelItem.modelId ?: return null
                        return id to last.modelItem.localPath
                    }
                    val fitting = here.filter { fits(it) }
                    val pool = if (fitting.isNotEmpty()) fitting else here
                    val chosen = pool.filterNot { it.modelItem.isBuiltin }.maxByOrNull { sizeOf(it) }
                        ?: pool.maxByOrNull { sizeOf(it) }
                    if (chosen != null) {
                        val id = chosen.modelItem.modelId ?: return null
                        return id to chosen.modelItem.localPath
                    }
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("GG", "ggFirstModel: fit pick failed", t)
        }
        val map = com.alibaba.mnnllm.android.modelist.ModelListManager.getModelIdModelMap()
        val local = map.values.filter { !it.localPath.isNullOrEmpty() }
        val pick = local.firstOrNull { !it.isBuiltin } ?: local.firstOrNull() ?: return null
        val id = pick.modelId ?: return null
        return id to pick.localPath
    }

    private fun ggOpenChat(): Boolean {
        val found = ggFirstModel() ?: return false
        ChatRouter.startRun(this, found.first, found.second, null)
        return true
    }

    private fun ggOpenChatOnLaunch() {
        if (!ggPrefs().getBoolean("chat_first", true)) return
        if (intent?.getStringExtra(EXTRA_SELECT_TAB) != null) return
        ggOpenTries = 0
        ggHandler.postDelayed(object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (ggOpenChat()) return
                ggOpenTries++
                if (ggOpenTries < 4) {
                    ggHandler.postDelayed(this, 800)
                } else {
                    ggNoModelHint()
                }
            }
        }, 800)
    }

    // GG: a fresh install has no model at all, and the chat simply did not open, which looks
    // broken. One Arabic line that says what is missing and takes him to the models.
    private var ggNoModelShown = false
    private fun ggNoModelHint() {
        if (ggNoModelShown || isFinishing || isDestroyed) return
        ggNoModelShown = true
        try {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("مفيش موديل على الموبايل")
                .setMessage(
                    "جي جي بيشتغل بموديل MNN محلي، ومفيش ولا موديل متحمّل، فمفيش حاجة ترد عليك.\n\n" +
                    com.alibaba.mnnllm.android.main.GgFit.phoneLine(this) + "\n\n" +
                    "افتح «موديلات» ونزّل واحد (1.7B بيفتح على طول)، أو ضيف موديل من ملف عندك. " +
                    "ولو عندك سيرفر خاص بك، اربطه من «إعدادات جي جي ← سيرفري».")
                .setPositiveButton("افتح الموديلات") { d, _ ->
                    d.dismiss()
                    bottomNav.post { bottomNav.select(BottomTabBar.Tab.MODEL_MARKET) }
                }
                .setNegativeButton("بعدين") { d, _ -> d.dismiss() }
                .show()
        } catch (e: Exception) {
        }
    }

    private fun handleIntentExtras(intent: Intent?) {
        intent?.let {
            val selectTab = it.getStringExtra(EXTRA_SELECT_TAB)
            if (selectTab == TAB_MODEL_MARKET) {
                // Post to ensure the UI is ready
                bottomNav.post {
                    bottomNav.select(BottomTabBar.Tab.MODEL_MARKET)
                }
            }
        }
    }

    fun addLocalModels(view: View?) {
        val adbCommand = "adb shell mkdir -p /data/local/tmp/mnn_models && adb push \${model_path} /data/local/tmp/mnn_models/"
        val message = getResources().getString(R.string.add_local_models_message, adbCommand)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.add_local_models_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { dialog, _ -> dialog.dismiss() }
            .setNeutralButton(R.string.copy_command) { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("ADB Command", adbCommand)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
            }
            .create()
        dialog.show()
    }

    fun runModel(destModelDir: String?, modelIdParam: String?, sessionId: String?) {
        ChatRouter.startRun(this, modelIdParam!!, destModelDir, sessionId)
        drawerLayout.closeDrawer(GravityCompat.START)
    }

    fun onStarProject(view: View?) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.star_project_confirm_title)
            .setMessage(R.string.star_project_confirm_message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                GithubUtils.starProject(this)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setCancelable(false)
            .show()
    }

    fun onReportIssue(view: View?) {
        GithubUtils.reportIssue(this)
    }

    private fun checkPrivacyPolicyAgreement() {
        if (!ENABLE_PRIVACY_POLICY_CHECK) {
            return
        }
        
        val privacyManager = PrivacyPolicyManager.getInstance(this)

        if (CrashConsentGate.shouldShowConsentDialog(BuildConfig.ENABLE_FIREBASE, privacyManager.hasUserMadeChoice())) {
            showPrivacyPolicyDialog()
        }
    }
    
    private fun showPrivacyPolicyDialog() {
        val dialog = PrivacyPolicyDialogFragment.newInstance(
            onAgree = {
                val privacyManager = PrivacyPolicyManager.getInstance(this)
                privacyManager.setUserConsent(consented = true)
                (application as? MnnLlmApplication)?.applyCrashReportingConsent()
                Toast.makeText(this, getString(R.string.privacy_policy_consent_enabled), Toast.LENGTH_LONG).show()
                Log.d(TAG, "User enabled crash reporting")
            },
            onDisagree = {
                val privacyManager = PrivacyPolicyManager.getInstance(this)
                privacyManager.setUserConsent(consented = false)
                (application as? MnnLlmApplication)?.applyCrashReportingConsent()
                Toast.makeText(this, getString(R.string.privacy_policy_consent_disabled), Toast.LENGTH_LONG).show()
                Log.d(TAG, "User disabled crash reporting")
            }
        )
        
        dialog.show(supportFragmentManager, PrivacyPolicyDialogFragment.TAG)
    }
    
    companion object {
        const val TAG: String = "MainActivity"
        const val EXTRA_SELECT_TAB = "com.alibaba.mnnllm.android.select_tab"
        const val TAB_MODEL_MARKET = "model_market"
        
        // Control whether to show privacy policy agreement dialog
        const val ENABLE_PRIVACY_POLICY_CHECK = false
    }

}
