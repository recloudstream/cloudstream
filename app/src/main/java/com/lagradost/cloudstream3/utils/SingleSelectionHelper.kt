package com.lagradost.cloudstream3.utils

import android.app.Activity
import android.app.Dialog
import android.text.Spanned
import android.view.LayoutInflater
import android.view.View
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.marginLeft
import androidx.core.view.marginRight
import androidx.core.view.marginTop
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.databinding.BottomInputDialogBinding
import com.lagradost.cloudstream3.databinding.BottomSelectionDialogBinding
import com.lagradost.cloudstream3.databinding.BottomTextDialogBinding
import com.lagradost.cloudstream3.databinding.OptionsPopupTvBinding
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.popupMenuNoIconsAndNoStringRes

object SingleSelectionHelper {
    fun Activity?.showOptionSelectStringRes(
        view: View?,
        poster: String?,
        options: List<Int>,
        tvOptions: List<Int> = listOf(),
        callback: (Pair<Boolean, Int>) -> Unit
    ) {
        if (this == null) return

        this.showOptionSelect(
            view,
            poster,
            options.map { this.getString(it) },
            tvOptions.map { this.getString(it) },
            callback
        )
    }

    private fun Activity?.showOptionSelect(
        view: View?,
        poster: String?,
        options: List<String>,
        tvOptions: List<String>,
        callback: (Pair<Boolean, Int>) -> Unit
    ) {
        if (this == null) return

        // This was temporarily removed until better UI is made
        /*if (isLayout(TV or EMULATOR)) {
            val binding = OptionsPopupTvBinding.inflate(layoutInflater)
            val dialog = AlertDialog.Builder(this, R.style.AlertDialogCustom)
                .setView(binding.root)
                .create()

            dialog.show()

            binding.listview1.let { listView ->
                listView.choiceMode = AbsListView.CHOICE_MODE_SINGLE
                listView.adapter =
                    ArrayAdapter<String>(this, R.layout.sort_bottom_single_choice_color).apply {
                        addAll(tvOptions)
                    }

                listView.setOnItemClickListener { _, _, i, _ ->
                    callback.invoke(Pair(true, i))
                    dialog.dismissSafe(this)
                }
            }

            binding.imageView.apply {
                isGone = poster.isNullOrEmpty()
                loadImage(poster)
            }
        } else {*/
        view?.popupMenuNoIconsAndNoStringRes(options.mapIndexed { index, s ->
            Pair(
                index,
                s
            )
        }) {
            callback(Pair(false, this.itemId))
        }
        //}
    }

    fun Activity?.showDialog(
        binding: BottomSelectionDialogBinding,
        dialog: Dialog,
        items: List<String>,
        selectedIndex: List<Int>,
        name: String,
        showApply: Boolean,
        isMultiSelect: Boolean,
        callback: (List<Int>) -> Unit,
        dismissCallback: () -> Unit,
        itemLayout: Int = R.layout.sort_bottom_single_choice
    ) {
        if (this == null) return


        PhoneRoundedDesign.applyActions(binding.root)
        if (dialog is AlertDialog) PhoneRoundedDesign.applyDialogWindow(dialog)
        val realShowApply = showApply || isMultiSelect
        val listView = binding.listview1
        val textView = binding.text1
        val applyButton = binding.applyBtt
        val cancelButton = binding.cancelBtt
        val applyHolder = binding.applyBttHolder

        if (isLayout(PHONE or EMULATOR) && dialog is BottomSheetDialog) {
            binding.dragHandle.isVisible = true
            listView.isNestedScrollingEnabled = true
        }

        applyHolder.isVisible = realShowApply
        if (!realShowApply) {
            val params = listView.layoutParams as LinearLayout.LayoutParams
            params.setMargins(listView.marginLeft, listView.marginTop, listView.marginRight, 0)
            listView.layoutParams = params
        }

        textView.text = name
        textView.isGone = name.isBlank()

        val phoneInstantActions = isLayout(PHONE) && !isLayout(TV or EMULATOR) &&
            itemLayout == R.layout.sort_bottom_single_choice_no_checkmark
        if (phoneInstantActions) {
            val mask = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 30f * resources.displayMetrics.density
                setColor(android.graphics.Color.WHITE)
            }
            listView.selector = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x337f7f7f), null, mask
            )
            listView.setDrawSelectorOnTop(true)
        }
        val arrayAdapter = object : ArrayAdapter<String>(this, itemLayout) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                return super.getView(position, convertView, parent).also { row ->
                    if (phoneInstantActions) row.foreground = null
                }
            }
        }
        arrayAdapter.addAll(items)

        listView.adapter = arrayAdapter
        if (isMultiSelect) {
            listView.choiceMode = AbsListView.CHOICE_MODE_MULTIPLE
        } else {
            listView.choiceMode = AbsListView.CHOICE_MODE_SINGLE
        }

        for (select in selectedIndex) {
            listView.setItemChecked(select, true)
        }

        selectedIndex.minOrNull()?.let {
            listView.setSelection(it)
        }

        //  var lastSelectedIndex = if(selectedIndex.isNotEmpty()) selectedIndex.first() else -1

        dialog.setOnDismissListener {
            dismissCallback.invoke()
        }

        listView.setOnItemClickListener { _, _, which, _ ->
            //  lastSelectedIndex = which
            if (realShowApply) {
                if (!isMultiSelect) {
                    listView.setItemChecked(which, true)
                }
            } else {
                callback.invoke(listOf(which))
                dialog.dismissSafe(this)
            }
        }
        if (realShowApply) {
            applyButton.setOnClickListener {
                val list = ArrayList<Int>()
                for (index in 0 until listView.count) {
                    if (listView.checkedItemPositions[index])
                        list.add(index)
                }
                callback.invoke(list)
                dialog.dismissSafe(this)
            }
            cancelButton.setOnClickListener {
                dialog.dismissSafe(this)
            }
        }

        // AlertDialogCustom is fullscreen for legacy layouts. Phone selection
        // dialogs should size to their content, capped for long provider lists.
        if (dialog is AlertDialog && isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
            val density = resources.displayMetrics.density
            val maxHeight = (resources.displayMetrics.heightPixels * 0.68f).toInt()
            val titleHeight = if (name.isBlank()) 0 else (64f * density).toInt()
            val rowsHeight = items.size * (62f * density).toInt()
            val listPadding = (42f * density).toInt()
            val actionHeight = if (realShowApply) (60f * density).toInt() else 0
            val popupHeight = (titleHeight + rowsHeight + listPadding + actionHeight + (16f * density).toInt())
                .coerceAtMost(maxHeight).coerceAtLeast((160f * density).toInt())
            val horizontalMargin = (16f * density).toInt()
            val popupWidth = (resources.displayMetrics.widthPixels - horizontalMargin * 2).coerceAtLeast(1)
            binding.root.layoutParams = binding.root.layoutParams.apply { height = popupHeight }
            dialog.window?.apply {
                clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
                setLayout(popupWidth, popupHeight)
            }
        }
    }

    private fun Activity?.showInputDialog(
        binding: BottomInputDialogBinding,
        dialog: Dialog,
        value: String,
        name: String,
        textInputType: Int?,
        callback: (String) -> Unit,
        dismissCallback: () -> Unit
    ) {
        if (this == null) return

        PhoneRoundedDesign.applyActions(binding.root)
        PhoneRoundedDesign.applyFields(binding.root)
        val inputView = binding.nginxTextInput
        val textView = binding.text1
        val applyButton = binding.applyBtt
        val cancelButton = binding.cancelBtt
        val applyHolder = binding.applyBttHolder

        applyHolder.isVisible = true
        textView.text = name

        if (textInputType != null) {
            inputView.inputType = textInputType // 16 for website url input type
        }
        inputView.setText(value, TextView.BufferType.EDITABLE)


        applyButton.setOnClickListener {
            callback.invoke(inputView.text.toString())  // try to save the setting, using callback
            dialog.dismissSafe(this)
        }

        cancelButton.setOnClickListener {  // just dismiss
            dialog.dismissSafe(this)
        }

        dialog.setOnDismissListener {
            dismissCallback.invoke()
        }

    }

    fun Activity?.showMultiDialog(
        items: List<String>,
        selectedIndex: List<Int>,
        name: String,
        dismissCallback: () -> Unit,
        callback: (List<Int>) -> Unit,
    ) {
        if (this == null) return

        val binding: BottomSelectionDialogBinding = BottomSelectionDialogBinding.inflate(
            LayoutInflater.from(this)
        )
        val builder =
            AlertDialog.Builder(this, R.style.AlertDialogCustom)
                .setView(binding.root)

        val dialog = builder.create()
        dialog.show()
        showDialog(
            binding,
            dialog,
            items,
            selectedIndex,
            name,
            showApply = true,
            isMultiSelect = true,
            callback,
            dismissCallback
        )
    }

    fun Activity?.showDialog(
        items: List<String>, selectedIndex: Int, name: String, showApply: Boolean,
        dismissCallback: () -> Unit, callback: (Int) -> Unit,
    ) = showStyledSelection(items, selectedIndex, name, showApply, dismissCallback, false, callback)

    fun Activity?.showPhoneCloneDialog(
        items: List<String>, selectedIndex: Int, name: String, showApply: Boolean,
        dismissCallback: () -> Unit, callback: (Int) -> Unit,
    ) = showStyledSelection(items, selectedIndex, name, showApply, dismissCallback, true, callback)

    private fun Activity?.showStyledSelection(
        items: List<String>,
        selectedIndex: Int,
        name: String,
        showApply: Boolean,
        dismissCallback: () -> Unit,
        phoneCloneStyle: Boolean,
        callback: (Int) -> Unit,
    ) {
        if (this == null) return

        val binding: BottomSelectionDialogBinding = BottomSelectionDialogBinding.inflate(
            LayoutInflater.from(this)
        )
        val builder =
            AlertDialog.Builder(this, R.style.AlertDialogCustom)
                .setView(binding.root)

        val dialog = builder.create()
        dialog.show()


        showDialog(
            binding,
            dialog,
            items,
            listOf(selectedIndex),
            name,
            showApply,
            false,
            { if (it.isNotEmpty()) callback.invoke(it.first()) },
            dismissCallback
        )
        if (phoneCloneStyle && isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
            val metrics = resources.displayMetrics
            val popupHeight = (metrics.heightPixels * 0.65f).toInt().coerceAtLeast(1)
            val horizontalMargin = (16f * metrics.density).toInt()
            val popupWidth = (metrics.widthPixels - horizontalMargin * 2).coerceAtLeast(1)
            binding.root.layoutParams = binding.root.layoutParams.apply {
                height = popupHeight
            }
            dialog.window?.apply {
                // AlertDialogCustom is fullscreen for legacy layouts. This selection
                // should instead be a centered, bounded phone popup like our other cards.
                clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
                setBackgroundDrawableResource(R.drawable.phone_search_provider_dialog_background)
                setLayout(popupWidth, popupHeight)
                com.lagradost.cloudstream4.compose.PhoneDialogBlur.apply(this, this@showStyledSelection)
            }
            binding.cancelBtt.apply {
                backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
                strokeWidth = resources.displayMetrics.density.toInt().coerceAtLeast(1)
                strokeColor = android.content.res.ColorStateList.valueOf(
                    com.google.android.material.color.MaterialColors.getColor(this, R.attr.roundedSurfaceOutline)
                )
            }
        }
    }

    /** Result-page choices use a contrasting surface behind the rounded rows. */
    fun Activity?.showPhoneResultDialog(
        items: List<String>,
        selectedIndex: Int,
        name: String,
        showApply: Boolean,
        dismissCallback: () -> Unit,
        callback: (Int) -> Unit,
    ) {
        if (this == null) return
        val binding = BottomSelectionDialogBinding.inflate(LayoutInflater.from(this))
        val dialog = AlertDialog.Builder(this, R.style.AlertDialogCustom).setView(binding.root).create()
        dialog.show()
        val phone = isLayout(PHONE) && !isLayout(TV or EMULATOR)
        showDialog(binding, dialog, items, listOf(selectedIndex), name, showApply, false,
            { if (it.isNotEmpty()) callback(it.first()) }, dismissCallback,
            itemLayout = if (phone) R.layout.phone_selection_right_check else R.layout.sort_bottom_single_choice)
        if (phone) {
            dialog.window?.setBackgroundDrawableResource(R.drawable.phone_search_provider_dialog_background)
        }
    }

    /** Only for a low amount of items */
    fun Activity?.showBottomDialog(
        items: List<String>,
        selectedIndex: Int,
        name: String,
        showApply: Boolean,
        dismissCallback: () -> Unit,
        callback: (Int) -> Unit,
    ) {
        if (this == null) return

        val binding: BottomSelectionDialogBinding = BottomSelectionDialogBinding.inflate(
            LayoutInflater.from(this)
        )

        val builder =
            BottomSheetDialog(this)
        builder.setContentView(binding.root)

        builder.show()
        showDialog(
            binding,
            builder,
            items,
            listOf(selectedIndex),
            name,
            showApply,
            false,
            { if (it.isNotEmpty()) callback.invoke(it.first()) },
            dismissCallback
        )
    }

    /** Existing episode-sort sheet remains separate from Library's phone dialog. */
    fun Activity?.showEpisodeSortDialog(
        items: List<String>, selectedIndex: Int, name: String, callback: (Int) -> Unit
    ) {
        if (this == null) return
        if (!isLayout(PHONE) || isLayout(TV or EMULATOR)) {
            showBottomDialog(items, selectedIndex, name, false, {}, callback)
            return
        }
        val binding = BottomSelectionDialogBinding.inflate(LayoutInflater.from(this))
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(binding.root)
        // Only Library Sort gets this subtle spring-like entrance; other dialogs stay unchanged.
        dialog.window?.setWindowAnimations(R.style.Animation_LibrarySortSheet)
        dialog.show()
        showDialog(binding, dialog, items, listOf(selectedIndex), name, false, false,
            { if (it.isNotEmpty()) callback(it.first()) }, {},
            itemLayout = R.layout.phone_library_sort_choice)
    }

    /** Centered Library Sort popup, matching the phone Search provider dialog. */
    fun Activity?.showLibrarySortDialog(
        items: List<String>, selectedIndex: Int, name: String, callback: (Int) -> Unit
    ) {
        if (this == null) return
        if (!isLayout(PHONE) || isLayout(TV or EMULATOR)) {
            showBottomDialog(items, selectedIndex, name, false, {}, callback)
            return
        }
        val content = LayoutInflater.from(this).inflate(R.layout.phone_library_sort_dialog, null)
        val title = content.findViewById<TextView>(R.id.library_sort_title)
        title.text = name
        val maxHeight = (resources.displayMetrics.heightPixels * 0.65f).toInt()
        val width = (resources.displayMetrics.widthPixels * 0.9f).toInt()
        val innerWidth = (width - content.paddingLeft - content.paddingRight).coerceAtLeast(1)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(innerWidth, View.MeasureSpec.EXACTLY)
        val unbounded = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        title.measure(widthSpec, unbounded)
        val list = content.findViewById<android.widget.ListView>(R.id.library_sort_list)
        list.divider = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        list.dividerHeight = (8 * resources.displayMetrics.density).toInt()
        list.choiceMode = AbsListView.CHOICE_MODE_SINGLE
        val adapter = ArrayAdapter(this, R.layout.search_provider_choice_phone, items)
        list.adapter = adapter
        // Measure the actual rows (including scaled/wrapped text), then cap the
        // list so longer content still scrolls instead of filling the screen.
        var rowsHeight = list.paddingTop + list.paddingBottom
        var reusable: View? = null
        for (index in items.indices) {
            reusable = adapter.getView(index, reusable, list)
            reusable.measure(widthSpec, unbounded)
            rowsHeight += reusable.measuredHeight
        }
        rowsHeight += list.dividerHeight * (items.size - 1).coerceAtLeast(0)
        val listParams = list.layoutParams as android.widget.LinearLayout.LayoutParams
        val available = (maxHeight - content.paddingTop - content.paddingBottom - title.measuredHeight - listParams.topMargin).coerceAtLeast(1)
        listParams.height = rowsHeight.coerceAtMost(available)
        listParams.weight = 0f
        list.layoutParams = listParams
        list.setItemChecked(selectedIndex, true)
        val dialog = AlertDialog.Builder(this).setView(content).create()
        list.setOnItemClickListener { _, _, position, _ ->
            callback(position)
            dialog.dismissSafe(this)
        }
        dialog.show()
        dialog.window?.apply {
            com.lagradost.cloudstream4.compose.PhoneDialogBlur.apply(this, this@showLibrarySortDialog)
        }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            width,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    fun Activity.showBottomDialogInstant(
        items: List<String>,
        name: String,
        dismissCallback: () -> Unit,
        callback: (Int) -> Unit,
    ): BottomSheetDialog {
        val builder =
            BottomSheetDialog(this)

        val binding: BottomSelectionDialogBinding = BottomSelectionDialogBinding.inflate(
            LayoutInflater.from(this)
        )

        //builder.setContentView(R.layout.bottom_selection_dialog_direct)
        builder.setContentView(binding.root)
        builder.show()
        showDialog(
            binding,
            builder,
            items,
            emptyList(),
            name,
            showApply = false,
            isMultiSelect = false,
            callback = { if (it.isNotEmpty()) callback.invoke(it.first()) },
            dismissCallback = dismissCallback,
            itemLayout = R.layout.sort_bottom_single_choice_no_checkmark
        )
        return builder
    }

    fun Activity.showNginxTextInputDialog(
        name: String,
        value: String,
        textInputType: Int?,
        dismissCallback: () -> Unit,
        callback: (String) -> Unit,
    ) {
        val builder = BottomSheetDialog(this)

        val binding: BottomInputDialogBinding = BottomInputDialogBinding.inflate(
            LayoutInflater.from(this)
        )

        builder.setContentView(binding.root)

        builder.show()
        showInputDialog(
            binding,
            builder,
            value,
            name,
            textInputType,  // type is a uri
            callback,
            dismissCallback
        )
    }

    fun Activity.showBottomDialogText(
        title: String,
        text: Spanned,
        dismissCallback: () -> Unit
    ) {
        val binding = BottomTextDialogBinding.inflate(layoutInflater)
        if (isLayout(PHONE)) {
            binding.dialogText.setBackgroundResource(R.drawable.home_rounded_section)
            val inset = (16 * resources.displayMetrics.density).toInt()
            binding.dialogText.setPadding(inset, inset, inset, inset)
        }
        val dialog = BottomSheetDialog(this)

        dialog.setContentView(binding.root)

        binding.dialogTitle.text = title
        binding.dialogText.text = text

        dialog.setOnDismissListener {
            dismissCallback.invoke()
        }

        dialog.show()
    }
}
