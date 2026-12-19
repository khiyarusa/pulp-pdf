package dev.pumpkinlabs.pulp

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.backup.BackupScheduler
import dev.pumpkinlabs.pulp.core.data.data.DocumentImportException
import dev.pumpkinlabs.pulp.core.ui.components.PasswordDialog
import dev.pumpkinlabs.pulp.core.ui.components.pulpClickable
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTheme
import dev.pumpkinlabs.pulp.feature.library.LibraryScreen
import dev.pumpkinlabs.pulp.feature.library.LibraryTab
import dev.pumpkinlabs.pulp.feature.library.LibraryViewModel
import dev.pumpkinlabs.pulp.feature.reader.ReaderScreen
import dev.pumpkinlabs.pulp.feature.studio.backup.BackupScreen
import dev.pumpkinlabs.pulp.feature.studio.forms.FormsScreen
import dev.pumpkinlabs.pulp.feature.studio.ocr.OcrScreen
import dev.pumpkinlabs.pulp.feature.studio.pages.PageStudioScreen
import dev.pumpkinlabs.pulp.feature.studio.redact.RedactionScreen
import dev.pumpkinlabs.pulp.feature.studio.settings.SettingsScreen
import dev.pumpkinlabs.pulp.feature.studio.study.StudyDashboardScreen
import dev.pumpkinlabs.pulp.feature.studio.tools.ConvertScreen
import dev.pumpkinlabs.pulp.feature.studio.tools.DocumentPickerScreen
import dev.pumpkinlabs.pulp.feature.studio.tools.ImagesToPdfScreen
import dev.pumpkinlabs.pulp.feature.studio.tools.MetadataSecurityScreen
import dev.pumpkinlabs.pulp.feature.studio.tools.PULP_TOOLS
import dev.pumpkinlabs.pulp.feature.studio.tools.ToolsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class PulpApplication : android.app.Application() {
    private val appScope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val graph = PulpGraph.get(this)
        appScope.launch {
            runCatching {
                val prefs = graph.settings.current()
                BackupScheduler.apply(this@PulpApplication, prefs.backupFrequency)
                graph.annotationStore.cleanupOrphans()
            }
        }
    }
}

class MainActivity : AppCompatActivity() {
    val pendingShareUri = MutableStateFlow<Uri?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleSupport.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent { PulpRoot(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri = extractPdfUri(intent) ?: return
        pendingShareUri.value = uri
    }

    fun consumeShareUri(uri: Uri) {
        if (pendingShareUri.value == uri) pendingShareUri.value = null
    }

    private fun extractPdfUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                val direct = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                direct ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            }
            else -> null
        }
    }
}

object LocaleSupport {
    private const val PREFS = "pulp_locale"
    private const val KEY = "language"

    fun savedTag(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "system") ?: "system"

    fun saveTag(context: Context, tag: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
    }

    fun wrap(base: Context): Context {
        val tag = savedTag(base)
        val locales = base.resources.configuration.locales
        val baseLocale = if (locales.size() > 0) locales[0] ?: java.util.Locale.getDefault() else java.util.Locale.getDefault()
        if (tag == "system" || tag.isBlank()) {
            // Reset any locale previously forced by a prior in-process language selection;
            // otherwise returning to "System" would keep the old locale until process restart.
            runCatching { java.util.Locale.setDefault(baseLocale) }
            return base
        }
        val locale = java.util.Locale.forLanguageTag(tag)
            .takeIf { it.language.isNotEmpty() } ?: baseLocale
        runCatching { java.util.Locale.setDefault(locale) }
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}

private data class SharePasswordRequest(val uri: Uri, val wrong: Boolean)

private data class TopLevelItem(val route: String, val labelKey: String, val icon: ImageVector)

@Composable
private fun PulpRoot(activity: MainActivity) {
    val context = LocalContext.current
    val graph = remember { PulpGraph.get(context) }
    var loadedPreferences by remember { mutableStateOf<AppPreferences?>(null) }
    LaunchedEffect(graph) {
        graph.settings.preferences.collect { prefs -> loadedPreferences = prefs }
    }
    val preferences = loadedPreferences ?: AppPreferences()
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val darkTheme = when (preferences.themeMode) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    val appLanguage = remember(preferences.languageTag) {
        when (preferences.languageTag) {
            "fa" -> "fa"
            "en" -> "en"
            else -> if (java.util.Locale.getDefault().language == "fa") "fa" else "en"
        }
    }
    val strings = remember(appLanguage) { PulpStrings(appLanguage) }

    LaunchedEffect(loadedPreferences?.languageTag) {
        val tag = loadedPreferences?.languageTag ?: return@LaunchedEffect
        if (LocaleSupport.savedTag(context) != tag) {
            LocaleSupport.saveTag(context, tag)
            activity.recreate()
        }
    }

    PulpTheme(
        darkTheme = darkTheme,
        accentTheme = preferences.accentTheme,
        dynamicColor = preferences.dynamicColor,
        amoledDark = preferences.amoledDark,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalPulpStrings provides strings,
            LocalLayoutDirection provides if (strings.isRtl()) LayoutDirection.Rtl else LayoutDirection.Ltr,
        ) {
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                PulpNavigation(activity, graph)
            }
        }
    }
}

@Composable
private fun PulpNavigation(activity: MainActivity, graph: PulpGraph) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val topItems = listOf(
        TopLevelItem("library", "Library", Icons.Outlined.LibraryBooks),
        TopLevelItem("recent", "Recent", Icons.Outlined.History),
        TopLevelItem("collections", "Collections", Icons.Outlined.Folder),
        TopLevelItem("tools", "Tools", Icons.Outlined.Build),
        TopLevelItem("settings", "Settings", Icons.Outlined.Settings),
    )
    val topLevel = topItems.any { it.route == currentRoute }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (topLevel) {
                PulpFloatingNavBar(
                    items = topItems,
                    currentRoute = currentRoute,
                    onNavigate = { route ->
                        navController.navigate(route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            // One shared ViewModel across Library/Recent/Collections so imports, selection state,
            // password prompts and navigation events survive tab switches.
            val libraryVm: LibraryViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
            NavHost(
                navController = navController,
                startDestination = "library",
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(tween(220)) + scaleIn(tween(240), initialScale = 0.992f) },
                exitTransition = { fadeOut(tween(140)) },
                popEnterTransition = { fadeIn(tween(180)) },
                popExitTransition = { fadeOut(tween(140)) + scaleOut(tween(180), targetScale = 0.992f) },
            ) {
                composable("library") {
                    LibraryScreen(tab = LibraryTab.ALL, viewModel = libraryVm, onOpenDocument = { navController.navigate("reader/$it") })
                }
                composable("recent") {
                    LibraryScreen(tab = LibraryTab.RECENT, viewModel = libraryVm, onOpenDocument = { navController.navigate("reader/$it") })
                }
                composable("collections") {
                    LibraryScreen(tab = LibraryTab.COLLECTIONS, viewModel = libraryVm, onOpenDocument = { navController.navigate("reader/$it") })
                }
                composable("tools") {
                    ToolsScreen(onOpenTool = { tool ->
                        if (tool.needsDocument) {
                            navController.navigate("picker/${tool.id}")
                        } else {
                            when (tool.id) {
                                "study" -> navController.navigate("study")
                                "backup" -> navController.navigate("backup")
                                "images-to-pdf" -> navController.navigate("images-to-pdf")
                            }
                        }
                    })
                }
                composable("settings") {
                    SettingsScreen(
                        onOpenBackup = { navController.navigate("backup") },
                        onLanguageChange = { tag ->
                            LocaleSupport.saveTag(activity, tag)
                            activity.recreate()
                        },
                    )
                }
                composable(
                    route = "reader/{docId}?page={page}",
                    arguments = listOf(
                        navArgument("docId") { type = NavType.StringType },
                        navArgument("page") {
                            type = NavType.IntType
                            defaultValue = -1
                        },
                    ),
                ) { entry ->
                    val docId = entry.arguments?.getString("docId").orEmpty()
                    val page = entry.arguments?.getInt("page") ?: -1
                    ReaderScreen(
                        documentId = docId,
                        onBack = { navController.popBackStack() },
                        onOpenStudio = { navController.navigate("studio/$it") },
                        initialPage = page.takeIf { it >= 0 },
                    )
                }
                composable("study") {
                    StudyDashboardScreen(
                        onBack = { navController.popBackStack() },
                        onOpenDocument = { docId, page ->
                            graph.documents.prefetchSession(docId)
                            val target = if (page != null) "reader/$docId?page=${page.coerceAtLeast(0)}" else "reader/$docId"
                            navController.navigate(target)
                        },
                    )
                }
                composable("backup") { BackupScreen(onBack = { navController.popBackStack() }) }
                composable("images-to-pdf") { ImagesToPdfScreen(onBack = { navController.popBackStack() }) }
                composable(
                    route = "picker/{toolId}",
                    arguments = listOf(navArgument("toolId") { type = NavType.StringType }),
                ) { entry ->
                    val toolId = entry.arguments?.getString("toolId").orEmpty()
                    val tool = PULP_TOOLS.firstOrNull { it.id == toolId }
                    val title = tool?.title ?: "Choose a document"
                    DocumentPickerScreen(
                        title = title,
                        subtitle = "Choose a document",
                        onBack = { navController.popBackStack() },
                        onPick = { docId ->
                            val route = when (toolId) {
                                "pages" -> "studio/$docId"
                                "ocr" -> "ocr/$docId"
                                "forms" -> "forms/$docId"
                                "redact" -> "redact/$docId"
                                "convert" -> "convert/$docId"
                                "metadata" -> "metadata/$docId"
                                else -> return@DocumentPickerScreen
                            }
                            navController.navigate(route)
                        },
                    )
                }
                composable("studio/{docId}", arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
                    PageStudioScreen(entry.arguments?.getString("docId").orEmpty(), onBack = { navController.popBackStack() })
                }
                composable("ocr/{docId}", arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
                    OcrScreen(entry.arguments?.getString("docId").orEmpty(), onBack = { navController.popBackStack() })
                }
                composable("forms/{docId}", arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
                    FormsScreen(entry.arguments?.getString("docId").orEmpty(), onBack = { navController.popBackStack() })
                }
                composable("redact/{docId}", arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
                    RedactionScreen(entry.arguments?.getString("docId").orEmpty(), onBack = { navController.popBackStack() })
                }
                composable("convert/{docId}", arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
                    ConvertScreen(entry.arguments?.getString("docId").orEmpty(), onBack = { navController.popBackStack() })
                }
                composable("metadata/{docId}", arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
                    MetadataSecurityScreen(entry.arguments?.getString("docId").orEmpty(), onBack = { navController.popBackStack() })
                }
            }
            ShareImportHost(activity, graph, navController)
        }
    }
}

/**
 * Modern floating bottom navigation: a compact rounded surface that floats above content with an
 * animated accent pill, color cross-fade and subtle icon scale. Keeps full 52dp touch targets.
 */
@Composable
private fun PulpFloatingNavBar(
    items: List<TopLevelItem>,
    currentRoute: String?,
    onNavigate: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            tonalElevation = 2.dp,
            shadowElevation = 10.dp,
            modifier = Modifier.fillMaxWidth().border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(26.dp),
            ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val selected = currentRoute == item.route
                    val container by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        animationSpec = androidx.compose.animation.core.tween(220),
                        label = "navPill",
                    )
                    val foreground by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = androidx.compose.animation.core.tween(220),
                        label = "navFg",
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.08f else 0.94f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 600f),
                        label = "navIcon",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(container)
                            .pulpClickable(role = Role.Tab, onClick = { if (!selected) onNavigate(item.route) })
                            .padding(horizontal = 2.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            item.icon,
                            contentDescription = str(item.labelKey),
                            tint = foreground,
                            modifier = Modifier.size(21.dp).graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                        )
                        Text(
                            str(item.labelKey),
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareImportHost(activity: MainActivity, graph: PulpGraph, navController: NavHostController) {
    val pending by activity.pendingShareUri.collectAsStateWithLifecycle()
    var passwordRequest by remember { mutableStateOf<SharePasswordRequest?>(null) }
    var handledUri by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()

    fun importShared(uri: Uri, password: String?) {
        scope.launch {
            try {
                val doc = graph.documents.importFromUri(uri, DocumentMode.MANAGED, password, null)
                passwordRequest = null
                activity.consumeShareUri(uri)
                navController.navigate("reader/${doc.id}")
            } catch (e: DocumentImportException) {
                val kind = e.openErrorKind
                if (kind == OpenErrorKind.PASSWORD_REQUIRED || kind == OpenErrorKind.INVALID_PASSWORD) {
                    passwordRequest = SharePasswordRequest(uri, wrong = kind == OpenErrorKind.INVALID_PASSWORD)
                } else {
                    Toast.makeText(activity, e.message ?: "Import failed", Toast.LENGTH_LONG).show()
                    activity.consumeShareUri(uri)
                    handledUri = null
                }
            } catch (e: Exception) {
                Toast.makeText(activity, e.message ?: "Import failed", Toast.LENGTH_LONG).show()
                activity.consumeShareUri(uri)
                handledUri = null
            }
        }
    }

    LaunchedEffect(pending) {
        val uri = pending
        if (uri == null) {
            handledUri = null
        } else if (uri != handledUri) {
            handledUri = uri
            importShared(uri, null)
        }
    }

    passwordRequest?.let { req ->
        PasswordDialog(
            title = str("This PDF is password protected"),
            message = if (req.wrong) str("The password is incorrect") else str("Enter password"),
            onUnlock = { pwd -> importShared(req.uri, pwd) },
            onDismiss = {
                activity.consumeShareUri(req.uri)
                handledUri = null
                passwordRequest = null
            },
        )
    }
}
