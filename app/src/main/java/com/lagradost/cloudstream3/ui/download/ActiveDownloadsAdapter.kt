package com.lagradost.cloudstream3.ui.download

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.Formatter
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.RecyclerView
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.download.queue.DownloadAdapterQueue
import com.lagradost.cloudstream3.utils.AppContextUtils.getNameFull
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.cloudstream3.ui.settings.Globals
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadQueueWrapper
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager

/** Live queue rows displayed before the saved downloads on the same screen. */
class ActiveDownloadsAdapter : RecyclerView.Adapter<ActiveDownloadsAdapter.Holder>() {
    private data class Progress(val bytes: Long, val total: Long, val time: Long, val speed: Long)
    private val progress = mutableMapOf<Int, Progress>()
    private var items: List<DownloadQueueWrapper> = emptyList()
    private val main = Handler(Looper.getMainLooper())
    private var attached = false
    private val onProgress: (Triple<Int, Long, Long>) -> Unit = { (id, bytes, total) ->
        main.post {
            if (attached) {
                val now = SystemClock.elapsedRealtime()
                val old = progress[id]
                val elapsed = if (old == null) 0 else now - old.time
                val speed = if (old != null && elapsed > 0 && bytes >= old.bytes)
                    (bytes - old.bytes) * 1000 / elapsed else 0
                progress[id] = Progress(bytes, total, now, speed)
                val index = items.indexOfFirst { it.id == id }
                if (index >= 0) notifyItemChanged(index)
            }
        }
    }
    private val onStatus: (Pair<Int, VideoDownloadManager.DownloadType>) -> Unit = { (id, status) ->
        main.post {
            if (attached) {
                if (status == VideoDownloadManager.DownloadType.IsStopped ||
                    status == VideoDownloadManager.DownloadType.IsFailed
                ) {
                    val index = items.indexOfFirst { it.id == id }
                    if (index >= 0) {
                        items = items.filterNot { it.id == id }
                        progress.remove(id)
                        notifyItemRemoved(index)
                    }
                } else {
                    val index = items.indexOfFirst { it.id == id }
                    if (index >= 0) notifyItemChanged(index)
                }
            }
        }
    }

    fun submitQueue(queue: DownloadAdapterQueue) {
        items = (queue.currentDownloads + queue.queue).distinctBy { it.id }
        progress.keys.retainAll(items.map { it.id }.toSet())
        notifyDataSetChanged()
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        attached = true
        VideoDownloadManager.downloadProgressEvent += onProgress
        VideoDownloadManager.downloadStatusEvent += onStatus
    }
    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        attached = false
        VideoDownloadManager.downloadProgressEvent -= onProgress
        VideoDownloadManager.downloadStatusEvent -= onStatus
        super.onDetachedFromRecyclerView(recyclerView)
    }

    class Holder(val row: LinearLayout, val title: TextView, val detail: TextView,
                 val bar: ProgressBar, val toggle: ImageButton, val cancel: ImageButton,
                 val poster: ImageView?) : RecyclerView.ViewHolder(row)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        val dp = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt())
            setBackgroundResource(R.drawable.home_rounded_section)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins((16 * dp).toInt(), (6 * dp).toInt(), (16 * dp).toInt(), (6 * dp).toInt()) }
            isFocusable = true
        }
        val poster = if (Globals.isLayout(Globals.PHONE) && !Globals.isLayout(Globals.TV or Globals.EMULATOR)) {
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(com.google.android.material.color.MaterialColors.getColor(context, R.attr.primaryGrayBackground, android.graphics.Color.DKGRAY))
                    cornerRadius = 12 * dp
                }
                clipToOutline = true
                contentDescription = null
                layoutParams = LinearLayout.LayoutParams((48 * dp).toInt(), (66 * dp).toInt()).apply {
                    marginEnd = (12 * dp).toInt()
                }
                row.addView(this)
            }
        } else null
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val title = TextView(context).apply { textSize = 16f; setTextColor(context.obtainStyledAttributes(intArrayOf(R.attr.textColor)).let { a -> try { a.getColor(0, -1) } finally { a.recycle() } }) }
        val detail = TextView(context).apply { textSize = 12f; setTextColor(title.currentTextColor) }
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            val attrs = context.obtainStyledAttributes(intArrayOf(R.attr.colorPrimary))
            try {
                progressTintList = attrs.getColorStateList(0)
                indeterminateTintList = attrs.getColorStateList(0)
            } finally { attrs.recycle() }
        }
        column.addView(title); column.addView(detail); column.addView(bar, LinearLayout.LayoutParams(-1, (5 * dp).toInt()))
        fun button(): ImageButton = ImageButton(context).apply {
            setBackgroundResource(R.drawable.search_filter_circle)
            setColorFilter(title.currentTextColor)
            layoutParams = LinearLayout.LayoutParams((42 * dp).toInt(), (42 * dp).toInt()).apply {
                marginStart = (6 * dp).toInt()
            }
            isFocusable = true
        }
        val toggle = button(); val cancel = button()
        row.addView(toggle); row.addView(cancel)
        return Holder(row, title, detail, bar, toggle, cancel, poster)
    }

    override fun getItemCount() = items.size
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val context = holder.row.context
        val ep = item.downloadItem?.episode
        val saved = item.resumePackage?.item?.ep
        holder.poster?.loadImage(item.downloadItem?.resultPoster ?: saved?.poster)
        val showName = item.downloadItem?.resultName ?: saved?.mainName.orEmpty()
        val episodeName = ep?.name ?: saved?.name
        val episode = ep?.episode ?: saved?.episode
        val season = ep?.season ?: saved?.season
        val episodeText = context.getNameFull(episodeName, episode, season)
        holder.title.text = if (item.id == item.parentId || episodeText.isBlank()) showName else "$showName · $episodeText"
        val status = VideoDownloadManager.downloadStatus[item.id]
        val isActive = item.isCurrentlyDownloading()
        val isPaused = status == VideoDownloadManager.DownloadType.IsPaused
        val p = progress[item.id]
        val pct = if (p != null && p.total > 0) (p.bytes.toDouble() * 100 / p.total).toInt().coerceIn(0, 100) else 0
        holder.bar.isIndeterminate = p == null || p.total <= 0
        if (!holder.bar.isIndeterminate) holder.bar.progress = pct
        val state = when { !isActive -> context.getString(R.string.download_waiting); isPaused -> context.getString(R.string.download_paused); else -> context.getString(R.string.download_in_progress) }
        val speed = if (p != null && !isPaused && isActive) " · ${Formatter.formatShortFileSize(context, p.speed)}/s" else ""
        holder.detail.text = if (p != null && p.total > 0) "$state · $pct%$speed" else state
        holder.toggle.isEnabled = isActive
        val phone = Globals.isLayout(Globals.PHONE) && !Globals.isLayout(Globals.TV or Globals.EMULATOR)
        holder.toggle.setImageResource(
            if (phone) {
                if (isPaused) R.drawable.phone_download_resume else R.drawable.phone_download_pause
            } else {
                if (isPaused) R.drawable.ic_baseline_play_arrow_24 else android.R.drawable.ic_media_pause
            }
        )
        holder.toggle.contentDescription = context.getString(if (isPaused) R.string.popup_resume_download else R.string.popup_pause_download)
        holder.toggle.setOnClickListener {
            val action = if (isPaused) VideoDownloadManager.DownloadActionType.Resume else VideoDownloadManager.DownloadActionType.Pause
            VideoDownloadManager.downloadEvent.invoke(item.id to action)
        }
        holder.cancel.setImageResource(R.drawable.ic_baseline_close_24)
        holder.cancel.contentDescription = context.getString(R.string.cancel)
        holder.cancel.setOnClickListener {
            if (phone) {
                showPhoneCancelDialog(holder, item.id)
            } else {
                AlertDialog.Builder(context).setMessage(R.string.cancel_download_keep_file)
                    .setPositiveButton(R.string.yes) { _, _ -> VideoDownloadManager.cancelKeepingPartial(context, item.id) }
                    .setNegativeButton(R.string.no, null).show()
            }
        }
    }
    private fun showPhoneCancelDialog(holder: Holder, itemId: Int) {
        val context = holder.row.context
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()
        val textColor = holder.title.currentTextColor
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(17))
            setBackgroundResource(R.drawable.home_rounded_section)
        }
        content.addView(TextView(context).apply {
            setText(R.string.cancel_download_title)
            setTextColor(textColor)
            textSize = 19f
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        content.addView(TextView(context).apply {
            setText(R.string.cancel_download_partial_message)
            setTextColor(textColor)
            textSize = 15f
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        })
        val actions = LinearLayout(context).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(17) }
        }
        content.addView(actions)
        val dialog = AlertDialog.Builder(context).setView(content).create()
        fun addAction(label: Int, onClick: () -> Unit) {
            // The visible pill is compact; its parent retains a 48dp touch target.
            val target = android.widget.FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                contentDescription = context.getString(label)
                setOnClickListener { onClick() }
            }
            val pill = TextView(context).apply {
                setText(label)
                setTextColor(textColor)
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(16), 0, dp(16), 0)
                minWidth = dp(72)
                setBackgroundResource(R.drawable.phone_download_dialog_button)
                isDuplicateParentStateEnabled = true
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            target.addView(pill, android.widget.FrameLayout.LayoutParams(-1, dp(38), Gravity.CENTER))
            actions.addView(target, LinearLayout.LayoutParams(dp(80), dp(48)).apply { marginStart = dp(2) })
        }
        addAction(R.string.no) { dialog.dismiss() }
        addAction(R.string.yes) {
            dialog.dismiss()
            VideoDownloadManager.cancelAndDeletePartial(context, itemId)
        }
        dialog.setOnShowListener {
            dialog.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                val width = minOf(dp(390), context.resources.displayMetrics.widthPixels - dp(36))
                setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        dialog.show()
    }

}

/** Apply the compact app pill styling to the phone multi-select toolbar controls. */
internal fun styleDownloadSelectionControls(
    delete: Button,
    toggleAll: Button,
    cancel: ImageButton,
) {
    val context = delete.context
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val primary = com.google.android.material.color.MaterialColors.getColor(
        delete, R.attr.colorPrimary
    )
    val text = com.google.android.material.color.MaterialColors.getColor(
        delete, R.attr.textColor
    )
    val outline = com.google.android.material.color.MaterialColors.getColor(
        delete, R.attr.roundedSurfaceOutline
    )
    fun pill(button: Button, filled: Boolean) {
        val background = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (filled) primary else android.graphics.Color.TRANSPARENT)
            cornerRadius = dp(22).toFloat()
            if (!filled) setStroke(dp(1), outline)
        }
        button.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf((text and 0x00ffffff) or 0x22000000),
            background, null
        )
        button.setTextColor(if (filled) text else text)
        button.textSize = 14f
        button.isAllCaps = false
        button.minHeight = dp(40)
        button.minimumHeight = dp(40)
        button.setPadding(dp(16), 0, dp(16), 0)
        button.layoutParams = button.layoutParams.apply {
            height = dp(40)
            if (width == ViewGroup.LayoutParams.WRAP_CONTENT) width = ViewGroup.LayoutParams.WRAP_CONTENT
        }
        button.stateListAnimator = null
    }
    pill(delete, true)
    pill(toggleAll, false)
    cancel.apply {
        val size = dp(40)
        layoutParams = layoutParams.apply { width = size; height = size }
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf((text and 0x00ffffff) or 0x22000000),
            android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.TRANSPARENT)
                cornerRadius = dp(20).toFloat()
            }, null
        )
        setColorFilter(text)
    }
}
