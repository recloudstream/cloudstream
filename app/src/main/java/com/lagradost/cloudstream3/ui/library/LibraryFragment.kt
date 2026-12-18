package com.lagradost.cloudstream3.ui.library

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
import android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
import android.view.animation.AlphaAnimation
import android.widget.TextView
import android.widget.HorizontalScrollView
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.annotation.StringRes
import androidx.core.view.allViews
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.fasterxml.jackson.annotation.JsonProperty
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.openBrowser
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.databinding.FragmentLibraryBinding
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.debugAssert
import com.lagradost.cloudstream3.mvvm.observe
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.syncproviders.SyncIdName
import com.lagradost.cloudstream3.ui.AutofitRecyclerView
import com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment
import com.lagradost.cloudstream3.utils.txt
import com.lagradost.cloudstream3.utils.PhoneRoundedDesign
import com.lagradost.cloudstream3.ui.BaseFragment
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_LOAD
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_SHOW_METADATA
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.isLandscape
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen
import com.lagradost.cloudstream4.compose.CloudStreamThemeAppSettings
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.AppContextUtils.reduceDragSensitivity
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showLibrarySortDialog
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.getSpanCount
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

const val LIBRARY_FOLDER = "library_folder"

enum class LibraryOpenerType(@StringRes val stringRes: Int) {
    Default(R.string.action_default),
    Provider(R.string.none),
    Browser(R.string.browser),
    Search(R.string.search),
    None(R.string.none),
}

/** Used to store how the user wants to open said poster */
@Serializable
data class LibraryOpener(
    @JsonProperty("openType") @SerialName("openType") val openType: LibraryOpenerType,
    @JsonProperty("providerData") @SerialName("providerData") val providerData: ProviderLibraryData?,
)

@Serializable
data class ProviderLibraryData(
    @JsonProperty("apiName") @SerialName("apiName") val apiName: String,
)

class LibraryFragment : BaseFragment<FragmentLibraryBinding>(
    BaseFragment.BindingCreator.Bind(FragmentLibraryBinding::bind)
) {
    companion object {
        fun newInstance() = LibraryFragment()

        /**
         * Store which page was last seen when exiting the fragment and returning
         **/
        const val VIEWPAGER_ITEM_KEY = "viewpager_item"
    }

    private val libraryViewModel: LibraryViewModel by activityViewModels()
    private var wrapsPhoneLibraryPages = false
    private var phoneLibraryPageCount = 0

    private fun logicalLibraryPage(adapterPosition: Int): Int {
        val count = phoneLibraryPageCount
        if (!wrapsPhoneLibraryPages || count <= 1) return adapterPosition.coerceIn(0, (count - 1).coerceAtLeast(0))
        return when (adapterPosition) {
            0 -> count - 1
            count + 1 -> 0
            else -> (adapterPosition - 1).coerceIn(0, count - 1)
        }
    }

    private fun libraryAdapterPosition(logicalPosition: Int): Int =
        logicalPosition.coerceIn(0, (phoneLibraryPageCount - 1).coerceAtLeast(0)) +
            if (wrapsPhoneLibraryPages && phoneLibraryPageCount > 1) 1 else 0

    private fun normalizeLibrarySentinel(adapterPosition: Int): Int? {
        if (!wrapsPhoneLibraryPages || phoneLibraryPageCount <= 1) return null
        return when (adapterPosition) {
            0 -> phoneLibraryPageCount
            phoneLibraryPageCount + 1 -> 1
            else -> null
        }
    }

    override fun pickLayout(): Int? =
        if (isLayout(PHONE)) R.layout.fragment_library else R.layout.fragment_library_tv

    override fun onSaveInstanceState(outState: Bundle) {
        binding?.viewpager?.currentItem?.let { currentItem ->
            outState.putInt(VIEWPAGER_ITEM_KEY, logicalLibraryPage(currentItem))
        }
        super.onSaveInstanceState(outState)
    }

    override fun fixLayout(view: View) {
        fixSystemBarsPadding(
            view,
            padBottom = isLandscape(),
            padLeft = !isLayout(PHONE)
        )
    }

    @SuppressLint("ResourceType", "CutPasteId")
    override fun onBindingCreated(
        binding: FragmentLibraryBinding,
        savedInstanceState: Bundle?
    ) {
        // Match the Settings page background around the search field and tabs.
        // The content panel already uses home_rounded_section, the same themed
        // surface and outline as the Search result cards.
        if (isLayout(PHONE) && !isLayout(
                com.lagradost.cloudstream3.ui.settings.Globals.TV or
                    com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
            )
        ) {
            val background = com.google.android.material.color.MaterialColors.getColor(
                binding.root, R.attr.primaryBlackBackground
            )
            binding.root.setBackgroundColor(background)
            binding.root.findViewById<View>(R.id.search_bar)?.setBackgroundColor(background)
            binding.root.findViewById<View>(R.id.library_tab_layout)?.setBackgroundColor(background)
        }
        binding.sortFab.setOnClickListener(sortChangeClickListener)
        val phoneLibrary = isLayout(PHONE) && !isLayout(
            com.lagradost.cloudstream3.ui.settings.Globals.TV or
                com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
        )
        wrapsPhoneLibraryPages = phoneLibrary
        val phoneChipScroll = binding.root.findViewById<HorizontalScrollView>(R.id.phone_library_filter_chips)
        val phoneChipGroup = binding.root.findViewById<ChipGroup>(R.id.library_chip_group)
        fun phoneMotionMode(): String {
            val enabled = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ||
                android.animation.ValueAnimator.areAnimatorsEnabled()
            return if (enabled) androidx.preference.PreferenceManager.getDefaultSharedPreferences(binding.root.context)
                .getString("bottom_navigation_animation", "spring") ?: "spring" else "off"
        }
        var pageMotion: android.animation.ValueAnimator? = null
        fun stopPhonePageMotion() {
            pageMotion?.cancel()
            pageMotion = null
            if (binding.viewpager.isFakeDragging) binding.viewpager.endFakeDrag()
        }
        fun movePhonePage(target: Int) {
            val pager = binding.viewpager
            stopPhonePageMotion()
            val current = pager.currentItem
            val currentLogical = logicalLibraryPage(current)
            val targetLogical = target.coerceIn(0, (phoneLibraryPageCount - 1).coerceAtLeast(0))
            if (targetLogical == currentLogical) return
            val targetAdapter = when {
                phoneLibrary && phoneLibraryPageCount > 1 && currentLogical == phoneLibraryPageCount - 1 && targetLogical == 0 ->
                    phoneLibraryPageCount + 1
                phoneLibrary && phoneLibraryPageCount > 1 && currentLogical == 0 && targetLogical == phoneLibraryPageCount - 1 -> 0
                else -> libraryAdapterPosition(targetLogical)
            }
            val mode = phoneMotionMode()
            val width = pager.width
            if (mode == "off" || width <= 0 || !pager.beginFakeDrag()) {
                pager.setCurrentItem(targetAdapter, false)
                normalizeLibrarySentinel(targetAdapter)?.let { normalized ->
                    pager.post { if (pager.currentItem == targetAdapter) pager.setCurrentItem(normalized, false) }
                }
                return
            }
            val interpolator = when (mode) {
                "elastic" -> R.interpolator.bottom_nav_elastic_spring
                "spring" -> R.interpolator.bottom_nav_spring
                "soft" -> R.interpolator.bottom_nav_soft
                else -> android.R.interpolator.decelerate_quad
            }
            val durationMs = when (mode) { "elastic" -> 500L; "spring" -> 420L; "soft" -> 380L; else -> 300L }
            val rtl = pager.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val distance = (targetAdapter - current).toFloat() * width * if (rtl) 1f else -1f
            var previous = 0f
            var cancelled = false
            pageMotion = android.animation.ValueAnimator.ofFloat(0f, distance).apply {
                duration = durationMs
                this.interpolator = android.view.animation.AnimationUtils.loadInterpolator(pager.context, interpolator)
                addUpdateListener {
                    val value = it.animatedValue as Float
                    if (pager.isFakeDragging) pager.fakeDragBy(value - previous)
                    previous = value
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (pager.isFakeDragging) pager.endFakeDrag()
                        if (!cancelled && logicalLibraryPage(pager.currentItem) != targetLogical) {
                            pager.setCurrentItem(targetAdapter, false)
                        }
                        if (pageMotion === animation) pageMotion = null
                    }
                })
                start()
            }
        }
        if (phoneLibrary) binding.viewpager.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { stopPhonePageMotion() }
        })
        if (phoneLibrary) {
            binding.libraryTabLayout.isVisible = false
            phoneChipScroll?.isVisible = true
            binding.root.findViewById<View>(R.id.library_heading)?.isVisible = true
            binding.root.findViewById<Chip>(R.id.library_header_sort)?.apply {
                PhoneRoundedDesign.applyRoundedChip(this)
                isVisible = true
                setOnClickListener(sortChangeClickListener)
            }
            binding.sortFab.isVisible = false
            binding.root.findViewById<TextView>(R.id.library_page_count)?.text =
                binding.root.context.getString(R.string.library_item_count, 0)
        }
        // Filter copies for display only: saved library entries and sort order are untouched.
        val librarySearch = binding.root.findViewById<ComposeView>(R.id.library_search)
        var libraryQuery = ""
        fun updateLibraryHeader(pages: List<SyncAPI.Page>, position: Int) {
            val page = pages.getOrNull(position)
            val query = libraryQuery.trim()
            val count = page?.items?.count { query.isEmpty() || it.name.contains(query, ignoreCase = true) } ?: 0
            binding.root.findViewById<TextView>(R.id.library_page_title)?.text =
                page?.title?.asStringNull(binding.root.context).orEmpty()
            binding.root.findViewById<TextView>(R.id.library_page_count)?.text =
                binding.root.context.getString(R.string.library_item_count, count)
            binding.root.findViewById<TextView>(R.id.library_filter_empty)?.apply {
                isVisible = page != null && count == 0 && pages.any { it.items.isNotEmpty() }
                setText(if (query.isEmpty()) R.string.library_empty_tab else R.string.library_search_no_results)
            }
        }
        fun submitFilteredPages(pages: List<SyncAPI.Page>) {
            val query = libraryQuery.trim()
            val filtered = pages.map { page ->
                page.copy(items = CopyOnWriteArrayList(
                    if (query.isEmpty()) page.items else page.items.filter {
                        it.name.contains(query, ignoreCase = true)
                    }
                ))
            }
            phoneLibraryPageCount = pages.size
            val adapterPages = if (phoneLibrary && filtered.size > 1) {
                listOf(filtered.last()) + filtered + filtered.first()
            } else filtered
            (binding.viewpager.adapter as? ViewpagerAdapter)?.submitList(adapterPages)
            updateLibraryHeader(pages, logicalLibraryPage(binding.viewpager.currentItem))
        }
        librarySearch?.apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                CloudStreamThemeAppSettings {
                    val searchState = rememberTextFieldState()
                    LaunchedEffect(searchState) {
                        snapshotFlow { searchState.text.toString() }.collect { query ->
                            libraryQuery = query
                            (libraryViewModel.pages.value as? Resource.Success)?.value?.let(::submitFilteredPages)
                        }
                    }
                    SettingsFragmentScreen.SettingsSearch(searchState)
                }
            }
        }

        libraryViewModel.reloadPages(false)

        // The legacy padding/parallax transformer is independent of the selected
        // phone motion mode, so keep it for TV/other layouts only.
        binding.viewpager.setPageTransformer(if (phoneLibrary) null else LibraryScrollTransformer())

        if (phoneLibrary) {
            var chipScrollAnimator: android.animation.ValueAnimator? = null
            fun centerPhoneFilterChip(chip: Chip, animate: Boolean = true) {
                val scroll = phoneChipScroll ?: return
                val targetX = (chip.left - (scroll.width - chip.width) / 2).coerceAtLeast(0)
                val mode = phoneMotionMode()
                if (!animate || mode == "off") {
                    scroll.scrollTo(targetX, 0)
                    return
                }
                val motion = when (mode) {
                    "elastic" -> R.interpolator.bottom_nav_elastic_spring to 500L
                    "spring" -> R.interpolator.bottom_nav_spring to 420L
                    "soft" -> R.interpolator.bottom_nav_soft to 380L
                    else -> android.R.interpolator.decelerate_quad to 300L
                }
                chipScrollAnimator?.cancel()
                chipScrollAnimator = android.animation.ValueAnimator.ofInt(scroll.scrollX, targetX).apply {
                    duration = motion.second
                    interpolator = android.view.animation.AnimationUtils.loadInterpolator(scroll.context, motion.first)
                    addUpdateListener { scroll.scrollTo(it.animatedValue as Int, 0) }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            if (chipScrollAnimator === animation) chipScrollAnimator = null
                        }
                        override fun onAnimationCancel(animation: android.animation.Animator) {
                            if (chipScrollAnimator === animation) chipScrollAnimator = null
                        }
                    })
                    start()
                }
            }
            var dragTransition = false
            var settledPage = binding.viewpager.currentItem
            var pageSettleAnimator: android.animation.ValueAnimator? = null
            fun animatePageSettle(target: Int, wrapDirection: Int? = null) {
                val mode = phoneMotionMode()
                val settings = when (mode) {
                    "elastic" -> R.interpolator.bottom_nav_elastic_spring to 500L
                    "spring" -> R.interpolator.bottom_nav_spring to 420L
                    "soft" -> R.interpolator.bottom_nav_soft to 380L
                    else -> return // Smooth/off already use the pager's native settle.
                }
                val direction = (wrapDirection ?: (target - settledPage).compareTo(0)).compareTo(0).toFloat()
                if (direction == 0f) return
                val pagerRecycler = binding.viewpager.getChildAt(0) as? RecyclerView ?: return
                val page = pagerRecycler.findViewHolderForAdapterPosition(target)?.itemView ?: run {
                    binding.viewpager.post { animatePageSettle(target, wrapDirection) }
                    return
                }
                val distance = 8f * resources.displayMetrics.density * direction
                pageSettleAnimator?.cancel()
                page.translationX = distance
                pageSettleAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = settings.second
                    interpolator = android.view.animation.AnimationUtils.loadInterpolator(
                        page.context, settings.first
                    )
                    addUpdateListener { animator ->
                        page.translationX = distance * (1f - (animator.animatedValue as Float))
                    }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            page.translationX = 0f
                            if (pageSettleAnimator === animation) pageSettleAnimator = null
                        }
                        override fun onAnimationCancel(animation: android.animation.Animator) {
                            page.translationX = 0f
                            if (pageSettleAnimator === animation) pageSettleAnimator = null
                        }
                    })
                    start()
                }
            }
            binding.viewpager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageScrollStateChanged(state: Int) {
                    if (state == ViewPager2.SCROLL_STATE_DRAGGING) dragTransition = true
                    if (state == ViewPager2.SCROLL_STATE_IDLE) {
                        val pager = binding.viewpager
                        val adapterPosition = pager.currentItem
                        val normalized = normalizeLibrarySentinel(adapterPosition)
                        if (normalized != null) {
                            // Sentinel pages duplicate the opposite end. Jump to the
                            // matching real page without a visible discontinuity.
                            pager.setCurrentItem(normalized, false)
                            if (dragTransition) {
                                animatePageSettle(normalized, if (adapterPosition == 0) -1 else 1)
                            }
                            settledPage = normalized
                        } else {
                            if (dragTransition) animatePageSettle(adapterPosition)
                            settledPage = adapterPosition
                        }
                        dragTransition = false
                    }
                }

                override fun onPageSelected(position: Int) {
                    if (!dragTransition && binding.viewpager.scrollState == ViewPager2.SCROLL_STATE_IDLE) {
                        settledPage = position
                    }
                    val logicalPosition = logicalLibraryPage(position)
                    libraryViewModel.switchPage(logicalPosition)
                    val chip = phoneChipGroup?.getChildAt(logicalPosition) as? Chip ?: return
                    if (!chip.isChecked) phoneChipGroup.check(chip.id)
                    chip.post { centerPhoneFilterChip(chip) }
                }
            })
        }

        binding.viewpager.adapter = ViewpagerAdapter(
            { isScrollingDown: Boolean ->
                if (!phoneLibrary) {
                    if (isScrollingDown) {
                        binding.sortFab.shrink()
                    } else {
                        binding.sortFab.extend()
                    }
                }
            }) callback@{ searchClickCallback ->
            // To prevent future accidents
            debugAssert({
                searchClickCallback.card !is SyncAPI.LibraryItem
            }, {
                "searchClickCallback ${searchClickCallback.card} is not a LibraryItem"
            })

            val syncId = (searchClickCallback.card as SyncAPI.LibraryItem).syncId
            val syncName =
                libraryViewModel.currentSyncApi?.syncIdName ?: return@callback

            when (searchClickCallback.action) {
                SEARCH_ACTION_SHOW_METADATA -> {
                    (activity as? MainActivity)?.loadPopup(
                        searchClickCallback.card,
                        load = false
                    )
                    /*activity?.showPluginSelectionDialog(
                            syncId,
                            syncName,
                            searchClickCallback.card.apiName
                        )*/
                }

                SEARCH_ACTION_LOAD -> {
                    loadLibraryItem(syncName, syncId, searchClickCallback.card)
                }
            }
        }

        binding.apply {
            viewpager.offscreenPageLimit = 2
            viewpager.reduceDragSensitivity()
        }

        val startLoading = Runnable {
            binding.apply {
                gridview.numColumns = root.context.getSpanCount()
                gridview.adapter =
                    context?.let { LoadingPosterAdapter(it, 6 * 3) }
                libraryLoadingOverlay.isVisible = true
                libraryLoadingShimmer.startShimmer()
                emptyListTextview.isVisible = false
            }
        }

        val stopLoading = Runnable {
            binding.apply {
                gridview.adapter = null
                libraryLoadingOverlay.isVisible = false
                libraryLoadingShimmer.stopShimmer()
            }
        }

        val handler = Handler(Looper.getMainLooper())

        observe(libraryViewModel.pages) { resource ->
            when (resource) {
                is Resource.Success -> {
                    handler.removeCallbacks(startLoading)
                    val pages = resource.value
                    if (phoneLibrary) stopPhonePageMotion()
                    val showNotice = pages.all { it.items.isEmpty() }

                    binding.apply {
                        emptyListTextview.isVisible = showNotice
                        if (showNotice) {
                            if (isLayout(PHONE) && !isLayout(
                                    com.lagradost.cloudstream3.ui.settings.Globals.TV or
                                        com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
                                )
                            ) {
                                emptyListTextview.setText(R.string.empty_library_phone_message)
                            } else if (libraryViewModel.availableApiNames.size > 1) {
                                emptyListTextview.setText(R.string.empty_library_logged_in_message)
                            } else {
                                emptyListTextview.setText(R.string.empty_library_no_accounts_message)
                            }
                        }

                        submitFilteredPages(pages)
                        //fix focus on the viewpager itself
                        (viewpager.getChildAt(0) as RecyclerView).apply {
                            tag = "tv_no_focus_tag"
                            //isFocusable = false
                        }

                        // Using notifyItemRangeChanged keeps the animations when sorting
                        /*viewpager.adapter?.notifyItemRangeChanged(
                            0,
                            viewpager.adapter?.itemCount ?: 0
                        )*/

                        libraryViewModel.currentPage.value?.let { page ->
                            binding.viewpager.setCurrentItem(libraryAdapterPosition(page), false)
                        }

                        // Only stop loading after 300ms to hide the fade effect the viewpager produces when updating
                        // Without this there would be a flashing effect:
                        // loading -> show old viewpager -> black screen -> show new viewpager
                        handler.postDelayed(stopLoading, 300)

                        savedInstanceState?.getInt(VIEWPAGER_ITEM_KEY)?.let { currentPos ->
                            if (currentPos < 0) return@let
                            viewpager.setCurrentItem(libraryAdapterPosition(currentPos), false)
                            // Using remove() sets the key to 0 instead of removing it
                            savedInstanceState.putInt(VIEWPAGER_ITEM_KEY, -1)
                        }

                        // Since the animation to scroll multiple items is so much its better to just hide
                        // the viewpager a bit while the fastest animation is running
                        fun hideViewpager(distance: Int) {
                            if (distance < 3) return

                            val hideAnimation = AlphaAnimation(1f, 0f).apply {
                                duration = distance * 50L
                                fillAfter = true
                            }
                            val showAnimation = AlphaAnimation(0f, 1f).apply {
                                duration = distance * 50L
                                startOffset = distance * 100L
                                fillAfter = true
                            }
                            viewpager.startAnimation(hideAnimation)
                            viewpager.startAnimation(showAnimation)
                        }

                        if (phoneLibrary && phoneChipGroup != null) {
                            phoneChipGroup.removeAllViews()
                            pages.forEachIndexed { position, page ->
                                val chip = layoutInflater.inflate(
                                    R.layout.phone_library_filter_chip, phoneChipGroup, false
                                ) as Chip
                                chip.id = View.generateViewId()
                                chip.text = page.title.asStringNull(context)
                                PhoneRoundedDesign.applyRoundedChip(chip)
                                phoneChipGroup.addView(chip)
                                chip.setOnClickListener {
                                    if (logicalLibraryPage(viewpager.currentItem) != position) {
                                        movePhonePage(position)
                                    }
                                }
                            }
                            val selected = logicalLibraryPage(viewpager.currentItem)
                            (phoneChipGroup.getChildAt(selected) as? Chip)?.let { chip ->
                                phoneChipGroup.check(chip.id)
                                phoneChipScroll?.post {
                                    val targetX = (chip.left - (phoneChipScroll.width - chip.width) / 2).coerceAtLeast(0)
                                    phoneChipScroll.scrollTo(targetX, 0)
                                }
                            }
                            if (pages.isNotEmpty()) libraryViewModel.switchPage(selected)
                        } else {
                            TabLayoutMediator(
                                libraryTabLayout,
                                viewpager,
                            ) { tab, position ->
                                val title = pages.getOrNull(position)?.title?.asStringNull(context)
                                tab.text = title
                                if (isLayout(PHONE)) {
                                    val chip = layoutInflater.inflate(
                                        R.layout.phone_library_tab_chip, libraryTabLayout, false
                                    ) as com.google.android.material.chip.Chip
                                    chip.text = title
                                    // Keep the Home media-filter chip's complete ChipFilled
                                    // appearance, including its shape and stateful outline.
                                    tab.customView = chip
                                }
                                tab.view.tag = "tv_no_focus_tag"
                                tab.view.nextFocusDownId = R.id.search_result_root

                                tab.view.setOnClickListener {
                                    val currentItem = binding.viewpager.currentItem
                                    val distance = abs(position - currentItem)
                                    hideViewpager(distance)
                                }

                            }.attach()

                            if (isLayout(PHONE)) {
                                for (index in 0 until libraryTabLayout.tabCount) {
                                    val tab = libraryTabLayout.getTabAt(index)
                                    (tab?.customView as? com.google.android.material.chip.Chip)?.isChecked = tab?.isSelected == true
                                }
                            }
                            binding.libraryTabLayout.addOnTabSelectedListener(object :
                                TabLayout.OnTabSelectedListener {
                                override fun onTabSelected(tab: TabLayout.Tab?) {
                                    (tab?.customView as? com.google.android.material.chip.Chip)?.isChecked = true
                                    binding.libraryTabLayout.selectedTabPosition.let { page ->
                                        libraryViewModel.switchPage(page)
                                    }
                                }

                                override fun onTabUnselected(tab: TabLayout.Tab?) {
                                    (tab?.customView as? com.google.android.material.chip.Chip)?.isChecked = false
                                }
                                override fun onTabReselected(tab: TabLayout.Tab?) = Unit
                            })
                        }
                    }
                }

                is Resource.Loading -> {
                    // Only start loading after 200ms to prevent loading cached lists
                    handler.postDelayed(startLoading, 200)
                }

                is Resource.Failure -> {
                    stopLoading.run()
                    // No user indication it failed :(
                    // TODO
                }
            }
        }

        observe(libraryViewModel.currentPage) { position ->
            (libraryViewModel.pages.value as? Resource.Success)?.value?.let { pages ->
                updateLibraryHeader(pages, position)
            }
            val all = binding.viewpager.allViews.toList()
                .filterIsInstance<AutofitRecyclerView>()

            all.forEach { view ->
                view.isVisible = view.tag == position
                view.isFocusable = view.tag == position

                if (view.tag == position)
                    view.descendantFocusability = FOCUS_AFTER_DESCENDANTS
                else
                    view.descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            }
        }
    }

    private fun loadLibraryItem(
        syncName: SyncIdName,
        syncId: String,
        card: SearchResponse
    ) {
        // This basically first selects the individual opener and if that is default then
        // selects the whole list opener
        val savedListSelection =
            getKey<LibraryOpener>("$currentAccount/$LIBRARY_FOLDER", syncName.name)

        val savedSelection = getKey<LibraryOpener>(
            "$currentAccount/$LIBRARY_FOLDER",
            syncId
        ).takeIf {
            it?.openType != LibraryOpenerType.Default
        } ?: savedListSelection

        when (savedSelection?.openType) {
            null, LibraryOpenerType.Default -> {
                // Prevents opening MAL/AniList as a provider
                if (APIHolder.getApiFromNameNull(card.apiName) != null) {
                    activity?.loadSearchResult(
                        card
                    )
                } else {
                    // Search when no provider can open
                    QuickSearchFragment.pushSearch(
                        activity,
                        card.name
                    )
                }
            }

            LibraryOpenerType.None -> {}
            LibraryOpenerType.Provider ->
                savedSelection.providerData?.apiName?.let { apiName ->
                    activity?.loadResult(
                        card.url,
                        apiName,
                        card.name
                    )
                }

            LibraryOpenerType.Browser ->
                openBrowser(card.url)

            LibraryOpenerType.Search -> {
                QuickSearchFragment.pushSearch(
                    activity,
                    card.name
                )
            }
        }

    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val adapter = binding?.viewpager?.adapter ?: return
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    private val sortChangeClickListener = View.OnClickListener { view ->
        val methods = libraryViewModel.sortingMethods.map {
            txt(it.stringRes).asString(view.context)
        }

        activity?.showLibrarySortDialog(
            methods,
            libraryViewModel.sortingMethods.indexOf(libraryViewModel.currentSortingMethod),
            txt(R.string.sort_by).asString(view.context)
        ) { index ->
            libraryViewModel.sort(libraryViewModel.sortingMethods[index])
        }
    }
}
