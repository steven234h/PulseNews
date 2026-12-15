package com.pulse.news.ui

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.pulse.news.di.AppContainer
import com.pulse.news.ui.components.ZoomableImageDialog
import com.pulse.news.ui.detail.ArticleDetailScreen
import com.pulse.news.ui.detail.DetailViewModel
import com.pulse.news.ui.favorites.FavoritesScreen
import com.pulse.news.ui.favorites.FavoritesViewModel
import com.pulse.news.ui.home.HomeScreen
import com.pulse.news.ui.home.HomeViewModel
import com.pulse.news.ui.search.SearchScreen
import com.pulse.news.ui.search.SearchViewModel
import com.pulse.news.ui.theme.PulseRed
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object SearchRoute

@Serializable
data object FavoritesRoute

@Serializable
data class DetailRoute(val articleId: String)

private data class TopDestination(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
fun PulseAppRoot(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory(container))
    val searchViewModel: SearchViewModel = viewModel(factory = SearchViewModel.Factory(container))
    val favoritesViewModel: FavoritesViewModel = viewModel(factory = FavoritesViewModel.Factory(container))

    val favoriteIds by container.favoriteNewsStore.observeFavoriteIds()
        .collectAsStateWithLifecycle(initialValue = emptySet())

    // ON_RESUME foreground compensation check (09:00 / 12:00 / 19:00 slots)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                homeViewModel.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var previewImages by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }

    val topDestinations = remember {
        listOf(
            TopDestination(HomeRoute, "热点首页", Icons.Filled.Home, Icons.Outlined.Home),
            TopDestination(SearchRoute, "全网搜索", Icons.Filled.Search, Icons.Outlined.Search),
            TopDestination(FavoritesRoute, "我的收藏", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder)
        )
    }

    val isTopLevel = currentDestination?.let { dest ->
        dest.hasRoute<HomeRoute>() || dest.hasRoute<SearchRoute>() || dest.hasRoute<FavoritesRoute>()
    } ?: true

    Scaffold(
        bottomBar = {
            if (isTopLevel) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    topDestinations.forEach { item ->
                        val selected = when (item.route) {
                            is HomeRoute -> currentDestination?.hasRoute<HomeRoute>() == true
                            is SearchRoute -> currentDestination?.hasRoute<SearchRoute>() == true
                            is FavoritesRoute -> currentDestination?.hasRoute<FavoritesRoute>() == true
                            else -> false
                        }
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.15f else 1.0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "nav_scale"
                        )
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (selected && item.route is HomeRoute) {
                                    homeViewModel.refreshManually()
                                } else {
                                    navController.navigate(item.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                val iconModifier = Modifier.graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                                if (item.route is FavoritesRoute && favoriteIds.isNotEmpty()) {
                                    BadgedBox(
                                        badge = {
                                            Badge(containerColor = PulseRed) {
                                                Text(favoriteIds.size.toString())
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label,
                                            modifier = iconModifier
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                        modifier = iconModifier
                                    )
                                }
                            },
                            label = { Text(item.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = PulseRed,
                                selectedTextColor = PulseRed,
                                indicatorColor = PulseRed.copy(alpha = 0.12f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        SharedTransitionLayout(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (isTopLevel) innerPadding.calculateBottomPadding() else 0.dp)
        ) {
            NavHost(
                navController = navController,
                startDestination = HomeRoute
            ) {
                composable<HomeRoute> {
                    val state by homeViewModel.uiState.collectAsStateWithLifecycle()
                    HomeScreen(
                        uiState = state,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        mediaOkHttpClient = container.mediaOkHttpClient,
                        onRefresh = homeViewModel::refreshManually,
                        onLoadMore = homeViewModel::loadMore,
                        onSelectDomain = homeViewModel::selectDomain,
                        onArticleClick = { article ->
                            container.indexArticles(listOf(article))
                            navController.navigate(DetailRoute(article.id))
                        },
                        onToggleFavorite = homeViewModel::toggleFavorite,
                        onNavigateToSearch = {
                            navController.navigate(SearchRoute) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onDismissBanner = homeViewModel::dismissBanner,
                        onSaveApiKeys = homeViewModel::saveOptionalApiKeys,
                        onImagePreview = { urls, idx -> previewImages = urls to idx }
                    )
                }

                composable<SearchRoute> {
                    val state by searchViewModel.uiState.collectAsStateWithLifecycle()
                    SearchScreen(
                        uiState = state,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        mediaOkHttpClient = container.mediaOkHttpClient,
                        onQueryChanged = searchViewModel::onQueryChanged,
                        onSubmitSearch = searchViewModel::submitSearch,
                        onSelectDomain = searchViewModel::selectDomain,
                        onArticleClick = { article ->
                            container.indexArticles(listOf(article))
                            navController.navigate(DetailRoute(article.id))
                        },
                        onToggleFavorite = searchViewModel::toggleFavorite,
                        onClearHistory = searchViewModel::clearHistory,
                        onImagePreview = { urls, idx -> previewImages = urls to idx }
                    )
                }

                composable<FavoritesRoute> {
                    val state by favoritesViewModel.uiState.collectAsStateWithLifecycle()
                    FavoritesScreen(
                        uiState = state,
                        undoEvents = favoritesViewModel.undoEvents,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        mediaOkHttpClient = container.mediaOkHttpClient,
                        onSelectDomain = favoritesViewModel::selectDomain,
                        onArticleClick = { article ->
                            container.indexArticles(listOf(article))
                            navController.navigate(DetailRoute(article.id))
                        },
                        onRemoveFavorite = favoritesViewModel::removeFavoriteWithUndo,
                        onRestoreFavorite = favoritesViewModel::restoreFavorite,
                        onImagePreview = { urls, idx -> previewImages = urls to idx }
                    )
                }

                composable<DetailRoute> { entry ->
                    val route: DetailRoute = entry.toRoute()
                    val detailViewModel: DetailViewModel = viewModel(
                        key = "detail_${route.articleId}",
                        factory = DetailViewModel.Factory(route.articleId, container)
                    )
                    val state by detailViewModel.uiState.collectAsStateWithLifecycle()
                    ArticleDetailScreen(
                        uiState = state,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        mediaOkHttpClient = container.mediaOkHttpClient,
                        newsTranslator = container.newsTranslator,
                        onBack = { navController.popBackStack() },
                        onToggleFavorite = detailViewModel::toggleFavorite,
                        onImagePreview = { urls, idx -> previewImages = urls to idx }
                    )
                }
            }
        }
    }

    previewImages?.let { (urls, idx) ->
        ZoomableImageDialog(
            imageUrls = urls,
            initialIndex = idx,
            onDismiss = { previewImages = null }
        )
    }
}
