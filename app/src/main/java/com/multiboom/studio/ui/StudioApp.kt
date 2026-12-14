package com.multiboom.studio.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.multiboom.studio.ui.screens.*
import com.multiboom.studio.ui.theme.BoomGradient
import com.multiboom.studio.ui.theme.MultiBoomTheme
import kotlinx.coroutines.launch

class Nav(val controller: NavHostController, val openDrawer: () -> Unit) {
    fun go(route: String) = controller.navigate(route)
    fun back() { controller.popBackStack() }
}

val LocalNav = compositionLocalOf<Nav> { error("no nav") }
val LocalSnack = compositionLocalOf<SnackbarHostState> { error("no snack") }

private data class DrawerEntry(val route: String, val title: String, val icon: ImageVector)

private val drawerEntries = listOf(
    DrawerEntry("series", "Мои мультсериалы", Icons.Default.Tv),
    DrawerEntry("characters", "Библиотека персонажей", Icons.Default.Face),
    DrawerEntry("locations", "Библиотека локаций", Icons.Default.Landscape),
    DrawerEntry("templates", "Шаблоны мультфильмов", Icons.Default.Dashboard),
    DrawerEntry("calendar", "Календарь выпусков", Icons.Default.CalendarMonth),
    DrawerEntry("videos", "Готовые видео", Icons.Default.Movie),
    DrawerEntry("jobs", "Журнал генераций", Icons.AutoMirrored.Filled.ListAlt),
    DrawerEntry("costs", "Расходы на API", Icons.Default.Payments),
    DrawerEntry("providers", "ИИ-сервисы", Icons.Default.AutoAwesome),
    DrawerEntry("settings", "Настройки и резервные копии", Icons.Default.Settings),
    DrawerEntry("status", "Что реально работает", Icons.Default.Verified),
)

@Composable
fun StudioApp(vm: StudioViewModel) {
    MultiBoomTheme(dark = vm.darkTheme) {
        val controller = rememberNavController()
        val drawer = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        val snack = remember { SnackbarHostState() }
        val nav = remember(controller) { Nav(controller) { scope.launch { drawer.open() } } }
        val backStack by controller.currentBackStackEntryAsState()
        val current = backStack?.destination?.route

        LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

        CompositionLocalProvider(LocalNav provides nav, LocalSnack provides snack) {
            ModalNavigationDrawer(
                drawerState = drawer,
                drawerContent = {
                    ModalDrawerSheet {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Box(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(20.dp)).background(BoomGradient).padding(20.dp)) {
                                Column {
                                    Text("MULTI BOOM", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                                    Text("AI Studio · мультстудия в телефоне", color = Color.White.copy(alpha = 0.9f))
                                }
                            }
                            drawerEntries.forEach { e ->
                                NavigationDrawerItem(
                                    icon = { Icon(e.icon, null) },
                                    label = { Text(e.title) },
                                    selected = current == e.route,
                                    onClick = {
                                        scope.launch { drawer.close() }
                                        controller.navigate(e.route) { popUpTo("series"); launchSingleTop = true }
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                },
            ) {
                NavHost(
                    controller, startDestination = "series",
                    enterTransition = { slideInHorizontally { it / 4 } + fadeIn() },
                    exitTransition = { fadeOut() },
                    popEnterTransition = { fadeIn() },
                    popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() },
                ) {
                    composable("series") { SeriesListScreen(vm) }
                    composable("seriesEdit/{id}", listOf(navArgument("id") { type = NavType.LongType })) { SeriesEditScreen(vm, it.arguments!!.getLong("id")) }
                    composable("seriesDetail/{id}", listOf(navArgument("id") { type = NavType.LongType })) { SeriesDetailScreen(vm, it.arguments!!.getLong("id")) }
                    composable("character/{seriesId}/{id}", listOf(navArgument("seriesId") { type = NavType.LongType }, navArgument("id") { type = NavType.LongType })) {
                        CharacterEditScreen(vm, it.arguments!!.getLong("seriesId"), it.arguments!!.getLong("id"))
                    }
                    composable("location/{seriesId}/{id}", listOf(navArgument("seriesId") { type = NavType.LongType }, navArgument("id") { type = NavType.LongType })) {
                        LocationEditScreen(vm, it.arguments!!.getLong("seriesId"), it.arguments!!.getLong("id"))
                    }
                    composable("episode/{id}", listOf(navArgument("id") { type = NavType.LongType })) { EpisodeScreen(vm, it.arguments!!.getLong("id")) }
                    composable("scene/{id}", listOf(navArgument("id") { type = NavType.LongType })) { SceneEditScreen(vm, it.arguments!!.getLong("id")) }
                    composable("youtube/{id}", listOf(navArgument("id") { type = NavType.LongType })) { YouTubeScreen(vm, it.arguments!!.getLong("id")) }
                    composable("characters") { CharacterLibraryScreen(vm) }
                    composable("locations") { LocationLibraryScreen(vm) }
                    composable("templates") { TemplatesScreen(vm) }
                    composable("calendar") { CalendarScreen(vm) }
                    composable("videos") { VideosScreen(vm) }
                    composable("jobs") { JobsScreen(vm) }
                    composable("costs") { CostsScreen(vm) }
                    composable("providers") { ProvidersScreen(vm) }
                    composable("settings") { SettingsScreen(vm) }
                    composable("status") { StatusScreen(vm) }
                }
            }
        }
    }
}

/** Общий каркас экрана: ☰ на корневых экранах, ← на вложенных. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    vm: StudioViewModel,
    root: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val nav = LocalNav.current
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(title, fontWeight = FontWeight.Bold, maxLines = 1) },
                    navigationIcon = {
                        if (root) IconButton(onClick = nav.openDrawer) { Icon(Icons.Default.Menu, "Меню") }
                        else IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                    },
                    actions = actions,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
                vm.busy?.let { label ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    }
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
                }
            }
        },
        floatingActionButton = fab,
        snackbarHost = { SnackbarHost(LocalSnack.current) },
        containerColor = MaterialTheme.colorScheme.background,
        content = content,
    )
}
