package com.lagradost.cloudstream3.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.integerArrayResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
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
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen.launchSafe
import com.lagradost.cloudstream3.ui.settings.SettingsProvidersScreen.toStringRes
import com.lagradost.cloudstream3.utils.BatteryOptimizationChecker.isAppRestricted
import com.lagradost.cloudstream3.utils.BatteryOptimizationChecker.showRequestIgnoreBatteryOptDialog
import com.lagradost.cloudstream3.utils.SubtitleHelper.fromTagToLanguageName
import com.lagradost.cloudstream3.utils.SubtitleHelper.getNameNextToFlagEmoji
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.compose.ActionDialog
import com.lagradost.cloudstream4.compose.BlackTextField
import com.lagradost.cloudstream4.compose.LocalPhoneRoundedDesign
import com.lagradost.cloudstream4.compose.LocalPhoneCardStrokeColor
import com.lagradost.cloudstream4.compose.LocalSettingsDialogSurface
import com.lagradost.cloudstream4.compose.LocalSettingsDialogWindow
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.phoneCardBorder
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.isLayout
import com.lagradost.cloudstream4.rememberAppSettings
import com.lagradost.cloudstream4.theme.CloudStreamPreviewTheme
import com.lagradost.safefile.SafeFile
import com.mihon.presentation.settings.Preference
import com.mihon.presentation.settings.SearchableSettings
import com.mihon.presentation.settings.collectAsState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentMap
import okhttp3.HttpUrl.Companion.toHttpUrl

object SettingsGeneralScreen : SearchableSettings {
    @Composable
    override fun getTitleRes(): String = stringResource(R.string.category_general)

    @Composable
    override fun getPreferences(): List<Preference> {
        val settings = rememberAppSettings()

        val context = LocalContext.current
        val downloadPathVisual by settings.general.downloadPathVisual.collectAsState()
        var isBatteryShown by remember { mutableStateOf(false) }
        var showCustomDnsDialog by remember { mutableStateOf(false) }
        var customDnsUrl by remember {
            mutableStateOf(androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getString("custom_dns_over_https_url", "") ?: "")
        }
        var customDnsError by remember { mutableStateOf(false) }

        fun applyDnsSelection(value: Int) {
            settings.general.dns.set(value)
            CloudStreamApp.context?.let { ctx ->
                app.initClient(ctx, ignoreSSL = false)
                @OptIn(UnsafeSSL::class)
                insecureApp.initClient(ctx, ignoreSSL = true)
            }
        }

        if (showCustomDnsDialog) {
            AlertDialog(
                shape = if (LocalPhoneRoundedDesign.current) RoundedCornerShape(30.dp) else AlertDialogDefaults.shape,
                containerColor = if (LocalPhoneRoundedDesign.current) {
                    LocalSettingsDialogSurface.current ?: MaterialTheme.colorScheme.background
                } else MaterialTheme.colorScheme.background,
                modifier = phoneCardBorder(),
                onDismissRequest = { showCustomDnsDialog = false },
                title = { Text(stringResource(R.string.dns_custom_url_title)) },
                text = {
                    androidx.compose.foundation.layout.Column {
                        Text(stringResource(R.string.dns_custom_url_help))
                        BlackTextField(
                            value = customDnsUrl,
                            onValueChange = { customDnsUrl = it; customDnsError = false },
                            placeHolder = stringResource(R.string.dns_custom_url_hint),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            singleLine = true,
                        )
                        if (customDnsError) Text(
                            stringResource(R.string.dns_custom_url_invalid),
                            color = androidx.compose.material3.MaterialTheme.colorScheme.error
                        )
                    }
                },
                confirmButton = {
                    if (LocalSettingsDialogSurface.current != null) LocalSettingsDialogWindow.current()
                    WhiteButton(text = stringResource(R.string.ok), onClick = {
                        val parsed = runCatching { customDnsUrl.trim().toHttpUrl() }.getOrNull()
                        if (parsed == null || parsed.scheme != "https") {
                            customDnsError = true
                        } else {
                            customDnsUrl = parsed.toString()
                            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                                .edit().putString("custom_dns_over_https_url", customDnsUrl).apply()
                            applyDnsSelection(9)
                            showCustomDnsDialog = false
                        }
                    })
                },
                dismissButton = {
                    val dismissAction = { showCustomDnsDialog = false }
                    if (LocalPhoneRoundedDesign.current && LocalSettingsDialogSurface.current != null) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = dismissAction,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, LocalPhoneCardStrokeColor.current ?: MaterialTheme.colorScheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                        ) { Text(stringResource(R.string.cancel)) }
                    } else {
                        TextButton(onClick = dismissAction) { Text(stringResource(R.string.cancel)) }
                    }
                }
            )
        }

        val selectFileSelector = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree()
        ) { uri ->
            // It lies, it can be null if file manager quits.
            if (uri == null) return@rememberLauncherForActivityResult
            val appContext = CloudStreamApp.context ?: return@rememberLauncherForActivityResult

            try {
                val appSettings = AppSettings(appContext)
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.takePersistableUriPermission(uri, flags)

                val filePath = SafeFile.fromUri(appContext, uri)?.filePath()
                val visual = filePath ?: uri.toString()
                appSettings.general.downloadPath.set(uri.toString())
                appSettings.general.downloadPathVisual.set(visual)
            } catch (t: Throwable) {
                logError(t)
            }
        }

        if (isBatteryShown) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.lagradost.cloudstream4.compose.LocalSettingsDialogSurface provides androidx.compose.material3.MaterialTheme.colorScheme.background
            ) {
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
                    context.showRequestIgnoreBatteryOptDialog()
                }
            )
            }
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
                            // Old selection system can lie, the visual path is cosmetic only.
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
                            if (newValue == 9) {
                                showCustomDnsDialog = true
                                return@ListPreference false
                            }
                            applyDnsSelection(newValue)
                            return@ListPreference true
                        },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        title = stringResource(R.string.jsdelivr_proxy),
                        subtitle = stringResource(R.string.jsdelivr_proxy_summary),
                        icon = painterResource(R.drawable.wifi_proxy_24px),
                        preference = settings.general.jsdelivrProxy,
                        onValueChanged = { enabled ->
                            // Keep legacy DataStore readers in sync with the switch.
                            CloudStreamApp.setKey(context.getString(R.string.jsdelivr_proxy_key), enabled)
                            true
                        }
                    )
                )
            ),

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
