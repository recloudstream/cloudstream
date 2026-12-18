package com.lagradost.cloudstream3.ui.download

import android.app.Activity
import android.app.Dialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.os.Build
import android.text.format.Formatter.formatShortFileSize
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.view.doOnPreDraw
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.ConcatAdapter
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.databinding.FragmentDownloadsBinding
import com.lagradost.cloudstream3.databinding.StreamInputBinding
import com.lagradost.cloudstream3.isEpisodeBased
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.mvvm.observe
import com.lagradost.cloudstream3.mvvm.observeNullable
import com.lagradost.cloudstream3.ui.BaseFragment
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup.handleDownloadClick
import com.lagradost.cloudstream3.ui.download.queue.DownloadQueueViewModel
import com.lagradost.cloudstream3.ui.player.BasicLink
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.LinkGenerator
import com.lagradost.cloudstream3.ui.player.OfflinePlaybackHelper.playUri
import com.lagradost.cloudstream3.ui.result.FOCUS_SELF
import com.lagradost.cloudstream3.ui.result.setLinearListLayout
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLandscape
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen.launchSafe
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.attachBackPressedCallback
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.detachBackPressedCallback
import com.lagradost.cloudstream3.utils.DOWNLOAD_EPISODE_CACHE
import com.lagradost.cloudstream3.utils.DataStore.getFolderName
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.hideKeyboard
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream3.utils.UIHelper.setAppBarNoScrollFlagsOnTV
import java.net.URI

const val DOWNLOAD_NAVIGATE_TO = "downloadpage"

class DownloadFragment : BaseFragment<FragmentDownloadsBinding>(
    BaseFragment.BindingCreator.Inflate(FragmentDownloadsBinding::inflate)
) {

    private val downloadViewModel: DownloadViewModel by activityViewModels()
    private val downloadQueueViewModel: DownloadQueueViewModel by activityViewModels()

    private fun View.setLayoutWidth(weight: Long) {
        val param = LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.MATCH_PARENT,
            (weight.coerceAtLeast(0L) / 1_000_000_000f)
        )
        this.layoutParams = param
    }

    override fun onDestroyView() {
        activity?.detachBackPressedCallback("Downloads")
        super.onDestroyView()
    }

    override fun fixLayout(view: View) {
        fixSystemBarsPadding(
            view,
            padBottom = isLandscape(),
            padLeft = isLayout(TV or EMULATOR)
        )
    }

    override fun onBindingCreated(binding: FragmentDownloadsBinding) {
        hideKeyboard()
        binding.downloadAppbar.setAppBarNoScrollFlagsOnTV()
        binding.downloadDeleteAppbar.setAppBarNoScrollFlagsOnTV()
        if (isLayout(PHONE)) {
            if (!isLayout(TV or EMULATOR)) {
                // Match the space surrounding the storage card to the dark
                // downloads surface; keep the card's own surface untouched.
                val surroundingSurface = com.google.android.material.color.MaterialColors.getColor(
                    binding.root, R.attr.primaryBlackBackground
                )
                binding.root.setBackgroundColor(surroundingSurface)
                (binding.downloadAppbar.parent as? View)?.setBackgroundColor(surroundingSurface)
                (binding.textNoDownloads.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let { params ->
                    params.gravity = android.view.Gravity.CENTER
                    params.topMargin = 0
                    binding.textNoDownloads.layoutParams = params
                }
            }
            val density = resources.displayMetrics.density
            val pillCorner = com.google.android.material.shape.RelativeCornerSize(0.5f)
            binding.openLocalVideoButton.apply {
                setCustomSize((48 * density).toInt())
                // Keep the play action circular, but match Network stream's fill.
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    com.google.android.material.color.MaterialColors.getColor(this, R.attr.primaryGrayBackground)
                )
                shapeAppearanceModel = shapeAppearanceModel.toBuilder().setAllCornerSizes(pillCorner).build()
            }
            binding.downloadStreamButton.apply {
                shapeAppearanceModel = shapeAppearanceModel.toBuilder().setAllCornerSizes(pillCorner).build()
                layoutParams = layoutParams.apply { height = (48 * density).toInt() }
            }
            if (!isLayout(TV or EMULATOR)) {
                val outline = com.google.android.material.color.MaterialColors.getColor(
                    binding.root, R.attr.roundedSurfaceOutline
                )
                val stroke = density.coerceAtLeast(1f)
                binding.downloadStreamButton.apply {
                    strokeColor = android.content.res.ColorStateList.valueOf(outline)
                    strokeWidth = stroke.toInt()
                }
                // FAB includes shadow padding, so draw the outline around its content,
                // not the full view bounds. This leaves its size and elevation unchanged.
                binding.openLocalVideoButton.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    val fab = view as com.google.android.material.floatingactionbutton.FloatingActionButton
                    val content = android.graphics.Rect()
                    if (fab.getContentRect(content)) {
                        val border = android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(android.graphics.Color.TRANSPARENT)
                            setStroke(stroke.toInt().coerceAtLeast(1), outline)
                        }
                        fab.foreground = android.graphics.drawable.InsetDrawable(
                            border, content.left, content.top,
                            fab.width - content.right, fab.height - content.bottom
                        )
                    }
                }
            }
            (binding.downloadStreamButton.parent as? android.view.View)?.let { actions ->
                (actions.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { params ->
                    params.bottomMargin = (16 * density).toInt()
                    actions.layoutParams = params
                }
            }
            binding.downloadDeleteAppbar.setBackgroundResource(R.drawable.home_rounded_section)
            (binding.downloadDeleteAppbar.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { params ->
                val inset = (16 * resources.displayMetrics.density).toInt()
                params.marginStart = inset
                params.marginEnd = inset
                binding.downloadDeleteAppbar.layoutParams = params
            }
        }

        val adapter = DownloadAdapter(
            { click -> handleItemClick(click) },
            { click ->
                if (click.action == DOWNLOAD_ACTION_DELETE_FILE) {
                    context?.let { ctx ->
                        downloadViewModel.handleSingleDelete(ctx, click.data.id)
                    }
                } else handleDownloadClick(click)
            },
            { itemId, isChecked ->
                if (isChecked) {
                    downloadViewModel.addSelected(itemId)
                } else downloadViewModel.removeSelected(itemId)
            }
        )

        val activeAdapter = ActiveDownloadsAdapter()
        val inProgressHeading = DownloadsSectionAdapter(R.string.downloads_section_in_progress)
        val completedHeading = DownloadsSectionAdapter(R.string.downloads_section_completed)
        val phoneSections = isLayout(PHONE) && !isLayout(TV or EMULATOR)
        var activeIds = emptySet<Int>()
        var runningIds = emptySet<Int>()
        var headers = emptyList<VisualDownloadCached.Header>()
        fun updateLists() {
            // A movie currently in the queue is already shown above. Series
            // remain accessible below for their other downloaded episodes.
            val savedHeaders = headers.filterNot { it.child?.id?.let { id -> id in activeIds } == true }
            adapter.submitList(savedHeaders)
            inProgressHeading.setVisible(phoneSections && activeIds.isNotEmpty())
            completedHeading.setVisible(phoneSections && savedHeaders.isNotEmpty())
            binding.textNoDownloads.isVisible = headers.isEmpty() && activeIds.isEmpty()
        }

        observe(downloadViewModel.headerCards) { cards ->
            when (cards) {
                is Resource.Success -> {
                    headers = cards.value
                    updateLists()
                    binding.downloadLoading.isVisible = false
                    binding.downloadList.isVisible = true
                }

                is Resource.Loading -> {
                    binding.downloadList.isVisible = false
                    binding.downloadLoading.isVisible = true
                }

                is Resource.Failure -> {
                    binding.downloadList.isVisible = true
                    binding.downloadLoading.isVisible = false
                }
            }
        }

        val phoneStorageRing = isLayout(PHONE) && !isLayout(TV or EMULATOR)
        val ringLayout = binding.root.findViewById<View>(R.id.phone_storage_ring_layout)
        val ring = binding.root.findViewById<StorageRingView>(R.id.phone_storage_ring)
        // Downloaded bytes are already part of used storage; subtract them from
        // the white segment so the bar does not count them twice.
        fun updateStorageBar() {
            val used = (downloadViewModel.usedBytes.value ?: 0L).coerceAtLeast(0L)
            val app = (downloadViewModel.downloadBytes.value ?: 0L).coerceIn(0L, used)
            val free = (downloadViewModel.availableBytes.value ?: 0L).coerceAtLeast(0L)
            binding.downloadUsed.setLayoutWidth(used - app)
            binding.downloadApp.setLayoutWidth(app)
            binding.downloadFree.setLayoutWidth(free)
            if (phoneStorageRing) {
                ring?.setStorage(used, app, free)
                binding.root.findViewById<TextView>(R.id.phone_storage_used_value)?.text =
                    formatShortFileSize(binding.root.context, used)
                binding.root.findViewById<TextView>(R.id.phone_storage_app_value)?.text =
                    formatShortFileSize(binding.root.context, downloadViewModel.downloadBytes.value ?: 0L)
                binding.root.findViewById<TextView>(R.id.phone_storage_free_value)?.text =
                    formatShortFileSize(binding.root.context, free)
            }
        }

        observe(downloadViewModel.availableBytes) {
            updateStorageInfo(
                binding.root.context,
                it,
                R.string.free_storage,
                binding.downloadFreeTxt
            )
            updateStorageBar()
        }
        observe(downloadViewModel.usedBytes) {
            updateStorageInfo(
                binding.root.context,
                it,
                R.string.used_storage,
                binding.downloadUsedTxt
            )
            updateStorageBar()

            val hasBytes = it > 0
            if (hasBytes) {
                binding.downloadLoadingBytes.stopShimmer()
            } else binding.downloadLoadingBytes.startShimmer()

            // Keep the old layout measured but invisible so the ring uses the
            // same card footprint. TV/emulator retain the original bar.
            binding.downloadBytesBar.visibility = when {
                !hasBytes -> View.GONE
                phoneStorageRing -> View.INVISIBLE
                else -> View.VISIBLE
            }
            ringLayout?.isVisible = hasBytes && phoneStorageRing
            binding.downloadLoadingBytes.isGone = hasBytes
        }
        observe(downloadViewModel.downloadBytes) {
            updateStorageInfo(
                binding.root.context,
                it,
                R.string.app_storage,
                binding.downloadAppTxt
            )
            updateStorageBar()
        }
        observe(downloadQueueViewModel.childCards) { cards ->
            val newIds = (cards.currentDownloads + cards.queue).map { it.id }.toSet()
            activeAdapter.submitQueue(cards)
            val newRunningIds = com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.currentDownloads.value
            if (newIds != activeIds || newRunningIds != runningIds) {
                activeIds = newIds
                runningIds = newRunningIds
                context?.let { downloadViewModel.updateHeaderList(it) }
            }
            updateLists()
        }

        observe(downloadViewModel.selectedBytes) {
            updateDeleteButton(downloadViewModel.selectedItemIds.value?.count() ?: 0, it)
        }

        if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
            styleDownloadSelectionControls(binding.btnDelete, binding.btnToggleAll, binding.btnCancel)
        }

        binding.apply {
            btnDelete.setOnClickListener { view ->
                downloadViewModel.handleMultiDelete(view.context ?: return@setOnClickListener)
            }

            btnCancel.setOnClickListener {
                downloadViewModel.cancelSelection()
            }

            btnToggleAll.setOnClickListener {
                val allSelected = downloadViewModel.isAllHeadersSelected()
                if (allSelected) {
                    downloadViewModel.clearSelectedItems()
                } else {
                    downloadViewModel.selectAllHeaders()
                }
            }
        }

        observeNullable(downloadViewModel.selectedItemIds) { selection ->
            val isMultiDeleteState = selection != null
            adapter.setIsMultiDeleteState(isMultiDeleteState)
            binding.downloadDeleteAppbar.isVisible = isMultiDeleteState
            binding.downloadAppbar.isGone = isMultiDeleteState

            if (selection == null) {
                activity?.detachBackPressedCallback("Downloads")
                return@observeNullable
            }
            activity?.attachBackPressedCallback("Downloads") {
                downloadViewModel.cancelSelection()
            }
            updateDeleteButton(selection.count(), downloadViewModel.selectedBytes.value ?: 0L)

            binding.btnDelete.isVisible = selection.isNotEmpty()
            binding.selectItemsText.isVisible = selection.isEmpty()

            val allSelected = downloadViewModel.isAllHeadersSelected()
            if (allSelected) {
                binding.btnToggleAll.setText(R.string.deselect_all)
            } else binding.btnToggleAll.setText(R.string.select_all)
        }

        binding.downloadList.apply {
            setHasFixedSize(true)
            setItemViewCacheSize(20)
            this.adapter = if (phoneSections) {
                ConcatAdapter(inProgressHeading, activeAdapter, completedHeading, adapter)
            } else ConcatAdapter(activeAdapter, adapter)
            setLinearListLayout(
                isHorizontal = false,
                nextRight = FOCUS_SELF,
                nextDown = FOCUS_SELF,
            )
        }

        binding.apply {
            openLocalVideoButton.apply {
                isGone = isLayout(TV)
                setOnClickListener { openLocalVideo() }
            }
            downloadStreamButton.apply {
                isGone = isLayout(TV)
                setOnClickListener { showStreamInputDialog(it.context) }
            }

            // Queue rows now live at the top of the main list.
            downloadQueueButton.isGone = true

            downloadStreamButtonTv.isFocusableInTouchMode = isLayout(TV)
            downloadAppbar.isFocusableInTouchMode = isLayout(TV)

            downloadStreamButtonTv.setOnClickListener { showStreamInputDialog(it.context) }
            steamImageviewHolder.isVisible = isLayout(TV)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            binding.downloadList.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
                handleScroll(scrollY - oldScrollY)
            }
        }

        context?.let { downloadViewModel.updateHeaderList(it) }
    }

    private fun handleItemClick(click: DownloadHeaderClickEvent) {
        when (click.action) {
            DOWNLOAD_ACTION_GO_TO_CHILD -> {
                if (click.data.type.isEpisodeBased()) {
                    val folder =
                        getFolderName(DOWNLOAD_EPISODE_CACHE, click.data.id.toString())
                    activity?.navigate(
                        R.id.action_navigation_downloads_to_navigation_download_child,
                        DownloadChildFragment.newInstance(click.data.name, folder)
                    )
                }
            }

            DOWNLOAD_ACTION_LOAD_RESULT -> {
                activity?.loadResult(click.data.url, click.data.apiName, click.data.name)
            }
        }
    }

    private fun updateDeleteButton(count: Int, selectedBytes: Long) {
        val formattedSize = formatShortFileSize(context, selectedBytes)
        binding?.btnDelete?.text =
            getString(R.string.delete_format).format(count, formattedSize)
    }

    private fun updateStorageInfo(
        context: Context,
        bytes: Long,
        @StringRes stringRes: Int,
        textView: TextView?
    ) {
        textView?.text = getString(R.string.storage_size_format).format(
            getString(stringRes),
            formatShortFileSize(context, bytes)
        )
    }

    private fun openLocalVideo() {
        val intent = Intent()
            .setAction(Intent.ACTION_GET_CONTENT)
            .setType("video/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(FLAG_GRANT_READ_URI_PERMISSION) // Request temporary access
        safe {
            videoResultLauncher.launchSafe(
                Intent.createChooser(
                    intent,
                    getString(R.string.open_local_video)
                )
            )
        }
    }

    private fun showStreamInputDialog(context: Context) {
        val dialog = Dialog(context, R.style.AlertDialogCustom)
        val binding = StreamInputBinding.inflate(dialog.layoutInflater)
        com.lagradost.cloudstream3.utils.PhoneRoundedDesign.applyFields(binding.root)
        dialog.setContentView(binding.root)
        if (isLayout(PHONE)) {
            val density = context.resources.displayMetrics.density
            // Referer remains supported on TV, but is unnecessary clutter in
            // the compact phone stream popup; the player can still use its default.
            binding.streamReferer.isGone = true
            // The invisible HLS switch used match_parent height plus a large weight,
            // leaving a blank column between the URL field and action buttons.
            binding.hlsSwitch.isGone = true
            (binding.hlsSwitch.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                params.weight = 0f
                binding.hlsSwitch.layoutParams = params
            }
            dialog.window?.setBackgroundDrawableResource(R.drawable.phone_stream_dialog_background)
            binding.applyBtt.cornerRadius = (30 * density).toInt()
            binding.cancelBtt.cornerRadius = (30 * density).toInt()
            (binding.streamReferer.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.topMargin = (8 * density).toInt()
                binding.streamReferer.layoutParams = params
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                binding.streamUrl.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                binding.streamReferer.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            val textColor = com.google.android.material.color.MaterialColors.getColor(binding.root, R.attr.textColor)
            val hintColor = com.google.android.material.color.MaterialColors.getColor(binding.root, R.attr.grayTextColor)
            listOf(binding.streamUrl, binding.streamReferer).forEach { field ->
                field.setTextColor(textColor)
                field.setHintTextColor(hintColor)
            }
        }
        dialog.show()
        if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
            val compactWidth = (context.resources.displayMetrics.widthPixels * 0.88f).toInt()
            dialog.window?.setLayout(compactWidth, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            // Match the wider natural label so both buttons remain equal without
            // truncating translated text or larger accessibility font sizes.
            binding.root.doOnPreDraw {
                val width = maxOf(binding.applyBtt.width, binding.cancelBtt.width)
                if (width > 0) {
                    listOf(binding.applyBtt, binding.cancelBtt).forEach { button ->
                        button.layoutParams = button.layoutParams.apply { this.width = width }
                    }
                }
            }
        }

        var preventAutoSwitching = false
        binding.hlsSwitch.setOnClickListener { preventAutoSwitching = true }

        binding.streamReferer.doOnTextChanged { text, _, _, _ ->
            if (!preventAutoSwitching) activateSwitchOnHls(text?.toString(), binding)
        }

        if (isLayout(PHONE)) {
            // Never read the clipboard on open; users can still paste manually.
            binding.streamUrl.doOnTextChanged { text, _, _, _ ->
                if (!preventAutoSwitching) activateSwitchOnHls(text?.toString(), binding)
            }
        } else {
            (activity?.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.let { copy ->
                    val fixedText = copy.trim()
                    binding.streamUrl.setText(fixedText)
                    activateSwitchOnHls(fixedText, binding)
                }
        }

        binding.applyBtt.setOnClickListener {
            val url = binding.streamUrl.text?.toString()
            if (url.isNullOrEmpty()) {
                showToast(R.string.error_invalid_url, Toast.LENGTH_SHORT)
            } else {
                val referer = binding.streamReferer.text?.toString()
                activity?.navigate(
                    R.id.global_to_navigation_player,
                    GeneratorPlayer.newInstance(
                        LinkGenerator(
                            listOf(BasicLink(url)),
                            extract = true,
                            refererUrl = referer,
                            id = url.hashCode()
                        ), 0
                    )
                )
                dialog.dismissSafe(activity)
            }
        }

        binding.cancelBtt.setOnClickListener {
            dialog.dismissSafe(activity)
        }
    }

    private fun activateSwitchOnHls(text: String?, binding: StreamInputBinding) {
        binding.hlsSwitch.isChecked = safe {
            URI(text).path?.substringAfterLast(".")?.contains("m3u")
        } == true
    }

    private fun handleScroll(dy: Int) {
        if (dy > 0) {
            binding?.downloadStreamButton?.shrink()
        } else if (dy < -5) {
            binding?.downloadStreamButton?.extend()
        }
    }

    // Open local video from files using content provider x safeFile
    private val videoResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val selectedVideoUri = result.data?.data ?: return@registerForActivityResult
        playUri(activity ?: return@registerForActivityResult, selectedVideoUri)
    }
}