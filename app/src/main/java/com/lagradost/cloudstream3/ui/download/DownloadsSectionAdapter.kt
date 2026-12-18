package com.lagradost.cloudstream3.ui.download

import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.lagradost.cloudstream3.R

/** Phone-only list heading, shown only when its corresponding section has entries. */
class DownloadsSectionAdapter(@StringRes private val title: Int) :
    RecyclerView.Adapter<DownloadsSectionAdapter.Holder>() {
    private var visible = false

    fun setVisible(show: Boolean) {
        if (visible == show) return
        visible = show
        notifyDataSetChanged()
    }

    class Holder(val label: TextView) : RecyclerView.ViewHolder(label)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val density = parent.resources.displayMetrics.density
        return Holder(TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding((18 * density).toInt(), (16 * density).toInt(), (18 * density).toInt(), (4 * density).toInt())
            setTextColor(MaterialColors.getColor(this, R.attr.textColor))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            textSize = 15f
            setText(title)
        })
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = Unit
    override fun getItemCount(): Int = if (visible) 1 else 0
}
