package com.lagradost.cloudstream3.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.integerArrayResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AllLanguagesName
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.CommonActivity.activity
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.UnsafeSSL
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.insecureApp
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.network.initClient
import com.lagradost.cloudstream3.network.toDohUrlOrNull
import com.lagradost.cloudstream3.network.CUSTOM_DNS
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen.launchSafe
import com.lagradost.cloudstream3.ui.settings.SettingsProvidersScreen.toStringRes
import com.lagradost.cloudstream3.utils.BatteryOptimizationChecker.isAppRestricted
import com.lagradost.cloudstream3.utils.BatteryOptimizationChecker.showRequestIgnoreBatteryOptDialog
import com.lagradost.cloudstream3.utils.SubtitleHelper.fromTagToLanguageName
import com.lagradost.cloudstream3.utils.SubtitleHelper.getNameNextToFlagEmoji
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.compose.ActionDialog
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.BlackTextField
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.isLayout
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.cancel
import com.lagradost.cloudstream4.generated.resources.ok
import com.lagradost.cloudstream4.rememberAppSettings
import com.lagradost.cloudstream4.theme.CloudStreamPreviewTheme
import com.lagradost.safefile.SafeFile
import com.mihon.presentation.settings.Preference
import com.mihon.presentation.settings.SearchableSettings
import com.mihon.presentation.settings.collectAsState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentMap

object SettingsGeneralScreen : SearchableSettings {

    private fun reinitializeClients() {
        (CloudStreamApp.context)?.let { ctx ->
            app.initClient(ctx, ignoreSSL = false)
            @OptIn(UnsafeSSL::class)
            insecureApp.initClient(ctx, ignoreSSL = true)
        }
    }

    @Composable
    private fun DnsCustomDialog(url: String, dismiss: () -> Unit, confirm: (String) -> Unit) {
        var value by remember { mutableStateOf(url) }
        val save = {
            val dohUrl = value.toDohUrlOrNull()
            if (dohUrl == null) {
                showToast(R.string.error_invalid_url)
            } else {
                confirm(dohUrl.toString())
            }
        }

        AlertDialog(
            containerColor = MaterialTheme.colorScheme.background,
            onDismissRequest = dismiss,
            title = { Text(text = stringResource(R.string.custom)) },
            text = {
                BlackTextField(
                    value = value,
                    placeHolder = stringResource(R.string.dns_custom_url_hint),
                    keyboardOptions = KeyboardOptions.Default.copy(keyboardType = KeyboardType.Uri),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    singleLine = true
                ) { newValue ->
                    value = newValue
                }
            },
            confirmButton = {
                WhiteButton(
                    text = org.jetbrains.compose.resources.stringResource(Res.string.ok),
                    onClick = save
                )
            },
            dismissButton = {
                BlackButton(
                    text = org.jetbrains.compose.resources.stringResource(Res.string.cancel),
                    onClick = dismiss
                )
            }
        )
    }

    @Composable
    override fun getTitleRes(): String = stringResource(R.string.category_general)

    @Composable
    override fun getPreferences(): List<Preference> {
        val settings = rememberAppSettings()

        // TODO Refactor entirely to use a different file path selector ect like QuickNovel
        val selectFileSelector =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                // It lies, it can be null if file manager quits.
                if (uri == null) return@rememberLauncherForActivityResult
                val context = CloudStreamApp.context ?: return@rememberLauncherForActivityResult

                try {
                    val settings = AppSettings(context)
                    // RW perms for the path
                    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION

                    context.contentResolver.takePersistableUriPermission(uri, flags)

                    val filePath = SafeFile.fromUri(context, uri)?.filePath()
                    println("Selected URI path: $uri - Full path: $filePath")

                    // store the actual URI instead of the path due to permissions.
                    // filePath should only be used for cosmetic purposes.
                    val visual = filePath ?: uri.toString()
                    settings.general.downloadPath.set(uri.toString())
                    settings.general.downloadPathVisual.set(visual)
                } catch (t: Throwable) {
                    logError(t)
                }
            }

        val bananas by settings.general.bananas.collectAsState()
        val downloadPathVisual by settings.general.downloadPathVisual.collectAsState()
        //val downloadPath by settings.general.downloadPath.collectAsState()

        val dnsCustomUrl by settings.general.dnsCustomUrl.collectAsState()
        var isDnsCustomShown by remember { mutableStateOf(false) }
        var isBatteryShown by remember { mutableStateOf(false) }
        val context = LocalContext.current

        if (isDnsCustomShown) {
            DnsCustomDialog(
                url = dnsCustomUrl,
                dismiss = { isDnsCustomShown = false },
                confirm = { newUrl ->
                    settings.general.dnsCustomUrl.set(newUrl)
                    settings.general.dns.set(CUSTOM_DNS)
                    reinitializeClients()
                    isDnsCustomShown = false
                }
            )
        }

        if (isBatteryShown) {
            ActionDialog(
                icon = painterResource(R.drawable.battery_alert_24px),
                title = stringResource(R.string.battery_dialog_title),
                text = stringResource(R.string.battery_dialog_message),
                confirmText = stringResource(R.string.ok),
                dismissText = stringResource(R.string.cancel),
                dismiss = {
                    isBatteryShown = false
                    settings.general.batterOptimization.set(false)
                },
                confirm = {
                    isBatteryShown = false
                    // The og impl never modified it to true?
                    // settings.general.batterOptimization.set(true)
                    context.showRequestIgnoreBatteryOptDialog()
                }
            )
        }

        val default = AllLanguagesName to stringResource(R.string.all_languages_preference)
        val languages = APIHolder.apis.withLock {
            APIHolder.apis.map { api -> api.lang }.distinct()
        }.sortedBy { fromTagToLanguageName(it) ?: it }

        return persistentListOf(
            Preference.PreferenceGroup(title = stringResource(R.string.extension_language), preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = settings.general.locale,
                    entries = appLanguages.associate { (name, code) -> (code to (name to code).nameNextToFlagEmoji()) },
                    title = stringResource(R.string.app_language),
                    icon = painterResource(R.drawable.language_korean_latin_24px),
                    onValueChanged = { value ->
                        settings.general.locale.set(value)
                        activity?.recreate()
                        return@ListPreference false
                    },
                    subtitleProvider = { v, e -> e[v] ?: getCurrentLocale(LocalContext.current) }
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    title = stringResource(R.string.provider_lang_settings),
                    icon = painterResource(R.drawable.plugin_lang),
                    entries = mapOf(default) + languages.associateWith { lang ->
                        (getNameNextToFlagEmoji(
                            lang
                        ) ?: lang)
                    },
                    preference = settings.provider.extensionLanguages
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    title = stringResource(R.string.preferred_media_settings),
                    icon = painterResource(R.drawable.movie_edit_24px),
                    preference = settings.provider.preferredMedia,
                    entries = TvType.entries.associate {
                        it.ordinal.toString() to stringResource(it.toStringRes())
                    }
                        // Ok this looks strange af, but we do this to avoid double movie
                        .toPersistentMap().remove(TvType.AnimeMovie.ordinal.toString()), onValueChanged = { diff ->
                        if(diff.contains(TvType.Movie.ordinal.toString())) {
                            settings.provider.preferredMedia.set(diff + TvType.AnimeMovie.ordinal.toString())
                        } else {
                            settings.provider.preferredMedia.set(diff - TvType.AnimeMovie.ordinal.toString())
                        }
                        return@MultiSelectListPreference false
                    }),
                    Preference.PreferenceItem.SwitchPreference(
                        title = stringResource(R.string.enable_nsfw_on_providers),
                        subtitle = stringResource(R.string.apply_on_restart),
                        icon = painterResource(R.drawable.outline_18_up_rating_24),
                        preference = settings.provider.enableNsfwOnProviders
                    ),
            )),

            Preference.PreferenceGroup(
                title = stringResource(R.string.title_downloads),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.TextPreference(
                        icon = painterResource(R.drawable.netflix_download),
                        subtitle = downloadPathVisual,
                        title = stringResource(R.string.download_path_pref),
                        onClick = {
                            // This is not a ListPreference because the old selection system is
                            // broken af. This needs to be refactored to QuickNovels download path
                            // system.
                            selectFileSelector.launchSafe(Uri.EMPTY)
                        },
                    ),
                    Preference.PreferenceItem.SliderPreference(
                        icon = painterResource(R.drawable.arrow_or_edge_24px),
                        preference = settings.general.parallelDownloads,
                        valueRange = 1..10,
                        title = stringResource(R.string.parallel_downloads),
                        subtitle = stringResource(R.string.download_parallel_settings_des),
                    ),
                    Preference.PreferenceItem.SliderPreference(
                        icon = painterResource(R.drawable.arrow_and_edge_24px),
                        preference = settings.general.concurrentConnections,
                        valueRange = 1..10,
                        title = stringResource(R.string.concurrent_connections),
                        subtitle = stringResource(R.string.concurrent_connections_settings_des),
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.battery_dialog_title),
                        icon = painterResource(R.drawable.battery_alert_24px),
                        enabled = isLayout(PHONE),
                        onClick = {
                            if (isAppRestricted(context)) {
                                isBatteryShown = true
                            } else {
                                showToast(R.string.app_unrestricted_toast)
                            }
                        }
                    ),
                )
            ),

            Preference.PreferenceGroup(
                title = stringResource(R.string.pref_category_bypass),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.add_site_pref),
                        subtitle = stringResource(R.string.add_site_summary),
                        icon = painterResource(R.drawable.copy_all_24px),
                        onClick = {
                            // TODO refactor into compose
                            if (SettingsGeneral.getCurrent().isEmpty()) {
                                SettingsGeneral.showAdd()
                            } else {
                                SettingsGeneral.showAddOrDelete()
                            }
                        }
                    ),
                    Preference.PreferenceItem.ListPreference(
                        title = stringResource(R.string.dns_pref),
                        subtitle = stringResource(R.string.dns_pref_summary),
                        icon = painterResource(R.drawable.dns_24px),
                        preference = settings.general.dns,
                        entries = integerArrayResource(R.array.dns_pref_values).zip(
                            stringArrayResource(R.array.dns_pref)
                        ).toMap(),
                        onValueChanged = { newValue ->
                            if (newValue == CUSTOM_DNS) {
                                isDnsCustomShown = true
                                return@ListPreference false
                            }
                            settings.general.dns.set(newValue) // Must set the value before initClient is called
                            reinitializeClients()
                            return@ListPreference true
                        },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        title = stringResource(R.string.jsdelivr_proxy),
                        subtitle = stringResource(R.string.jsdelivr_proxy_summary),
                        icon = painterResource(R.drawable.wifi_proxy_24px),
                        preference = settings.general.jsdelivrProxy
                    )
                )
            ),

            Preference.PreferenceGroup(
                title = stringResource(R.string.pref_category_links),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.github),
                        subtitle = "https://github.com/recloudstream/cloudstream",
                        icon = painterResource(R.drawable.ic_github_logo),
                        onClick = {
                            CloudStreamApp.openBrowser("https://github.com/recloudstream/cloudstream")
                        }
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.lightnovel),
                        subtitle = "https://github.com/LagradOst/QuickNovel",
                        icon = painterResource(R.drawable.quick_novel_icon),
                        onClick = {
                            CloudStreamApp.openBrowser("https://github.com/LagradOst/QuickNovel")
                        }
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.discord),
                        subtitle = "https://discord.gg/5Hus6fM",
                        icon = painterResource(R.drawable.ic_baseline_discord_24),
                        onClick = {
                            CloudStreamApp.openBrowser("https://discord.gg/5Hus6fM")
                        }
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.cs3wiki),
                        subtitle = "https://cloudstream.miraheze.org/",
                        icon = painterResource(R.drawable.description_24px),
                        onClick = {
                            CloudStreamApp.openBrowser("https://cloudstream.miraheze.org/")
                        }
                    ),
                )
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(R.string.benene),
                subtitle = if (bananas == 0) {
                    stringResource(R.string.benene_count_text_none)
                } else {
                    stringResource(R.string.benene_count_text, bananas)
                },
                onClick = {
                    settings.general.bananas.set(bananas + 1)
                },
                icon = painterResource(R.drawable.benene),
            ),
            Preference.PreferenceItem.InfoPreference(title = stringResource(R.string.legal_notice_text)),
        )
    }
}


@PreviewLightDark
@Composable
private fun SettingGeneralPreview() {
    CloudStreamPreviewTheme {
        SettingsGeneralScreen.Content()
    }
}
