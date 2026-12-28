package com.lagradost.cloudstream4.providers

import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.ProviderType
import com.lagradost.cloudstream3.metaproviders.TmdbProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Built-in discovery provider backed by `:library`'s cross-platform [TmdbProvider].
 */
class DesktopTmdbProvider : TmdbProvider() {
    override var name: String = "TMDB Discovery"
    override var mainUrl: String = "https://www.themoviedb.org"
    override val useMetaLoadResponse: Boolean = true
    override val hasMainPage: Boolean = true
    override val providerType: ProviderType = ProviderType.MetaProvider
}

data class ProviderEntry(
    val api: MainAPI,
    val isBuiltIn: Boolean,
) {
    val name: String get() = api.name
    val badge: String
        get() = when {
            isBuiltIn -> "Built-in"
            api.usesWebView -> "WebView"
            else -> "Plugin"
        }
}

class DesktopProviderRegistry {
    val builtInTmdb = DesktopTmdbProvider()

    private val _providers = MutableStateFlow<List<ProviderEntry>>(buildList())
    val providers: StateFlow<List<ProviderEntry>> = _providers.asStateFlow()

    fun refresh() {
        _providers.update { buildList() }
    }

    fun findByName(name: String?): MainAPI? {
        if (name.isNullOrBlank()) return null
        return _providers.value.firstOrNull { it.name == name }?.api
    }

    private fun buildList(): List<ProviderEntry> {
        val result = mutableListOf(ProviderEntry(builtInTmdb, isBuiltIn = true))
        val loaded = APIHolder.allProviders.toList()
        for (provider in loaded) {
            if (provider !== builtInTmdb && result.none { it.name == provider.name }) {
                result += ProviderEntry(provider, isBuiltIn = false)
            }
        }
        return result
    }
}
