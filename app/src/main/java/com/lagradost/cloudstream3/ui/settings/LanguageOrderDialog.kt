package com.lagradost.cloudstream3.ui.settings

import android.app.Activity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.player.TrackLanguageOrder
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showDialog
import com.lagradost.cloudstream3.utils.SubtitleHelper.languages

internal fun Activity.editLanguageOrder(order: TrackLanguageOrder) {
    val account = currentAccount
    val title = getString(
        when (order) {
            TrackLanguageOrder.Audio -> R.string.audio_language_order
            TrackLanguageOrder.Subtitles -> R.string.subtitle_language_order
        }
    )
    val names = languages.filter { it.IETF_tag.isNotBlank() }
        .sortedBy { it.localizedName().lowercase() }
        .associate { it.IETF_tag to it.nameNextToFlagEmoji() }
    val tags = order.read(account).toMutableList()

    fun showOrder() {
        if (isFinishing || isDestroyed || currentAccount != account) return
        val items = tags.mapIndexed { index, tag -> "${index + 1}. ${names[tag] ?: tag}" } +
            listOf(getString(R.string.add_track_language), getString(R.string.reset_track_languages))
        showDialog(items, 0, title, false, {}) { index ->
            when {
                index < tags.size -> {
                    val actions = listOf(
                        getString(R.string.make_first_language),
                        getString(R.string.remove_track_language)
                    )
                    showDialog(actions, 0, items[index], false, {}) { action ->
                        val tag = tags.removeAt(index)
                        if (action == 0) tags.add(0, tag)
                        order.save(account, tags)
                        showOrder()
                    }
                }
                index == tags.size -> {
                    val available = names.keys.filterNot { it in tags }
                    if (available.isEmpty()) {
                        showOrder()
                    } else {
                        showDialog(available.map { names.getValue(it) }, 0, title, false, {}) { choice ->
                            tags.add(available[choice])
                            order.save(account, tags)
                            showOrder()
                        }
                    }
                }
                else -> order.save(account, emptyList())
            }
        }
    }
    showOrder()
}
