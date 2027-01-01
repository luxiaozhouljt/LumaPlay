package com.github.tvbox.osc.ui.fragment

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.ToastUtils
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.activity.LocalPlayActivity
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.api.ApiConfig.LoadConfigCallback
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.base.BaseVbFragment
import com.github.tvbox.osc.bean.AbsSortXml
import com.github.tvbox.osc.bean.AbsXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.MovieSort
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.bean.Subscription
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.constant.IntentKey
import com.github.tvbox.osc.databinding.FragmentHomeBinding
import com.github.tvbox.osc.server.ControlManager
import com.github.tvbox.osc.ui.activity.DetailActivity
import com.github.tvbox.osc.ui.activity.FastSearchActivity
import com.github.tvbox.osc.ui.activity.LibraryNavigation
import com.github.tvbox.osc.ui.activity.LocalVideoPin
import com.github.tvbox.osc.ui.activity.MainActivity
import com.github.tvbox.osc.ui.activity.SubscriptionActivity
import com.github.tvbox.osc.ui.cinema.screens.CategoryFeedState
import com.github.tvbox.osc.ui.cinema.screens.CollectionKey
import com.github.tvbox.osc.ui.cinema.screens.HomeCinemaScreen
import com.github.tvbox.osc.ui.cinema.screens.HomeCinemaUiState
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HeavyTaskUtil
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.lzy.okgo.OkGo
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeFragment : BaseVbFragment<FragmentHomeBinding>() {

    private var sourceViewModel: SourceViewModel? = null
    private var homeRequest: SourceViewModel.HomeRequest? = null
    private val mHandler = Handler(Looper.getMainLooper())
    private val uiState = mutableStateOf(HomeCinemaUiState())
    private val localPin = mutableStateOf<LocalVideoPin.Item?>(null)
    private var pinRequest: Job? = null
    private var historyRequest: Job? = null

    private var dataInitOk = false
    private var jarInitOk = false
    var onlyConfigChanged = false

    /** 为每个分类维护最新请求序号，彻底杜绝并发切分类或改筛选串数据 */
    private var nextListToken = 0
    private val categoryRequestTokens = HashMap<String, Int>()
    private val folderStacks = HashMap<Int, ArrayDeque<Pair<String, String?>>>()
    private var notifyLiveOnConfigSuccess = false

    override fun init() {
        ControlManager.get().startServer()
        mBinding.composeView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        mBinding.composeView.setContent {
            CinemaTheme {
                HomeCinemaScreen(
                    state = uiState.value,
                    pin = localPin.value,
                    onPlayPin = { localPin.value?.let { updatePin(it, false) } },
                    onRemovePin = { localPin.value?.let { updatePin(it, true) } },
                    onOpenSiteSwitch = { openSiteSheet() },
                    onDismissSiteSwitch = {
                        uiState.value = uiState.value.copy(showSiteSheet = false)
                    },
                    onSelectSite = { site ->
                        uiState.value = uiState.value.copy(showSiteSheet = false)
                        ApiConfig.get().setSourceBean(site)
                        reloadSources(reloadFullConfig = false)
                    },
                    onOpenSubscriptions = { jumpActivity(SubscriptionActivity::class.java) },
                    onOpenLive = { (activity as? MainActivity)?.goToTab(1) },
                    onOpenLocalVideo = { (requireActivity() as MainActivity).openLocalVideo() },
                    onPlaySample = { LocalPlayActivity.playSample(requireActivity()) },
                    showLive = (activity as? MainActivity)?.showLive == true,
                    onRefreshAll = { loadConfig(refresh = true) },
                    onSelectTab = { index -> selectCategoryTab(index) },
                    onOpenFilter = {
                        uiState.value = uiState.value.copy(showFilterSheet = true)
                    },
                    onDismissFilter = {
                        uiState.value = uiState.value.copy(showFilterSheet = false)
                    },
                    onApplyFilter = { selectedFilters -> applyCategoryFilters(selectedFilters) },
                    onLoadMoreCategory = { sortData -> loadCategoryPage(sortData, reset = false) },
                    onRetryCategory = { sortData -> loadCategoryPage(sortData, reset = true) },
                    onClickVideo = { video -> handleVideoClick(video) },
                    onLongClickVideo = { video -> openSearchFor(video.name.orEmpty()) },
                    onQuickCollectVideo = { video -> toggleHeroCollect(video) },
                    onClickHistory = { vod -> openHistoryDetail(vod) }
                )
            }
        }
        initViewModel()
        initData()
    }

    override fun onResume() {
        super.onResume()
        refreshPin()
        if (Hawk.get(HawkConfig.API_URL, "").isNotBlank()) loadContinueWatching()
    }

    override fun onPause() {
        pinRequest?.cancel()
        localPin.value = null
        super.onPause()
    }

    private fun refreshPin() {
        pinRequest?.cancel()
        localPin.value = null
        val context = requireContext().applicationContext
        pinRequest = viewLifecycleOwner.lifecycleScope.launch {
            try {
                localPin.value = LocalVideoPin.read(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ToastUtils.showShort(R.string.local_pin_read_failed)
            }
        }
    }

    private fun updatePin(item: LocalVideoPin.Item, remove: Boolean) {
        if (pinRequest?.isActive == true) return
        val host = activity as? MainActivity ?: return
        pinRequest = viewLifecycleOwner.lifecycleScope.launch {
            try {
                if (remove) {
                    LocalVideoPin.remove(host, item)
                    localPin.value = null
                    ToastUtils.showShort(R.string.local_pin_removed)
                } else {
                    LocalVideoPin.play(host, item)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ToastUtils.showLong(if (remove) R.string.local_unpin_failed else R.string.local_pick_failed)
            }
        }
    }

    private fun cancelHomeRequest() {
        val request = homeRequest ?: return
        homeRequest = null
        request.removeObservers(viewLifecycleOwner)
        request.cancel()
    }

    private fun loadHome() {
        val owner = viewLifecycleOwnerLiveData.value ?: return
        cancelHomeRequest()
        val homeBean = ApiConfig.get().homeSourceBean
        // 纯直播配置没有点播站点，不请求分类，也不生成精选页。
        if (!DefaultConfig.hasVodSource(homeBean)) {
            uiState.value = HomeCinemaUiState(
                siteName = resolveActiveSubscriptionName(),
                hasSubscription = true,
                isBootLoading = false
            )
            return
        }
        val request = sourceViewModel?.getSort(homeBean) ?: return
        homeRequest = request
        request.observe(owner) { absXml: AbsSortXml? ->
            if (request !== homeRequest || homeBean !== ApiConfig.get().homeSourceBean) return@observe
            val rawSorts = absXml?.classes?.sortList ?: ArrayList()
            val tabs = DefaultConfig.adjustSort(homeBean, rawSorts, Hawk.get(HawkConfig.HOME_REC, 1) != 2)
            val featured = absXml?.videoList
                ?.distinctBy { "${it.sourceKey}_${it.id}_${it.name}" }
                ?: emptyList()

            uiState.value = uiState.value.copy(
                siteName = homeBean.name?.takeIf { it.isNotBlank() } ?: resolveActiveSubscriptionName(),
                hasSubscription = Hawk.get(HawkConfig.API_URL, "").trim().isNotEmpty(),
                activeSiteKey = homeBean.key,
                isBootLoading = false,
                bootError = null,
                tabs = tabs,
                selectedTabIndex = 0,
                featuredVideos = featured,
                categoryFeeds = emptyMap()
            )
            // 若关闭了精选页，自动加载第一个分类
            tabs.firstOrNull()?.let { first ->
                if (first.id != "my0") {
                    loadCategoryPage(first, reset = true)
                }
            }
        }
    }

    private fun initViewModel() {
        sourceViewModel = ViewModelProvider(this).get(SourceViewModel::class.java)
        sourceViewModel?.taggedListResult?.observe(viewLifecycleOwner) { resp ->
            if (resp == null) return@observe
            val expectedToken = categoryRequestTokens[resp.categoryId]
            if (expectedToken == null || expectedToken != resp.requestToken) {
                return@observe
            }
            val feeds = uiState.value.categoryFeeds.toMutableMap()
            val current = feeds[resp.categoryId] ?: CategoryFeedState()
            val movie = resp.data?.movie
            if (movie == null) {
                // 请求失败不代表已到末页，保留列表和页码供原页重试。
                feeds[resp.categoryId] = current.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    errorMsg = getString(R.string.home39_page_failed, resp.page)
                )
                uiState.value = uiState.value.copy(categoryFeeds = feeds)
                return@observe
            }
            val newVideos = movie.videoList.orEmpty()

            val merged = if (resp.page <= 1) {
                newVideos.distinctBy { "${it.sourceKey}_${it.id}_${it.name}" }
            } else {
                (current.videos + newVideos).distinctBy { "${it.sourceKey}_${it.id}_${it.name}" }
            }
            feeds[resp.categoryId] = current.copy(
                videos = merged,
                page = resp.page + 1,
                maxPage = movie.pagecount.coerceAtLeast(resp.page),
                isLoading = false,
                isLoadingMore = false,
                hasLoaded = true,
                errorMsg = null
            )
            uiState.value = uiState.value.copy(categoryFeeds = feeds)
        }
    }

    private fun resolveActiveSubscriptionName(): String {
        val apiUrl = Hawk.get(HawkConfig.API_URL, "").trim()
        if (apiUrl.isEmpty()) return getString(R.string.home39_unconfigured)
        try {
            val subs: List<Subscription>? = Hawk.get(HawkConfig.SUBSCRIPTIONS, null)
            if (subs != null) {
                val checked = subs.firstOrNull { it.isChecked && !it.name.isNullOrBlank() }
                if (checked != null) return checked.name
                val matched = subs.firstOrNull { it.url == apiUrl && !it.name.isNullOrBlank() }
                if (matched != null) return matched.name
            }
        } catch (_: Throwable) {
        }
        return getString(R.string.home39_loading)
    }

    private fun initData() {
        val mainActivity = mActivity as? MainActivity
        onlyConfigChanged = mainActivity?.useCacheConfig ?: false

        val apiUrl = Hawk.get(HawkConfig.API_URL, "").trim()
        val home = if (dataInitOk && apiUrl.isNotEmpty()) ApiConfig.get().homeSourceBean else null
        mainActivity?.showSearch = DefaultConfig.hasVodSource(home)
        if (apiUrl.isEmpty()) {
            cancelHomeRequest()
            ApiConfig.get().clearRuntimeConfig()
            if (notifyLiveOnConfigSuccess) {
                notifyLiveOnConfigSuccess = false
                mainActivity?.notifyLiveSourceDirty()
            }
            dataInitOk = false
            jarInitOk = false
            uiState.value = uiState.value.copy(
                siteName = getString(R.string.home39_unconfigured),
                hasSubscription = false,
                activeSiteKey = "",
                availableSites = emptyList(),
                isBootLoading = false,
                bootError = null,
                tabs = emptyList(),
                featuredVideos = emptyList(),
                categoryFeeds = emptyMap()
            )
            return
        }

        val displaySiteName = if (home != null && !home.name.isNullOrEmpty()) {
            home.name
        } else {
            resolveActiveSubscriptionName()
        }
        uiState.value = uiState.value.copy(
            siteName = displaySiteName,
            hasSubscription = true,
            activeSiteKey = if (home != null) (home.key ?: "") else "",
            isBootLoading = true,
            bootError = null
        )

        if (!dataInitOk) {
            loadConfig()
        } else if (jarInitOk) {
            loadHome()
        } else {
            HeavyTaskUtil.executeNewTask { loadJar() }
        }
    }

    private fun loadConfig(refresh: Boolean = false) {
        val mode = when {
            refresh -> ApiConfig.ConfigLoadMode.REFRESH
            onlyConfigChanged -> ApiConfig.ConfigLoadMode.PREFER_CACHE
            else -> ApiConfig.ConfigLoadMode.CACHE_AND_REFRESH
        }
        if (refresh) {
            // 成功后再清空旧列表，刷新失败仍能继续浏览当前站点。
            uiState.value = uiState.value.copy(isBootLoading = true, bootError = null)
        }
        ApiConfig.get().loadConfig(mode, object : LoadConfigCallback {
            override fun retry() {
                mHandler.post { initData() }
            }

            override fun success() {
                if (refresh) {
                    resetHomeContent(reloadFullConfig = true)
                    (mActivity as? MainActivity)?.useCacheConfig = false
                }
                dataInitOk = true
                jarInitOk = ApiConfig.get().spider.isNullOrEmpty()
                if (refresh || notifyLiveOnConfigSuccess || !DefaultConfig.hasVodSource(ApiConfig.get().homeSourceBean)) {
                    notifyLiveOnConfigSuccess = false
                    mHandler.post { (mActivity as? MainActivity)?.notifyLiveSourceDirty() }
                }
                mHandler.postDelayed({ initData() }, 40)
            }

            override fun error(msg: String) {
                if (msg.equals("-1", ignoreCase = true)) {
                    mHandler.post {
                        dataInitOk = false
                        jarInitOk = false
                        uiState.value = uiState.value.copy(
                            siteName = getString(R.string.home39_unconfigured),
                            hasSubscription = false,
                            activeSiteKey = "",
                            availableSites = emptyList(),
                            isBootLoading = false,
                            bootError = null,
                            tabs = emptyList(),
                            featuredVideos = emptyList(),
                            categoryFeeds = emptyMap()
                        )
                    }
                } else if (refresh && dataInitOk) {
                    uiState.value = uiState.value.copy(isBootLoading = false)
                    ToastUtils.showShort(getString(R.string.home39_kept))
                } else {
                    mHandler.post {
                        uiState.value = uiState.value.copy(
                            siteName = resolveActiveSubscriptionName(),
                            activeSiteKey = "",
                            availableSites = emptyList(),
                            isBootLoading = false,
                            bootError = msg.ifBlank { getString(R.string.home39_subscription_error) }
                        )
                    }
                }
            }
        })
    }

    private fun loadJar() {
        val spider = ApiConfig.get().spider
        if (!spider.isNullOrEmpty()) {
            ApiConfig.get().loadJar(
                onlyConfigChanged,
                spider,
                object : LoadConfigCallback {
                    override fun success() {
                        jarInitOk = true
                        mHandler.postDelayed({ initData() }, 40)
                    }

                    override fun retry() {}

                    override fun error(msg: String) {
                        jarInitOk = true
                        mHandler.post {
                            ToastUtils.showShort(getString(R.string.home39_extension))
                            initData()
                        }
                    }
                }
            )
        } else {
            jarInitOk = true
            mHandler.post { initData() }
        }
    }

    private fun loadContinueWatching() {
        historyRequest?.cancel()
        historyRequest = viewLifecycleOwner.lifecycleScope.launch {
            val (list, collected) = withContext(Dispatchers.IO) {
                val records = if (Hawk.get(HawkConfig.PRIVATE_BROWSING, false)) emptyList() else try {
                    RoomDataManger.getAllVodRecord(20).map { vod ->
                        if (!vod.playNote.isNullOrEmpty()) {
                            vod.note = vod.playNote
                        }
                        vod
                    }
                } catch (_: Throwable) {
                    emptyList()
                }
                val keys = try {
                    RoomDataManger.getAllVodCollect()
                        ?.map {
                            val key = it.sourceKey.orEmpty()
                            val legacyTitle = if (ApiConfig.rawSourceKey(key) == key) it.name else null
                            CollectionKey(key, it.vodId.orEmpty(), legacyTitle)
                        }
                        ?.toSet()
                        ?: emptySet()
                } catch (_: Throwable) {
                    emptySet()
                }
                records to keys
            }
            uiState.value = uiState.value.copy(
                continueWatching = list,
                collectedKeys = collected
            )
        }
    }

    private fun toggleHeroCollect(video: Movie.Video) {
        val sourceKey = video.sourceKey?.takeIf { it.isNotBlank() }
            ?: ApiConfig.get().homeSourceBean?.key
            ?: ""
        val vodId = video.id.orEmpty()
        if (sourceKey.isEmpty() || vodId.isEmpty()) {
            handleVideoClick(video)
            return
        }
        val key = CollectionKey(ApiConfig.get().getStorageKey(sourceKey), vodId)
        lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) {
                try {
                    val info = VodInfo().apply {
                        id = vodId
                        name = video.name
                        pic = video.pic
                    }
                    if (RoomDataManger.isVodCollect(key.storageKey, vodId, info.name)) {
                        RoomDataManger.deleteVodCollect(key.storageKey, info)
                        false
                    } else {
                        RoomDataManger.insertVodCollect(key.storageKey, info)
                        true
                    }
                } catch (_: Throwable) {
                    null
                }
            }
            if (added != null) {
                val next = uiState.value.collectedKeys.toMutableSet()
                if (added) next.add(key) else {
                    next.remove(key)
                    next.remove(CollectionKey(sourceKey, vodId, video.name))
                }
                uiState.value = uiState.value.copy(collectedKeys = next)
                ToastUtils.showShort(if (added) getString(R.string.home39_favorite_added) else getString(R.string.home39_removed))
            }
        }
    }

    private fun selectCategoryTab(index: Int) {
        val tabs = uiState.value.tabs
        if (index !in tabs.indices) return
        uiState.value = uiState.value.copy(selectedTabIndex = index)
        val tab = tabs[index]
        if (tab.id != "my0") {
            val existing = uiState.value.categoryFeeds[tab.id]
            if (existing == null || !existing.hasLoaded) {
                loadCategoryPage(tab, reset = true)
            }
        }
    }

    private fun applyCategoryFilters(selectedFilters: Map<String, String>) {
        val activeTab = uiState.value.tabs.getOrNull(uiState.value.selectedTabIndex) ?: return
        activeTab.filterSelect.clear()
        selectedFilters.forEach { (k, v) ->
            if (v.isNotEmpty()) activeTab.filterSelect[k] = v
        }
        uiState.value = uiState.value.copy(
            showFilterSheet = false,
            filterRevision = uiState.value.filterRevision + 1
        )
        loadCategoryPage(activeTab, reset = true)
    }

    private fun loadCategoryPage(sortData: MovieSort.SortData, reset: Boolean) {
        val catId = sortData.id ?: return
        val feeds = uiState.value.categoryFeeds.toMutableMap()
        val prev = feeds[catId] ?: CategoryFeedState()
        val nextPage = if (reset) 1 else prev.page
        if (!reset && (prev.isLoading || prev.isLoadingMore || nextPage > prev.maxPage)) return

        val token = ++nextListToken
        categoryRequestTokens[catId] = token
        feeds[catId] = if (reset) {
            CategoryFeedState(page = 1, maxPage = 1, isLoading = true, isLoadingMore = false)
        } else {
            prev.copy(isLoadingMore = true, errorMsg = null)
        }
        uiState.value = uiState.value.copy(categoryFeeds = feeds)
        sourceViewModel?.getListForCategory(sortData, nextPage, token)
    }

    private fun handleVideoClick(video: Movie.Video) {
        val activeTab = uiState.value.tabs.getOrNull(uiState.value.selectedTabIndex)
        val uiTag = activeTab?.flag?.firstOrNull() ?: '0'
        if ((uiTag == '1' || uiTag == '2') && (video.tag == "folder" || video.tag == "cover") && activeTab != null) {
            val stack = folderStacks.getOrPut(uiState.value.selectedTabIndex) { ArrayDeque() }
            stack.addLast(activeTab.id to activeTab.flag)
            activeTab.id = video.id
            activeTab.flag = if (video.tag == "folder") "1" else null
            loadCategoryPage(activeTab, reset = true)
            return
        }

        val homeSourceBean = ApiConfig.get().homeSourceBean
        val allowFastSearch = activeTab == null ||
            activeTab.flag.isNullOrEmpty() ||
            activeTab.flag.length < 2 ||
            activeTab.flag[1] == '1'
        val bundle = Bundle().apply {
            putString("id", video.id)
            putString("sourceKey", video.sourceKey ?: homeSourceBean?.key ?: "")
            putString("title", video.name)
        }
        if (homeSourceBean != null && homeSourceBean.isQuickSearch && Hawk.get(HawkConfig.FAST_SEARCH_MODE, false) && allowFastSearch) {
            jumpActivity(FastSearchActivity::class.java, bundle)
        } else if (TextUtils.isEmpty(video.id) || video.id.startsWith("msearch:")) {
            jumpActivity(FastSearchActivity::class.java, bundle)
        } else {
            jumpActivity(DetailActivity::class.java, bundle)
        }
    }

    private fun openHistoryDetail(vod: VodInfo) {
        (activity as? MainActivity)?.let { host ->
            LibraryNavigation.open(host, vod.storageKey, vod.id, vod.name)
        }
    }

    private fun openSearchFor(title: String) {
        if (title.isBlank()) return
        val bundle = Bundle().apply { putString("title", title) }
        jumpActivity(FastSearchActivity::class.java, bundle)
    }

    private fun openSiteSheet() {
        val sites = ApiConfig.get().sourceBeanList ?: emptyList()
        uiState.value = uiState.value.copy(
            availableSites = sites.toList(),
            activeSiteKey = ApiConfig.get().homeSourceBean?.key ?: "",
            showSiteSheet = true
        )
    }

    private fun resetHomeContent(reloadFullConfig: Boolean) {
        cancelHomeRequest()
        mHandler.removeCallbacksAndMessages(null)
        OkGo.getInstance().cancelTag("home_cat_list")
        categoryRequestTokens.clear()
        folderStacks.clear()
        val home = if (reloadFullConfig) null else ApiConfig.get().homeSourceBean
        val nextSiteName = if (home != null && !home.name.isNullOrEmpty()) {
            home.name
        } else {
            resolveActiveSubscriptionName()
        }
        uiState.value = uiState.value.copy(
            siteName = nextSiteName,
            activeSiteKey = if (home != null) (home.key ?: "") else "",
            availableSites = if (reloadFullConfig) emptyList() else uiState.value.availableSites,
            isBootLoading = true,
            bootError = null,
            tabs = emptyList(),
            selectedTabIndex = 0,
            featuredVideos = emptyList(),
            categoryFeeds = emptyMap(),
            showSiteSheet = false,
            showFilterSheet = false
        )
    }

    /** 切换订阅时立即清掉旧配置，切换同一订阅内的站点时只重载首页。 */
    fun reloadSources(reloadFullConfig: Boolean) {
        if (reloadFullConfig) ApiConfig.get().clearRuntimeConfig()
        resetHomeContent(reloadFullConfig)
        if (reloadFullConfig || !dataInitOk || !jarInitOk) {
            notifyLiveOnConfigSuccess = reloadFullConfig
            dataInitOk = false
            jarInitOk = false
            onlyConfigChanged = false
            (mActivity as? MainActivity)?.useCacheConfig = false
            initData()
        } else {
            loadHome()
        }
    }

    /** 供 MainActivity 返回键调用：文件夹回退 -> 回到首个分类 -> 交给宿主退出 */
    fun handleBack(): Boolean {
        val state = uiState.value
        if (state.showFilterSheet) {
            uiState.value = state.copy(showFilterSheet = false)
            return true
        }
        if (state.showSiteSheet) {
            uiState.value = state.copy(showSiteSheet = false)
            return true
        }
        val activeTab = state.tabs.getOrNull(state.selectedTabIndex)
        if (activeTab != null) {
            val stack = folderStacks[state.selectedTabIndex]
            if (stack != null && stack.isNotEmpty()) {
                val (prevId, prevFlag) = stack.removeLast()
                activeTab.id = prevId
                activeTab.flag = prevFlag
                loadCategoryPage(activeTab, reset = true)
                return true
            }
        }
        if (state.selectedTabIndex != 0) {
            selectCategoryTab(0)
            return true
        }
        return false
    }

    override fun onDestroyView() {
        cancelHomeRequest()
        mHandler.removeCallbacksAndMessages(null)
        OkGo.getInstance().cancelTag("home_cat_list")
        super.onDestroyView()
    }

    override fun onDestroy() {
        mHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
        ControlManager.get().stopServer()
    }
}
