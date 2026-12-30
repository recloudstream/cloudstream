package com.lagradost.cloudstream3.ui.settings

import android.app.Activity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.player.PlaybackPreferences
import com.lagradost.cloudstream3.ui.player.TrackLanguageOrder
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showDialog
import com.lagradost.cloudstream3.utils.SubtitleHelper.languages

internal fun Activity.editPlaybackPreferences() {
    val account = currentAccount
    val prefs = PlaybackPreferences(account)
    val counts = listOf(0, 2, 6)
    val labels = listOf(getString(R.string.automatic), getString(R.string.stereo_channels), getString(R.string.surround_channels))
    val switches = listOf(getString(R.string.playback_option_off), getString(R.string.playback_option_on))
    val titles = buildList {
        add(getString(R.string.playback_channels))
        add(getString(R.string.remember_series_tracks))
        if (PlaybackPreferences.primaryLanguage(TrackLanguageOrder.Audio.read(account)) != null) {
            add(getString(R.string.hide_primary_subtitles))
        }
    }

    fun showOptions() {
        if (isFinishing || isDestroyed || account != currentAccount) return
        val selected = listOf(
            counts.indexOf(prefs.channels).coerceAtLeast(0),
            if (prefs.remember) 1 else 0,
            if (prefs.hideSubtitles) 1 else 0,
        )
        val choices = listOf(labels, switches, switches)
        val rows = titles.mapIndexed { i, title -> "$title · ${choices[i][selected[i]]}" }
        showDialog(rows, 0, getString(R.string.playback_options), false, {}) { i ->
            showDialog(choices[i], selected[i], titles[i], false, {}) saveOption@{ index ->
                if (account != currentAccount) return@saveOption
                when (i) {
                    0 -> prefs.channels = counts[index]
                    1 -> prefs.remember = index == 1
                    2 -> prefs.hideSubtitles = index == 1
                }
                showOptions()
            }
        }
    }
    showOptions()
}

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
        showDialog(items, 0, title, false, {}) selectTag@{ index ->
            if (account != currentAccount) return@selectTag
            when {
                index < tags.size -> {
                    val actions = listOf(
                        getString(R.string.make_first_language),
                        getString(R.string.remove_track_language)
                    )
                    showDialog(actions, 0, items[index], false, {}) changeTag@{ action ->
                        if (account != currentAccount) return@changeTag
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
                        showDialog(available.map { names.getValue(it) }, 0, title, false, {}) addTag@{ choice ->
                            if (account != currentAccount) return@addTag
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
