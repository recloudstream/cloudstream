package com.lagradost.cloudstream4

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.metaproviders.TmdbProvider
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream4.compose.ImmutableHomePageList
import com.lagradost.cloudstream4.compose.ImmutableSearchResponse
import com.lagradost.cloudstream4.compose.Screen
import com.lagradost.cloudstream4.compose.SearchResponseAction
import com.lagradost.cloudstream4.compose.SearchResponseItem
import com.lagradost.cloudstream4.compose.calculateImageSize
import com.lagradost.cloudstream4.compose.posterWidth
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.arrow_forward
import com.lagradost.cloudstream4.viewmodels.HomeAction
import com.lagradost.cloudstream4.viewmodels.HomeState
import com.lagradost.cloudstream4.viewmodels.HomeViewModel
import com.lagradost.cloudstream4.viewmodels.ImmutableAPI
import com.lagradost.cloudstream4.viewmodels.PlatformAccountRepository
import com.lagradost.cloudstream4.viewmodels.PlatformRepository
import com.mihon.material.padding
import kotlinx.collections.immutable.PersistentMap
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import org.jetbrains.compose.resources.painterResource

object TestPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(object : TmdbProvider() {
            override var name = "TMDB"
        })
    }
}

object NoWaitHomeRepository : PlatformRepository {
    override suspend fun getApi(name: String): MainAPI? =
        getApiFromNameNull(name)

    override val reloadHomepage: Channel<Unit> = Channel(
        capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    override val continueWatching = object : PlatformAccountRepository {
        override fun set(
            account: Int,
            id: Int,
            value: ImmutableSearchResponse?
        ) {
            TODO("Not yet implemented")
        }

        override suspend fun notifyLoadAccount(account: Int) {
            TODO("Not yet implemented")
        }

        override val flow: Flow<PersistentMap<Int, PersistentMap<Int, ImmutableSearchResponse>>>
            get() = TODO("Not yet implemented")

    }
    override val bookmarks = object : PlatformAccountRepository {
        override fun set(
            account: Int,
            id: Int,
            value: ImmutableSearchResponse?
        ) {
            TODO("Not yet implemented")
        }

        override suspend fun notifyLoadAccount(account: Int) {
            TODO("Not yet implemented")
        }

        override val flow: Flow<PersistentMap<Int, PersistentMap<Int, ImmutableSearchResponse>>>
            get() = TODO("Not yet implemented")
    }

    override fun getAllApis(database: Database): List<ImmutableAPI> = emptyList()
}

object HomeScreen : Screen {
    @Composable
    override fun Content() {
        val db = rememberDatabase()
        val viewModel = viewModel<HomeViewModel> { HomeViewModel(NoWaitHomeRepository, db = db) }
        /** Testing */
        LaunchedEffect(Unit) {
            TestPlugin.load()
            viewModel.onAction(HomeAction.SelectApi("TMDB"))
        }

        val state by viewModel.state.collectAsState()
        Content(state, viewModel::onAction)
    }

    @Composable
    fun Content(state: HomeState, action: (HomeAction) -> Unit) {
        if (state.isLoading) {
            Text("Loading")
        } else if (state.error != null) {
            Text("Error: ${state.error}")
        } else {
            //Text("Loaded: ${state.rows.size}")
        }
        /*
        val searchAction = remember<(SearchResponseAction) -> Unit>(action) {
            { item ->
                action(HomeAction.ResultAction(item))
            }
        }

        val shownRow = state.rows[state.rowDialog]
        if (shownRow != null) {
            SearchResponseDialog(dialog = shownRow, action = searchAction, dismiss = {
                action(HomeAction.DismissDialog)
            })
        }*/

        LazyColumn {
            items(items = state.rows.sorted, key = { name -> name }) { name ->
                SearchRow(
                    state.rows[name] ?: throw Error("This should never happen"),
                    action = action
                )
            }
        }
    }

    @Composable
    fun SearchRow(
        row: ImmutableHomePageList,
        action: (HomeAction) -> Unit
    ) {
        val searchAction = remember<(SearchResponseAction) -> Unit>(action) {
            { item ->
                action(HomeAction.ResultAction(item))
            }
        }

        Column {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clickable(onClick = {
                    })
            ) {
                Text(
                    row.name,
                    modifier = Modifier.padding(MaterialTheme.padding.small),
                    color = MaterialTheme.colorScheme.onBackground,
                    style = MaterialTheme.typography.titleMedium
                )
                Icon(
                    modifier = Modifier.padding(MaterialTheme.padding.small),
                    painter = painterResource(Res.drawable.arrow_forward),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            val isHorizontal = row.isHorizontalImages
            val imageSize = calculateImageSize(isHorizontal)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                contentPadding = PaddingValues(horizontal = MaterialTheme.padding.small)
            ) {
                items(items = row.items, key = { item -> item.uuid }) { response ->
                    SearchResponseItem(
                        imageSize = imageSize,
                        response = response,
                        onAction = searchAction,
                        modifier = Modifier.width(posterWidth(isHorizontal)),
                        isHorizontal = row.isHorizontalImages
                    )
                }
            }
        }
    }
}