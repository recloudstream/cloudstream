package com.lagradost.cloudstream3.ui.search

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.core.view.doOnLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AllLanguagesName
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKeys
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.MainActivity.Companion.afterPluginsLoadedEvent
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.databinding.FragmentSearchBinding
import com.lagradost.cloudstream3.databinding.TvtypesChipsScrollBinding
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.observe
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.BaseAdapter
import com.lagradost.cloudstream3.ui.BaseFragment
import com.lagradost.cloudstream3.ui.home.HomeFragment
import com.lagradost.cloudstream3.ui.home.HomeFragment.Companion.currentSpan
import com.lagradost.cloudstream3.ui.home.HomeFragment.Companion.loadHomepageList
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.ui.home.ParentItemAdapter
import com.lagradost.cloudstream3.ui.result.FOCUS_SELF
import com.lagradost.cloudstream3.ui.result.setLinearListLayout
import com.lagradost.cloudstream3.ui.setRecycledViewPool
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLandscape
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.AppContextUtils.filterSearchResultByFilmQuality
import com.lagradost.cloudstream3.utils.AppContextUtils.getApiProviderLangSettings
import com.lagradost.cloudstream3.utils.AppContextUtils.ownHide
import com.lagradost.cloudstream3.utils.AppContextUtils.ownShow
import com.lagradost.cloudstream3.utils.AppContextUtils.setDefaultFocus
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.Coroutines.main
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import com.lagradost.cloudstream3.utils.SubtitleHelper
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.attachBackPressedCallback
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.detachBackPressedCallback
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.getSpanCount
import com.lagradost.cloudstream3.utils.UIHelper.hideKeyboard
import java.util.concurrent.locks.ReentrantLock

class SearchFragment : BaseFragment<FragmentSearchBinding>(
    BaseFragment.BindingCreator.Bind(FragmentSearchBinding::bind)
) {
    companion object {
        fun List<SearchResponse>.filterSearchResponse(): List<SearchResponse> {
            return this.filter { response ->
                if (response is AnimeSearchResponse) {
                    val status = response.dubStatus
                    (status.isNullOrEmpty()) || (status.any {
                        APIRepository.dubStatusActive.contains(it)
                    })
                } else {
                    true
                }
            }
        }

        const val SEARCH_QUERY = "search_query"

        fun newInstance(query: String): Bundle {
            return Bundle().apply {
                if (query.isNotBlank()) putString(SEARCH_QUERY, query)
            }
        }
    }

    private val searchViewModel: SearchViewModel by activityViewModels()
    private var bottomSheetDialog: BottomSheetDialog? = null
    private var previousSoftInputMode: Int? = null

    override fun pickLayout(): Int? =
        if (isLayout(TV or EMULATOR)) R.layout.fragment_search_tv else R.layout.fragment_search

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        activity?.window?.let { window ->
            if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
                previousSoftInputMode = window.attributes.softInputMode
                // Preserve adjustment flags while changing only the initial keyboard state.
                val mode = (window.attributes.softInputMode and
                    WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE.inv()) or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                window.setSoftInputMode(mode)
            } else {
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            }
        }
        bottomSheetDialog?.ownShow()
        return super.onCreateView(inflater, container, savedInstanceState)
    }

    override fun onDestroyView() {
        hideKeyboard()
        bottomSheetDialog?.ownHide()
        activity?.detachBackPressedCallback("SearchFragment")
        previousSoftInputMode?.let { activity?.window?.setSoftInputMode(it) }
        previousSoftInputMode = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
            // A restored SearchView must not keep its cursor when returning to the tab.
            binding?.searchRoot?.apply {
                isFocusableInTouchMode = true
                requestFocus()
            }
        }
        searchViewModel.clearSuggestions()
        afterPluginsLoadedEvent += ::reloadRepos
    }

    override fun onStop() {
        super.onStop()
        afterPluginsLoadedEvent -= ::reloadRepos
    }

    var selectedSearchTypes = mutableListOf<TvType>()
    var selectedApis = mutableSetOf<String>()

    // Type chips only affect the displayed phone results. An empty selection means all types.
    private fun List<SearchResponse>.filterPhoneSearchTypes(): List<SearchResponse> {
        if (!isLayout(PHONE) || selectedSearchTypes.isEmpty()) return this
        return filter { it.type in selectedSearchTypes || (it.type == null && TvType.Others in selectedSearchTypes) }
    }

    private fun HomeViewModel.ExpandableHomepageList.filterPhoneSearchTypes() = copy(
        list = list.copy(list = list.list.filterPhoneSearchTypes())
    )

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("search_media_types", ArrayList(selectedSearchTypes.map { it.name }))
    }

    /** Search the providers explicitly selected in the filter. An empty saved
     * selection is the existing app convention for all available providers. */
    fun search(query: String?) {
        if (query.isNullOrBlank()) return
        searchViewModel.clearSuggestions()
        (binding?.searchMasterRecycler?.adapter as? BaseAdapter<*, *>)?.clearState()
        val providers = if (isLayout(PHONE)) {
            APIHolder.apis.withLock {
                APIHolder.apis.filter { api ->
                    (selectedApis.isEmpty() || api.name in selectedApis) &&
                        (selectedSearchTypes.isEmpty() || api.supportedTypes.any { it in selectedSearchTypes })
                }.map { it.name }.toSet()
            }
        } else selectedApis.toSet()
        // An empty provider set means "all" in SearchViewModel, so never pass
        // it when the phone filter explicitly selects no matching provider.
        if (isLayout(PHONE) && providers.isEmpty()) {
            showToast(R.string.search_select_one_provider)
            return
        }
        searchViewModel.searchAndCancel(query.trim(), providersActive = providers)
    }

    private fun reloadRepos(success: Boolean = false) = main {
        searchViewModel.reloadRepos()
    }

    override fun fixLayout(view: View) {
        fixSystemBarsPadding(
            view,
            padBottom = isLandscape(),
            padLeft = isLayout(TV or EMULATOR)
        )

        // Fix grid
        currentSpan = view.context.getSpanCount()
        binding?.searchAutofitResults?.spanCount = currentSpan
        HomeFragment.configEvent.invoke()
    }

    override fun onBindingCreated(
        binding: FragmentSearchBinding,
        savedInstanceState: Bundle?
    ) {
        if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
            // Take initial focus before SearchView can focus its editable text.
            binding.searchRoot.isFocusableInTouchMode = true
            binding.searchRoot.requestFocus()
        }
        reloadRepos()
        savedInstanceState?.getStringArrayList("search_media_types")?.let { saved ->
            selectedSearchTypes.clear()
            selectedSearchTypes.addAll(saved.mapNotNull { name -> TvType.entries.find { it.name == name } })
        }
        binding.apply {
            val adapter =
                SearchAdapter(
                    searchAutofitResults,
                ) { callback ->
                    SearchHelper.handleSearchClickCallback(callback)
                }

            searchRoot.findViewById<TextView>(androidx.appcompat.R.id.search_src_text)?.tag =
                "tv_no_focus_tag"
            searchAutofitResults.setRecycledViewPool(SearchAdapter.sharedPool)
            searchAutofitResults.adapter = adapter
            searchLoadingBar.alpha = 0f
        }

        // Phone-only Search color experiment. Match the Library search field's
        // surface and keep the page black in dark themes and white in light themes.
        if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
            val background = com.google.android.material.color.MaterialColors.getColor(
                binding.searchRoot, R.attr.primaryBlackBackground
            )
            val pageColor = if (androidx.core.graphics.ColorUtils.calculateLuminance(background) > 0.5) {
                android.graphics.Color.WHITE
            } else {
                android.graphics.Color.BLACK
            }
            binding.searchRoot.setBackgroundColor(pageColor)
            binding.searchHeaderBackground.setBackgroundColor(pageColor)
            binding.searchHistoryRecycler.setBackgroundColor(pageColor)
            binding.searchMasterRecycler.setBackgroundColor(pageColor)
            binding.searchAutofitResults.setBackgroundColor(pageColor)
            binding.searchPill.setBackgroundResource(R.drawable.phone_search_experiment_field)
        }

        val searchExitIcon =
            binding.mainSearch.findViewById<ImageView>(androidx.appcompat.R.id.search_close_btn)

        if (isLayout(PHONE)) {
            // The filter and field use the same Library search surface on phone.
            binding.searchFilterButton.setBackgroundResource(
                if (!isLayout(TV or EMULATOR)) R.drawable.phone_search_filter_inside
                else R.drawable.search_filter_circle
            )
            if (!isLayout(TV or EMULATOR)) {
                // Setting an inset background can replace ImageView padding; restore it
                // so the 20dp icon remains centered inside the 38dp visible circle.
                val iconPadding = (14 * binding.searchFilterButton.resources.displayMetrics.density + 0.5f).toInt()
                binding.searchFilterButton.setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
            }
            // SearchView's own style can inherit dark-theme defaults. Resolve colors
            // against the screen theme instead so day and night remain legible.
            val textColor = com.google.android.material.color.MaterialColors.getColor(binding.searchRoot, R.attr.textColor)
            val hintColor = com.google.android.material.color.MaterialColors.getColor(binding.searchRoot, R.attr.grayTextColor)
            binding.mainSearch.findViewById<TextView>(androidx.appcompat.R.id.search_src_text)?.apply {
                setTextColor(textColor)
                setHintTextColor(hintColor)
            }
            searchExitIcon?.imageTintList = android.content.res.ColorStateList.valueOf(textColor)
        }

        selectedApis = DataStoreHelper.searchPreferenceProviders.toMutableSet()

        // The search icon submits the typed query; typing still fetches suggestions.
        binding.searchSubmitButton.setOnClickListener {
            val query = binding.mainSearch.query.toString().trim()
            if (query.isNotEmpty()) binding.mainSearch.setQuery(query, true)
        }

        // Show loaded providers independently of the global media-type filter.
        // Edits stay local until Apply, and do not start a search automatically.
        binding.searchFilterButton.setOnClickListener { filterView ->
            val ctx = filterView.context
            val providers = APIHolder.apis.withLock { APIHolder.apis.toList() }
                .distinctBy { it.name }.sortedBy { it.name.lowercase() }
            val available = providers.map { it.name }.toSet()
            val selected = selectedApis.intersect(available).toMutableSet()
            if (selectedApis.isEmpty() || selected.isEmpty()) selected.addAll(available)

            val content = LayoutInflater.from(ctx).inflate(R.layout.search_provider_dialog, null)
            if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
                // Keep the row surface unchanged; only contrast the dialog behind it.
                val start = content.paddingStart
                val top = content.paddingTop
                val end = content.paddingEnd
                val bottom = content.paddingBottom
                content.setBackgroundResource(R.drawable.phone_search_provider_dialog_background)
                content.setPaddingRelative(start, top, end, bottom)
            }
            com.lagradost.cloudstream3.utils.PhoneRoundedDesign.applyActions(content)
            if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
                val density = content.resources.displayMetrics.density
                fun dp(value: Int) = (value * density + 0.5f).toInt()
                for (id in intArrayOf(R.id.provider_cancel, R.id.provider_apply)) {
                    content.findViewById<MaterialButton>(id).apply {
                        // 38dp pill inside a 48dp touch target, matching the compact phone dialogs.
                        layoutParams = layoutParams.apply { height = dp(48) }
                        minHeight = 0
                        minimumHeight = 0
                        minWidth = dp(72)
                        minimumWidth = dp(72)
                        insetTop = dp(5)
                        insetBottom = dp(5)
                        setPaddingRelative(dp(16), 0, dp(16), 0)
                        textSize = 14f
                        letterSpacing = 0f
                    }
                }
                content.findViewById<MaterialButton>(R.id.provider_cancel).apply {
                    strokeWidth = resources.displayMetrics.density.toInt().coerceAtLeast(1)
                    strokeColor = android.content.res.ColorStateList.valueOf(
                        com.google.android.material.color.MaterialColors.getColor(this, R.attr.roundedSurfaceOutline)
                    )
                }
            }
            val list = content.findViewById<ListView>(R.id.provider_list)
            // Keep action buttons outside the scrollable provider list, even for long lists.
            val height = (ctx.resources.displayMetrics.heightPixels * 0.65f).toInt()
            content.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
            val dialog = AlertDialog.Builder(ctx).setView(content).create()
            val multiLanguage = ctx.getApiProviderLangSettings().let {
                it.size > 1 || it.contains(AllLanguagesName)
            }
            var draftTypes = selectedSearchTypes.toList()
            val chips = TvtypesChipsScrollBinding.bind(content.findViewById(R.id.provider_types))
            val group = chips.tvtypesChips.homeSelectGroup
            val phone = isLayout(PHONE)
            if (phone) {
                chips.root.visibility = View.VISIBLE
                group.isSingleLine = true
                group.removeView(chips.tvtypesChips.homeSelectLivestreams)
                group.addView(chips.tvtypesChips.homeSelectLivestreams, 2)
                val radius = 30f * ctx.resources.displayMetrics.density
                for (index in 0 until group.childCount) {
                    (group.getChildAt(index) as? com.google.android.material.chip.Chip)?.let { chip ->
                        chip.shapeAppearanceModel = chip.shapeAppearanceModel.toBuilder()
                            .setAllCornerSizes(radius).build()
                        com.lagradost.cloudstream3.utils.PhoneRoundedDesign.applyChipOutline(chip)
                    }
                }
            }
            var visibleProviders = providers
            fun updateProviders() {
                visibleProviders = if (!phone || draftTypes.isEmpty()) providers else providers.filter { api ->
                    api.supportedTypes.any { it in draftTypes }
                }
                val labels = visibleProviders.map { provider ->
                    val flag = if (multiLanguage) SubtitleHelper.getFlagFromIso(provider.lang)?.plus(" ") ?: "" else ""
                    flag + provider.name
                }
                val choiceLayout = if (phone && !isLayout(TV or EMULATOR)) {
                    R.layout.search_provider_choice_phone
                } else {
                    R.layout.search_provider_choice
                }
                list.adapter = ArrayAdapter(ctx, choiceLayout, labels)
                visibleProviders.forEachIndexed { index, provider ->
                    list.setItemChecked(index, provider.name in selected)
                }
            }
            list.choiceMode = AbsListView.CHOICE_MODE_MULTIPLE
            list.divider = null
            list.dividerHeight = (8 * ctx.resources.displayMetrics.density).toInt()
            updateProviders()
            if (phone) HomeFragment.bindChips(chips.tvtypesChips, draftTypes, TvType.entries.toList()) { types ->
                draftTypes = types.toList()
                updateProviders()
            }
            list.setOnItemClickListener { _, _, index, _ ->
                val name = visibleProviders.getOrNull(index)?.name ?: return@setOnItemClickListener
                if (!selected.add(name)) selected.remove(name)
                list.setItemChecked(index, name in selected)
            }
            content.findViewById<MaterialButton>(R.id.provider_cancel).setOnClickListener {
                dialog.dismiss()
            }
            content.findViewById<MaterialButton>(R.id.provider_apply).setOnClickListener {
                if (providers.isNotEmpty() && visibleProviders.none { it.name in selected }) {
                    showToast(R.string.search_select_one_provider)
                } else {
                    selectedApis = selected.toMutableSet()
                    DataStoreHelper.searchPreferenceProviders = selected.toList()
                    if (phone) {
                        selectedSearchTypes = draftTypes.toMutableList()
                        DataStoreHelper.searchPreferenceTags = draftTypes
                    }
                    dialog.dismiss()
                }
            }

            dialog.show()
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            dialog.window?.setLayout(
                (ctx.resources.displayMetrics.widthPixels * 0.9f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            // AlertDialog's container may override the inflated root's layout params.
            content.layoutParams = content.layoutParams.apply { this.height = height }
            if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
                // Use the same reduced-radius, low-memory phone backdrop treatment as Home.
                dialog.window?.let { com.lagradost.cloudstream4.compose.PhoneDialogBlur.apply(it, ctx) }
            }
        }

        val settingsManager = context?.let { PreferenceManager.getDefaultSharedPreferences(it) }
        val isAdvancedSearch = settingsManager?.getBoolean("advanced_search", true) ?: true
        val isSearchSuggestionsEnabled = settingsManager?.getBoolean("search_suggestions_enabled", true) ?: true

        if (savedInstanceState == null) selectedSearchTypes = DataStoreHelper.searchPreferenceTags.toMutableList()

        // Expand the search pill on focus, like Library's search field. On
        // phones, suggestions remain available when the keyboard is dismissed.
        if (isLayout(PHONE)) {
            var focusAnimator: android.animation.ValueAnimator? = null
            binding.mainSearch.setOnQueryTextFocusChangeListener { _, hasFocus ->
                if (!hasFocus && isLayout(TV or EMULATOR)) searchViewModel.clearSuggestions()
                if (!isLayout(TV or EMULATOR)) {
                    val pill = binding.searchPill
                    val density = pill.resources.displayMetrics.density
                    val params = pill.layoutParams as android.widget.LinearLayout.LayoutParams
                    val start = params.marginStart
                    val end = params.marginEnd
                    val targetStart = ((if (hasFocus) 4 else 16) * density).toInt()
                    val targetEnd = ((if (hasFocus) 4 else 16) * density).toInt()
                    focusAnimator?.cancel()
                    val enabled = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ||
                        android.animation.ValueAnimator.areAnimatorsEnabled()
                    fun applyMargins(fraction: Float) {
                        params.marginStart = (start + (targetStart - start) * fraction).toInt()
                        params.marginEnd = (end + (targetEnd - end) * fraction).toInt()
                        pill.layoutParams = params
                    }
                    if (!enabled) {
                        applyMargins(1f)
                    } else {
                        focusAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                            duration = 220L
                            interpolator = android.view.animation.DecelerateInterpolator()
                            addUpdateListener { applyMargins(it.animatedValue as Float) }
                            start()
                        }
                    }
                }
            }
        }


        binding.mainSearch.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean {
                search(query)
                searchViewModel.clearSuggestions()

                binding.mainSearch.let {
                    hideKeyboard(it)
                }

                return true
            }

            override fun onQueryTextChange(newText: String): Boolean {
                //searchViewModel.quickSearch(newText)
                val showHistory = newText.isBlank()
                if (showHistory) {
                    searchViewModel.clearSearch()
                    searchViewModel.updateHistory()
                    searchViewModel.clearSuggestions()
                } else {
                    // Fetch suggestions when user is typing (if enabled)
                    if (isSearchSuggestionsEnabled) {
                        searchViewModel.fetchSuggestions(newText, minimumLength = if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) 1 else 2)
                    }
                }
                binding.apply {
                    searchHistoryRecycler.isVisible = showHistory
                    searchMasterRecycler.isVisible = !showHistory && isAdvancedSearch
                    searchAutofitResults.isVisible = !showHistory && !isAdvancedSearch
                    // Hide suggestions when showing history or showing search results
                    searchSuggestionsRecycler.isVisible = !showHistory && isSearchSuggestionsEnabled
                }

                return true
            }
        })

        fun updateGrid(list: List<SearchResponse>) {
            (binding.searchAutofitResults.adapter as? SearchAdapter)?.submitList(list.filterPhoneSearchTypes())
        }

        observe(searchViewModel.searchResponse) {
            when (it) {
                is Resource.Success -> {
                    updateGrid(it.value.list)
                    searchExitIcon?.alpha = 1f
                    binding.searchLoadingBar.alpha = 0f
                }

                is Resource.Failure -> {
                    // Toast.makeText(activity, "Server error", Toast.LENGTH_LONG).show()
                    searchExitIcon?.alpha = 1f
                    binding.searchLoadingBar.alpha = 0f
                }

                is Resource.Loading -> {
                    searchExitIcon?.alpha = 0f
                    binding.searchLoadingBar.alpha = 1f
                }
            }
        }

        val listLock = ReentrantLock()
        fun updateGrouped(list: Map<String, ExpandableSearchList>) {
            try {
                // https://stackoverflow.com/questions/6866238/concurrent-modification-exception-adding-to-an-arraylist
                listLock.lock()

                val pinnedOrder = DataStoreHelper.pinnedProviders.reversedArray()

                val sortedList = list.toList().sortedWith(compareBy { (providerName, _) ->
                    val index = pinnedOrder.indexOf(providerName)
                    if (index == -1) Int.MAX_VALUE else index
                })

                (binding.searchMasterRecycler.adapter as? ParentItemAdapter)?.apply {
                    val newItems = sortedList.map { (providerName, providerData) ->
                        val dataList = providerData.list
                        val dataListFiltered =
                            (context?.filterSearchResultByFilmQuality(dataList) ?: dataList).filterPhoneSearchTypes()

                        val homePageList = HomePageList(
                            providerName,
                            dataListFiltered
                        )

                        HomeViewModel.ExpandableHomepageList(
                            homePageList,
                            providerData.currentPage,
                            providerData.hasNext
                        )
                    }

                    submitList(newItems)
                    //notifyDataSetChanged()
                }
            } catch (e: Exception) {
                logError(e)
            } finally {
                listLock.unlock()
            }
        }
        observe(searchViewModel.currentSearch) { updateGrouped(it) }

        /*main_search.setOnQueryTextFocusChangeListener { _, b ->
            if (b) {
                // https://stackoverflow.com/questions/12022715/unable-to-show-keyboard-automatically-in-the-searchview
                showInputMethod(view.findFocus())
            }
        }*/
        //main_search.onActionViewExpanded()*/

        val masterAdapter =
            ParentItemAdapter(id = "masterAdapter".hashCode(), { callback ->
                SearchHelper.handleSearchClickCallback(callback)
            }, { item ->
                bottomSheetDialog = activity?.loadHomepageList(item, dismissCallback = {
                    bottomSheetDialog = null
                }, expandCallback = { name -> searchViewModel.expandAndReturn(name)?.filterPhoneSearchTypes() })
            }, expandCallback = { name ->
                ioSafe {
                    searchViewModel.expandAndReturn(name)?.filterPhoneSearchTypes()
                }
            })

        val historyAdapter = SearchHistoryAdaptor { click ->
            val searchItem = click.item
            when (click.clickAction) {
                SEARCH_HISTORY_OPEN -> {
                    if (searchItem == null) return@SearchHistoryAdaptor
                    searchViewModel.clearSearch()
                    if (searchItem.type.isNotEmpty()) {
                        selectedSearchTypes.clear()
                        selectedSearchTypes.addAll(searchItem.type)
                    }
                    binding.mainSearch.setQuery(searchItem.searchText, true)
                }

                SEARCH_HISTORY_REMOVE -> {
                    if (searchItem == null) return@SearchHistoryAdaptor
                    removeKey("$currentAccount/$SEARCH_HISTORY_KEY", searchItem.key)
                    searchViewModel.updateHistory()
                }

                SEARCH_HISTORY_CLEAR -> {
                    // Show confirmation dialog (from footer button)
                    activity?.let { ctx ->
                        val builder: AlertDialog.Builder = AlertDialog.Builder(ctx)
                        val dialogClickListener =
                            DialogInterface.OnClickListener { _, which ->
                                when (which) {
                                    DialogInterface.BUTTON_POSITIVE -> {
                                        removeKeys("$currentAccount/$SEARCH_HISTORY_KEY")
                                        searchViewModel.updateHistory()
                                    }

                                    DialogInterface.BUTTON_NEGATIVE -> {
                                    }
                                }
                            }

                        try {
                            builder.setTitle(R.string.clear_history).setMessage(
                                ctx.getString(R.string.delete_message).format(
                                    ctx.getString(R.string.history)
                                )
                            )
                                .setPositiveButton(R.string.sort_clear, dialogClickListener)
                                .setNegativeButton(R.string.cancel, dialogClickListener)
                            val dialog = builder.show()
                            if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
                                dialog.window?.setBackgroundDrawableResource(R.drawable.phone_search_provider_dialog_background)
                                val density = ctx.resources.displayMetrics.density
                                listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE).forEach { which ->
                                    val button = dialog.getButton(which)
                                    val positive = which == DialogInterface.BUTTON_POSITIVE
                                    val background = com.google.android.material.color.MaterialColors.getColor(
                                        button, if (positive) R.attr.textColor else R.attr.iconGrayBackground
                                    )
                                    val foreground = com.google.android.material.color.MaterialColors.getColor(
                                        button, if (positive) R.attr.iconGrayBackground else R.attr.textColor
                                    )
                                    val left = button.paddingLeft
                                    val top = button.paddingTop
                                    val right = button.paddingRight
                                    val bottom = button.paddingBottom
                                    val pill = android.graphics.drawable.GradientDrawable().apply {
                                        setColor(background)
                                        cornerRadius = 30f * density
                                        if (!positive) setStroke(density.toInt().coerceAtLeast(1),
                                            com.google.android.material.color.MaterialColors.getColor(button, R.attr.roundedSurfaceOutline))
                                    }
                                    button.backgroundTintList = null
                                    button.background = android.graphics.drawable.RippleDrawable(
                                        android.content.res.ColorStateList.valueOf(foreground and 0x00ffffff or 0x33000000), pill, null
                                    )
                                    button.setPadding(left, top, right, bottom)
                                    button.setTextColor(foreground)
                                }
                            }
                            dialog.setDefaultFocus()
                        } catch (e: Exception) {
                            logError(e)
                        }
                    }
                }

                else -> {
                    // wth are you doing???
                }
            }
        }

        val suggestionAdapter = SearchSuggestionAdapter { callback ->
            when (callback.clickAction) {
                SEARCH_SUGGESTION_CLICK -> {
                    // Search directly
                    binding.mainSearch.setQuery(callback.suggestion, true)
                    searchViewModel.clearSuggestions()
                }
                SEARCH_SUGGESTION_FILL -> {
                    // Fill the search box without searching
                    binding.mainSearch.setQuery(callback.suggestion, false)
                }
                SEARCH_SUGGESTION_CLEAR -> {
                    // Clear suggestions (from footer button)
                    searchViewModel.clearSuggestions()
                }
            }
        }

        binding.apply {
            searchHistoryRecycler.adapter = historyAdapter
            searchHistoryRecycler.setLinearListLayout(isHorizontal = false, nextRight = FOCUS_SELF)
            //searchHistoryRecycler.layoutManager = GridLayoutManager(context, 1)

            // Setup suggestions RecyclerView
            searchSuggestionsRecycler.adapter = suggestionAdapter
            searchSuggestionsRecycler.layoutManager = LinearLayoutManager(context)

            searchMasterRecycler.setRecycledViewPool(ParentItemAdapter.sharedPool)
            searchMasterRecycler.adapter = masterAdapter
            //searchMasterRecycler.setLinearListLayout(isHorizontal = false, nextRight = FOCUS_SELF)

            searchMasterRecycler.layoutManager = GridLayoutManager(context, 1)

            // Automatically search the specified query, this allows the app search to launch from intent
            var sq =
                arguments?.getString(SEARCH_QUERY) ?: savedInstanceState?.getString(SEARCH_QUERY)
            if (sq.isNullOrBlank()) {
                sq = MainActivity.nextSearchQuery
            }

            sq?.let { query ->
                if (query.isBlank()) return@let

                // Queries are dropped if you are submitted before layout finishes
                mainSearch.doOnLayout {
                    mainSearch.setQuery(query, true)
                }
                // Clear the query as to not make it request the same query every time the page is opened
                arguments?.remove(SEARCH_QUERY)
                savedInstanceState?.remove(SEARCH_QUERY)
                MainActivity.nextSearchQuery = null
            }
        }

        observe(searchViewModel.currentHistory) { list ->
            (binding.searchHistoryRecycler.adapter as? SearchHistoryAdaptor?)?.submitList(list)
             // Scroll to top to show newest items (list is sorted by newest first)
            if (list.isNotEmpty()) {
                binding.searchHistoryRecycler.scrollToPosition(0)
            }
        }

        // The phone type chips live in the provider dialog, not below Search.
        if (isLayout(PHONE)) binding.tvtypesChipsScroll.root.visibility = View.GONE

        // Observe search suggestions
        observe(searchViewModel.searchSuggestions) { suggestions ->
            val hasSuggestions = suggestions.isNotEmpty()
            binding.searchSuggestionsRecycler.isVisible = hasSuggestions
            (binding.searchSuggestionsRecycler.adapter as? SearchSuggestionAdapter?)?.submitList(suggestions)

            // On non-phone layouts, redirect focus and handle back button
            if (!isLayout(PHONE)) {
                if (hasSuggestions) {
                    binding.mainSearch.nextFocusDownId = R.id.search_suggestions_recycler
                    // Attach back button callback to clear suggestions
                    activity?.attachBackPressedCallback("SearchFragment") {
                        searchViewModel.clearSuggestions()
                    }
                } else {
                    // Reset to default focus target (history)
                    binding.mainSearch.nextFocusDownId = R.id.search_history_recycler
                    // Detach back button callback when no suggestions
                    activity?.detachBackPressedCallback("SearchFragment")
                }
            }
        }

        searchViewModel.updateHistory()
    }
}
