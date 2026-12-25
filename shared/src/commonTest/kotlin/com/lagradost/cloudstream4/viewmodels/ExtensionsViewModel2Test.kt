package com.lagradost.cloudstream4.viewmodels

import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream4.AppSettings
import com.mihon.common.preference.InMemoryPreferenceStore
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class ExtensionsViewModel2Test {

    /** Two repositories, with only English in common */
    private val pluginsInRepository = mapOf(
        "First" to listOf(
            Triple("First English", "en", TvType.Movie),
            Triple("First German", "de", TvType.Movie),
            Triple("First Series", "en", TvType.TvSeries),
        ),
        "Second" to listOf(
            Triple("Second English", "en", TvType.Movie),
            Triple("Second French", "fr", TvType.Movie),
        ),
    )

    private val manager = object : RepositoryManager {
        override fun getRepositories() =
            pluginsInRepository.keys.map { RepositoryInfo(iconUrl = null, name = it, url = it) }

        override suspend fun getPlugins(repository: RepositoryInfo, repositoryUuid: Uuid) =
            repository to pluginsInRepository.getValue(repository.name).map { (name, language, type) ->
                Plugin(
                    info = PluginInfo(
                        name = name,
                        internalName = name,
                        version = 1,
                        tvTypes = persistentListOf(type),
                        authors = persistentListOf(),
                        status = 1,
                        iconUrl = null,
                        language = language,
                        description = null,
                        repositoryUrl = null,
                    ),
                    source = PluginDownloadSource(null, name, name, repository.url, null),
                    status = PluginStatus.Idle,
                    downloadLocation = null,
                    repository = repositoryUuid,
                )
            }

        override fun getLocalPlugins(localUuid: Uuid) = emptyList<Plugin>()
        override suspend fun deletePlugin(location: String) = Unit
        override suspend fun deleteRepository(repository: RepositoryInfo) = Unit
        override suspend fun downloadPlugin(
            source: PluginDownloadSource,
            downloadProgress: (Long, Long?) -> Unit,
        ) = ""

        override suspend fun updateRepositoryInfo(repository: RepositoryInfo) = Unit
    }

    private val settings = AppSettings(InMemoryPreferenceStore())

    /** Opens the extension page and waits for the plugins */
    private suspend fun open(): ExtensionsViewModel2 {
        val viewModel = ExtensionsViewModel2(settings, manager)
        viewModel.onAction(ExtensionsAction.Init)
        viewModel.state.first { it.plugins.data.size == pluginsInRepository.values.sumOf { list -> list.size } }
        return viewModel
    }

    private fun ExtensionsViewModel2.selectRepository(name: String) {
        val uuid = state.value.repositories.data.values.first { it.info.name == name }.uuid
        onAction(ExtensionsAction.SelectRepository(uuid))
    }

    private fun ExtensionsViewModel2.shownPlugins() =
        state.value.plugins.run { sorted.map { data.getValue(it).info.name } }

    @BeforeTest
    fun setMainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun filtersAreKeptForTheNextVisit() = runTest {
        val shown = listOf("First English", "Second English", "Second French")
        val viewModel = open()
        viewModel.onAction(ExtensionsAction.FilterByTypes((TvType.entries - TvType.TvSeries).toPersistentSet()))
        viewModel.onAction(ExtensionsAction.FilterByInverseLanguages(persistentSetOf("de")))
        assertEquals(shown, viewModel.shownPlugins())

        assertEquals(shown, open().shownPlugins())
    }

    @Test
    fun languageFilterKeepsLanguagesOfOtherRepositories() = runTest {
        val viewModel = open()
        viewModel.selectRepository("First")
        viewModel.onAction(ExtensionsAction.FilterByInverseLanguages(persistentSetOf("de")))
        viewModel.selectRepository("Second")
        viewModel.onAction(ExtensionsAction.FilterByInverseLanguages(persistentSetOf("fr")))
        assertEquals(listOf("Second English"), viewModel.shownPlugins())
        viewModel.selectRepository("First")
        assertEquals(listOf("First English", "First Series"), viewModel.shownPlugins())

        // Everything on again in the second one
        viewModel.selectRepository("Second")
        viewModel.onAction(ExtensionsAction.FilterByInverseLanguages(persistentSetOf()))
        assertEquals(listOf("Second English", "Second French"), viewModel.shownPlugins())
        viewModel.selectRepository("First")
        assertEquals(listOf("First English", "First Series"), viewModel.shownPlugins())
    }
}
