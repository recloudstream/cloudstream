package com.lagradost.cloudstream3.ui.setup

import android.view.View
import android.widget.AbsListView
import android.widget.ArrayAdapter
import androidx.core.content.edit
import androidx.core.util.forEach
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.AllLanguagesName
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.databinding.FragmentSetupProviderLanguagesBinding
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.BaseFragment
import com.lagradost.cloudstream3.utils.AppContextUtils.getApiProviderLangSettings
import com.lagradost.cloudstream3.utils.SubtitleHelper.getNameNextToFlagEmoji
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding

class SetupFragmentProviderLanguage : BaseFragment<FragmentSetupProviderLanguagesBinding>(
    BaseFragment.BindingCreator.Inflate(FragmentSetupProviderLanguagesBinding::inflate)
) {

    override fun fixLayout(view: View) {
        fixSystemBarsPadding(view)
    }

    override fun onBindingCreated(binding: FragmentSetupProviderLanguagesBinding) {
        styleSetupButtonPair(binding.prevBtt, binding.nextBtt)
        safe {
            val ctx = context ?: return@safe

            val settingsManager = PreferenceManager.getDefaultSharedPreferences(ctx)

            val arrayAdapter =
                ArrayAdapter<String>(ctx, setupChoiceLayout(multiple = true))

            val currentLangTags = ctx.getApiProviderLangSettings()

            val languagesTagName = APIHolder.apis.withLock {
                listOf(Pair(AllLanguagesName, getString(R.string.all_languages_preference))) +
                APIHolder.apis.map { Pair(it.lang, getNameNextToFlagEmoji(it.lang) ?: it.lang) }
                    .toSet().sortedBy { it.second.substringAfter("\u00a0").lowercase() } // name ignoring flag emoji
            }

            val currentIndexList = currentLangTags.map { langTag ->
                languagesTagName.indexOfFirst { lang -> lang.first == langTag }
            }.filter { it > -1 }

            arrayAdapter.addAll(languagesTagName.map { it.second })
            binding.apply {
                listview1.adapter = arrayAdapter
                listview1.choiceMode = AbsListView.CHOICE_MODE_MULTIPLE
                currentIndexList.forEach {
                    listview1.setItemChecked(it, true)
                }

                listview1.setOnItemClickListener { _, _, _, _ ->
                    val selectedLanguages = mutableSetOf<String>()
                    listview1.checkedItemPositions?.forEach { key, value ->
                        if (value) selectedLanguages.add(languagesTagName[key].first)
                    }
                    settingsManager.edit {
                        putStringSet(
                            ctx.getString(R.string.provider_lang_key),
                            selectedLanguages.toSet()
                        )
                    }
                }

                nextBtt.setOnClickListener {
                    findNavController().navigate(R.id.navigation_setup_provider_languages_to_navigation_setup_media)
                }

                prevBtt.setOnClickListener {
                    findNavController().popBackStack()
                }
            }
        }
    }
}
