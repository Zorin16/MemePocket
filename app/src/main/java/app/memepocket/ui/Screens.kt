package app.memepocket.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.memepocket.BuildConfig
import app.memepocket.R
import app.memepocket.capture.CaptureController
import app.memepocket.capture.Health
import app.memepocket.data.MemeItem
import app.memepocket.data.MemeSettings
import app.memepocket.data.SettingsStore
import app.memepocket.data.VaultStore
import app.memepocket.data.decodeSampled
import app.memepocket.net.UpdateCheck
import app.memepocket.net.UpdateInfo
import app.memepocket.net.Updater
import app.memepocket.services.BubbleService
import app.memepocket.services.CaptureTileService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Tab { POCKET, TRASH, SETTINGS }
private enum class Filter { ALL, REDDIT, FACEBOOK, FAVORITES }

@Composable
fun MemePocketApp(activity: ComponentActivity, openMemeId: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(Tab.POCKET) }
    var refresh by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(SettingsStore.load(context)) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showClearTrash by remember { mutableStateOf(false) }

    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun saveSettings(newSettings: MemeSettings) {
        settings = newSettings
        SettingsStore.save(context, newSettings)
    }

    fun checkUpdates(manual: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        if (manual) updateMessage = "Checking GitHub Releases…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { Updater.check(context) }
            checkingUpdate = false
            when (result) {
                is UpdateCheck.Available -> {
                    updateInfo = result.info
                    updateMessage = "MemePocket ${result.info.version} is available"
                }
                is UpdateCheck.UpToDate -> {
                    if (manual) updateMessage = "You're on the latest version (${BuildConfig.VERSION_NAME})"
                }
                is UpdateCheck.Failed -> {
                    if (manual) updateMessage = result.message
                }
            }
        }
    }

    // Refresh vault + health whenever the user comes back to the app.
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh++
                val loaded = SettingsStore.load(context)
                settings = loaded
                // If the user just granted overlay permission in system
                // settings, bring the bubble up without a relaunch.
                if (loaded.bubbleEnabled && !BubbleService.isBubbleShown &&
                    AndroidSettings.canDrawOverlays(context)
                ) {
                    BubbleService.start(context)
                    // Re-read health once the service has had a moment to
                    // come up, so "Bubble service" doesn't stay stale-off.
                    Handler(Looper.getMainLooper()).postDelayed({ refresh++ }, 800)
                }
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        VaultStore.purgeExpiredTrash(context, settings.trashAutoClearDays)
        if (settings.bubbleEnabled && Health.status(context).overlayGranted &&
            !BubbleService.isBubbleShown
        ) {
            BubbleService.start(context)
            Handler(Looper.getMainLooper()).postDelayed({ refresh++ }, 800)
        }
        if (Updater.autoCheckDue(context)) checkUpdates(manual = false)
    }

    LaunchedEffect(openMemeId) {
        if (!openMemeId.isNullOrBlank()) {
            tab = Tab.POCKET
            detailId = openMemeId
            refresh++
        }
    }

    val items = remember(refresh) { VaultStore.load(context) }
    val health = remember(refresh, settings) { Health.status(context) }
    val detailItem = items.firstOrNull { it.id == detailId && !it.trashed }

    // Remember the last detail item so its exit animation still has
    // content after detailId is cleared.
    var lastDetailItem by remember { mutableStateOf<MemeItem?>(null) }
    LaunchedEffect(detailItem) {
        if (detailItem != null) lastDetailItem = detailItem
    }
    val displayDetailItem = detailItem ?: lastDetailItem

    // System Back must walk back through the app, not close it:
    // detail -> grid, multi-select -> cancel selection, Trash/Settings ->
    // Pocket. Only Pocket home with nothing open lets Back exit.
    BackHandler(enabled = detailItem != null) { detailId = null }
    BackHandler(enabled = detailItem == null && selected.isNotEmpty()) {
        selected = emptySet()
    }
    BackHandler(
        enabled = detailItem == null && selected.isEmpty() && tab != Tab.POCKET,
    ) { tab = Tab.POCKET }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PocketColors.Cream),
    ) {
        Box(modifier = Modifier.weight(1f)) {
            val screenKey = if (detailItem != null) "detail" else tab.name
            AnimatedContent(
                targetState = screenKey,
                transitionSpec = {
                    val toDetail = targetState == "detail"
                    val fromDetail = initialState == "detail"
                    if (toDetail || fromDetail) {
                        // Detail opens/closes with a sticker pop.
                        (fadeIn(tween(240)) + scaleIn(tween(280), initialScale = 0.92f))
                            .togetherWith(
                                fadeOut(tween(200)) +
                                    scaleOut(tween(240), targetScale = 0.94f),
                            )
                    } else {
                        // Tabs slide in the direction of travel.
                        val order = listOf(Tab.POCKET.name, Tab.TRASH.name, Tab.SETTINGS.name)
                        val forward =
                            order.indexOf(targetState) > order.indexOf(initialState)
                        val dir = if (forward) 1 else -1
                        (slideInHorizontally(tween(300)) { w -> dir * w / 4 } +
                            fadeIn(tween(300)))
                            .togetherWith(
                                slideOutHorizontally(tween(300)) { w -> -dir * w / 4 } +
                                    fadeOut(tween(220)),
                            )
                    }
                },
                label = "screenTransition",
            ) { key ->
            when {
                key == "detail" && displayDetailItem != null -> DetailScreen(
                    item = displayDetailItem,
                    onBack = { detailId = null },
                    onShare = { CaptureController.share(context, listOf(displayDetailItem)) },
                    onCopy = {
                        if (CaptureController.copyToClipboard(context, displayDetailItem)) {
                            toast("Copied to clipboard")
                        } else {
                            toast("Copy failed")
                        }
                    },
                    onFavorite = {
                        VaultStore.setFavorite(context, displayDetailItem.id, !displayDetailItem.favorite)
                        refresh++
                    },
                    onTrash = {
                        VaultStore.moveToTrash(context, listOf(displayDetailItem.id))
                        detailId = null
                        refresh++
                        toast("Moved to Trash")
                    },
                )
                key == Tab.POCKET.name -> PocketScreen(
                    items = items.filter { !it.trashed },
                    health = health,
                    search = search,
                    onSearchChange = { search = it },
                    filter = filter,
                    onFilterChange = { filter = it },
                    selected = selected,
                    onToggleSelect = { id ->
                        selected = if (id in selected) selected - id else selected + id
                    },
                    onOpen = { detailId = it },
                    onHealthTap = { tab = Tab.SETTINGS },
                    onHowItWorks = { tab = Tab.SETTINGS },
                    onShareSelected = {
                        CaptureController.share(
                            context,
                            items.filter { it.id in selected },
                        )
                        selected = emptySet()
                    },
                    onDeleteSelected = {
                        VaultStore.moveToTrash(context, selected)
                        selected = emptySet()
                        refresh++
                        toast("Moved to Trash")
                    },
                    onClearSelection = { selected = emptySet() },
                )
                key == Tab.TRASH.name -> TrashScreen(
                    items = items.filter { it.trashed },
                    trashDays = settings.trashAutoClearDays,
                    onRestore = {
                        VaultStore.restore(context, it)
                        refresh++
                        toast("Restored to your pocket")
                    },
                    onDeleteForever = {
                        VaultStore.deleteForever(context, listOf(it))
                        refresh++
                    },
                    onClearAll = { showClearTrash = true },
                )
                else -> SettingsScreen(
                    activity = activity,
                    settings = settings,
                    health = health,
                    onSettingsChange = { saveSettings(it) },
                    onRefresh = { refresh++ },
                    updateMessage = updateMessage,
                    checkingUpdate = checkingUpdate,
                    downloadProgress = downloadProgress,
                    onCheckUpdates = { checkUpdates(manual = true) },
                    toast = { toast(it) },
                )
            }
            }
        }

        AnimatedVisibility(
            visible = detailItem == null,
            enter = fadeIn(tween(240)) +
                androidx.compose.animation.slideInVertically(tween(280)) { it / 2 },
            exit = fadeOut(tween(180)) +
                androidx.compose.animation.slideOutVertically(tween(220)) { it / 2 },
        ) {
            BottomNav(tab = tab, trashCount = items.count { it.trashed }) { tab = it }
        }
    }

    if (showClearTrash) {
        AlertDialog(
            onDismissRequest = { showClearTrash = false },
            title = { Text("Clear trash?") },
            text = { Text("Every meme in Trash will be deleted forever. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    VaultStore.clearTrash(context)
                    showClearTrash = false
                    refresh++
                    toast("Trash cleared")
                }) { Text("Clear all", color = PocketColors.Coral) }
            },
            dismissButton = {
                TextButton(onClick = { showClearTrash = false }) { Text("Keep") }
            },
        )
    }

    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { if (downloadProgress == null) updateInfo = null },
            title = { Text("MemePocket ${info.version} is ready") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (info.notes.isNotBlank()) {
                        Text(info.notes, fontSize = 13.sp)
                    } else {
                        Text("A new version is available on GitHub Releases.")
                    }
                    downloadProgress?.let { progress ->
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = PocketColors.Coral,
                        )
                        Text(
                            "Downloading… ${(progress * 100).toInt()}%",
                            fontSize = 12.sp,
                            color = PocketColors.Muted,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = downloadProgress == null,
                    onClick = {
                        if (!Updater.canInstall(context)) {
                            updateMessage =
                                "Allow installs from MemePocket, then tap Download again."
                            Updater.requestInstallPermission(context)
                            return@TextButton
                        }
                        downloadProgress = 0f
                        scope.launch {
                            val file = withContext(Dispatchers.IO) {
                                Updater.download(context, info) { progress ->
                                    activity.runOnUiThread { downloadProgress = progress }
                                }
                            }
                            downloadProgress = null
                            if (file != null) {
                                updateInfo = null
                                if (!Updater.install(context, file)) {
                                    updateMessage = "Couldn't open the installer."
                                }
                            } else {
                                updateMessage = "Download failed — check your connection."
                            }
                        }
                    },
                ) { Text("Download & install") }
            },
            dismissButton = {
                TextButton(
                    enabled = downloadProgress == null,
                    onClick = { updateInfo = null },
                ) { Text("Later") }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Shared bits
// ---------------------------------------------------------------------------

@Composable
private fun StickerButton(
    label: String,
    background: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = tween(120),
        label = "buttonPress",
    )
    val bg by animateColorAsState(background, tween(220), label = "buttonBg")
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(bg, RoundedCornerShape(14.dp))
            .border(2.dp, PocketColors.Ink, RoundedCornerShape(14.dp))
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = PocketColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MemeImage(item: MemeItem, modifier: Modifier = Modifier, maxDim: Int = 520) {
    val context = LocalContext.current
    val bitmap = remember(item.id, item.fileName) {
        decodeSampled(VaultStore.fileFor(context, item), maxDim)
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Meme from ${item.sourceApp}",
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(PocketColors.AmberSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text("✂", fontSize = 28.sp, color = PocketColors.Muted)
        }
    }
}

@Composable
private fun BottomNav(tab: Tab, trashCount: Int, onSelect: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .stickerCard(cornerDp = 24)
            .padding(6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        NavItem("Pocket", "👛", tab == Tab.POCKET) { onSelect(Tab.POCKET) }
        NavItem(
            if (trashCount > 0) "Trash ($trashCount)" else "Trash",
            "🗑",
            tab == Tab.TRASH,
        ) { onSelect(Tab.TRASH) }
        NavItem("Settings", "⚙", tab == Tab.SETTINGS) { onSelect(Tab.SETTINGS) }
    }
}

@Composable
private fun NavItem(label: String, glyph: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        targetValue = if (selected) PocketColors.Sunny else Color.Transparent,
        animationSpec = tween(240),
        label = "navBg",
    )
    val glyphScale by animateFloatAsState(
        targetValue = if (selected) 1.18f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "navGlyph",
    )
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            glyph,
            fontSize = 18.sp,
            modifier = Modifier.graphicsLayer {
                scaleX = glyphScale
                scaleY = glyphScale
            },
        )
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = PocketColors.Ink,
        )
    }
}

private fun formatDate(ms: Long): String =
    SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(ms))

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

// ---------------------------------------------------------------------------
// Pocket (home vault)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PocketScreen(
    items: List<MemeItem>,
    health: Health.Status,
    search: String,
    onSearchChange: (String) -> Unit,
    filter: Filter,
    onFilterChange: (Filter) -> Unit,
    selected: Set<String>,
    onToggleSelect: (String) -> Unit,
    onOpen: (String) -> Unit,
    onHealthTap: () -> Unit,
    onHowItWorks: () -> Unit,
    onShareSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val visible = items.filter { item ->
        val matchesFilter = when (filter) {
            Filter.ALL -> true
            Filter.REDDIT -> item.sourceApp.equals("Reddit", ignoreCase = true)
            Filter.FACEBOOK -> item.sourceApp.equals("Facebook", ignoreCase = true)
            Filter.FAVORITES -> item.favorite
        }
        val matchesSearch = search.isBlank() ||
            item.sourceApp.contains(search, ignoreCase = true) ||
            formatDate(item.createdAt).contains(search, ignoreCase = true)
        matchesFilter && matchesSearch
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = PocketColors.Ink)) { append("Meme") }
                    withStyle(SpanStyle(color = PocketColors.Coral)) { append("Pocket") }
                },
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            val pillColor by animateColorAsState(
                targetValue = if (health.captureReady) {
                    PocketColors.GreenSoft
                } else {
                    PocketColors.CoralSoft
                },
                animationSpec = tween(300),
                label = "healthPill",
            )
            Box(
                modifier = Modifier
                    .background(pillColor, RoundedCornerShape(50))
                    .border(2.dp, PocketColors.Ink, RoundedCornerShape(50))
                    .clickable { onHealthTap() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    if (health.captureReady) "✓ Capture Ready" else "⚠ Needs Fix",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = PocketColors.Ink,
                )
            }
        }
        Text(
            "Your private meme vault — never your gallery.",
            fontSize = 13.sp,
            color = PocketColors.Muted,
        )
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = search,
            onValueChange = onSearchChange,
            placeholder = { Text("Search memes") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip("All", filter == Filter.ALL) { onFilterChange(Filter.ALL) }
            FilterChip("Reddit", filter == Filter.REDDIT) { onFilterChange(Filter.REDDIT) }
            FilterChip("Facebook", filter == Filter.FACEBOOK) { onFilterChange(Filter.FACEBOOK) }
            FilterChip("♥ Favorites", filter == Filter.FAVORITES) { onFilterChange(Filter.FAVORITES) }
        }
        Spacer(Modifier.height(12.dp))

        AnimatedVisibility(
            visible = selected.isNotEmpty(),
            enter = fadeIn(tween(220)) +
                androidx.compose.animation.expandVertically(tween(260)),
            exit = fadeOut(tween(180)) +
                androidx.compose.animation.shrinkVertically(tween(220)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .stickerCard(PocketColors.AmberSoft, 18)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${selected.size} selected",
                    fontWeight = FontWeight.Bold,
                    color = PocketColors.Ink,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StickerButton("Share", PocketColors.Sunny) { onShareSelected() }
                    StickerButton("Delete", PocketColors.CoralSoft) { onDeleteSelected() }
                    StickerButton("Cancel", Color.White) { onClearSelection() }
                }
            }
        }
        if (selected.isNotEmpty()) Spacer(Modifier.height(12.dp))

        if (visible.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .background(PocketColors.Sunny, CircleShape)
                        .border(2.dp, PocketColors.Ink, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("👛", fontSize = 44.sp)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    if (items.isEmpty()) "No memes yet" else "Nothing matches",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = PocketColors.Ink,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (items.isEmpty()) {
                        "Scroll Reddit or Facebook, trigger MemePocket,\ndrag over the meme — it lands here, not in your gallery."
                    } else {
                        "Try a different search or filter."
                    },
                    fontSize = 14.sp,
                    color = PocketColors.Muted,
                )
                if (items.isEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    StickerButton("How it works", PocketColors.Sunny) { onHowItWorks() }
                }
            }
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalItemSpacing = 12.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visible, key = { it.id }) { item ->
                    val ratio = if (item.height > 0) {
                        (item.width.toFloat() / item.height.toFloat()).coerceIn(0.55f, 1.7f)
                    } else {
                        1f
                    }
                    val isSelected = item.id in selected
                    var appeared by remember(item.id) { mutableStateOf(false) }
                    LaunchedEffect(item.id) { appeared = true }
                    val appearScale by animateFloatAsState(
                        targetValue = if (appeared) 1f else 0.9f,
                        animationSpec = tween(300),
                        label = "cardAppear",
                    )
                    val appearAlpha by animateFloatAsState(
                        targetValue = if (appeared) 1f else 0f,
                        animationSpec = tween(300),
                        label = "cardFade",
                    )
                    val cardInteraction = remember(item.id) { MutableInteractionSource() }
                    val cardPressed by cardInteraction.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (cardPressed) 0.96f else 1f,
                        animationSpec = tween(120),
                        label = "cardPress",
                    )
                    val cardBg by animateColorAsState(
                        targetValue = if (isSelected) {
                            PocketColors.AmberSoft
                        } else {
                            PocketColors.Paper
                        },
                        animationSpec = tween(220),
                        label = "cardBg",
                    )
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                val s = appearScale * pressScale
                                scaleX = s
                                scaleY = s
                                alpha = appearAlpha
                            }
                            .stickerCard(cardBg, 18)
                            .padding(6.dp)
                            .combinedClickable(
                                interactionSource = cardInteraction,
                                indication = null,
                                onClick = {
                                    if (selected.isNotEmpty()) onToggleSelect(item.id)
                                    else onOpen(item.id)
                                },
                                onLongClick = { onToggleSelect(item.id) },
                            ),
                    ) {
                        Column {
                            MemeImage(
                                item = item,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio)
                                    .clip(RoundedCornerShape(13.dp)),
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    item.sourceApp,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PocketColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .background(PocketColors.TealSoft, RoundedCornerShape(50))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                                if (item.favorite) {
                                    Spacer(Modifier.width(6.dp))
                                    Text("♥", color = PocketColors.Coral, fontSize = 15.sp)
                                }
                            }
                        }
                        // Fully qualified: inside this Box nested in a Column,
                        // the unqualified name resolves to the ColumnScope
                        // overload, which cannot be called here.
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isSelected,
                            enter = scaleIn(
                                spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium,
                                ),
                                initialScale = 0.4f,
                            ) + fadeIn(tween(150)),
                            exit = scaleOut(tween(150), targetScale = 0.4f) +
                                fadeOut(tween(150)),
                            modifier = Modifier.align(Alignment.TopEnd),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(PocketColors.Sunny, CircleShape)
                                    .border(2.dp, PocketColors.Ink, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("✓", fontWeight = FontWeight.ExtraBold, color = PocketColors.Ink)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        targetValue = if (selected) PocketColors.Sunny else PocketColors.Paper,
        animationSpec = tween(220),
        label = "chipBg",
    )
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(50))
            .border(2.dp, PocketColors.Ink, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = PocketColors.Ink,
        )
    }
}

// ---------------------------------------------------------------------------
// Detail
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailScreen(
    item: MemeItem,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onFavorite: () -> Unit,
    onTrash: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StickerButton("← Back", Color.White) { onBack() }
            Spacer(Modifier.width(12.dp))
            Text(
                "Meme detail",
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = PocketColors.Ink,
            )
        }
        Spacer(Modifier.height(14.dp))
        Box(modifier = Modifier.stickerCard(cornerDp = 22).padding(8.dp)) {
            val ratio = if (item.height > 0) {
                (item.width.toFloat() / item.height.toFloat()).coerceIn(0.5f, 1.8f)
            } else {
                1f
            }
            MemeImage(
                item = item,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(ratio)
                    .clip(RoundedCornerShape(16.dp)),
                maxDim = 1080,
            )
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetaChip("From ${item.sourceApp}")
            MetaChip(formatDate(item.createdAt))
            MetaChip("${if (item.isPng) "PNG" else "JPG"} • ${formatSize(item.sizeBytes)}")
            MetaChip("${item.width}×${item.height}")
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            StickerButton("Share", PocketColors.Sunny) { onShare() }
            StickerButton("Copy", PocketColors.TealSoft) { onCopy() }
            StickerButton(
                if (item.favorite) "♥ Saved" else "♡ Favorite",
                PocketColors.CoralSoft,
            ) { onFavorite() }
        }
        Spacer(Modifier.height(14.dp))
        StickerButton(
            "Move to Trash",
            PocketColors.CoralSoft,
            modifier = Modifier.fillMaxWidth(),
        ) { onTrash() }
    }
}

@Composable
private fun MetaChip(label: String) {
    Text(
        label,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = PocketColors.Ink,
        modifier = Modifier
            .background(PocketColors.AmberSoft, RoundedCornerShape(50))
            .border(1.5.dp, PocketColors.Ink, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

// ---------------------------------------------------------------------------
// Trash
// ---------------------------------------------------------------------------

@Composable
private fun TrashScreen(
    items: List<MemeItem>,
    trashDays: Int,
    onRestore: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
    onClearAll: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(18.dp))
        Text(
            "Trash 🗑",
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            color = PocketColors.Ink,
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .stickerCard(PocketColors.AmberSoft, 18)
                .padding(14.dp),
        ) {
            Text(
                if (trashDays > 0) {
                    "Auto-clear after $trashDays days. Memes here are deleted forever after that."
                } else {
                    "Auto-clear is off. Memes stay here until you clear them."
                },
                fontSize = 13.sp,
                color = PocketColors.Ink,
            )
        }
        Spacer(Modifier.height(14.dp))

        if (items.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("✨", fontSize = 44.sp)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Trash is empty",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = PocketColors.Ink,
                )
                Text(
                    "Deleted memes wait here before they're gone for good.",
                    fontSize = 13.sp,
                    color = PocketColors.Muted,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .stickerCard(cornerDp = 18)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MemeImage(
                            item = item,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            maxDim = 180,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "From ${item.sourceApp}",
                                fontWeight = FontWeight.Bold,
                                color = PocketColors.Ink,
                                fontSize = 14.sp,
                            )
                            Text(
                                "Deleted ${formatDate(item.trashedAt)}",
                                fontSize = 12.sp,
                                color = PocketColors.Muted,
                            )
                        }
                        StickerButton("Restore", PocketColors.TealSoft) { onRestore(item.id) }
                        Spacer(Modifier.width(8.dp))
                        StickerButton("Delete", PocketColors.CoralSoft) {
                            onDeleteForever(item.id)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            StickerButton(
                "Clear Trash",
                PocketColors.Coral,
                modifier = Modifier.fillMaxWidth(),
            ) { onClearAll() }
            Spacer(Modifier.height(10.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// Settings / health / shortcuts
// ---------------------------------------------------------------------------

@Composable
private fun SettingsScreen(
    activity: ComponentActivity,
    settings: MemeSettings,
    health: Health.Status,
    onSettingsChange: (MemeSettings) -> Unit,
    onRefresh: () -> Unit,
    updateMessage: String?,
    checkingUpdate: Boolean,
    downloadProgress: Float?,
    onCheckUpdates: () -> Unit,
    toast: (String) -> Unit,
) {
    val context = LocalContext.current

    val assistantLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { onRefresh() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Spacer(Modifier.height(18.dp))
            Text(
                "Settings ⚙",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = PocketColors.Ink,
            )
            Text(
                "Your rules, your pocket.",
                fontSize = 13.sp,
                color = PocketColors.Muted,
            )
        }

        item {
            SectionCard(title = "Capture Health", subtitle = "No silent failures — here's what's live") {
                HealthRow(
                    label = "Accessibility booster",
                    ok = health.accessibilityAlive,
                    detail = when {
                        health.accessibilityAlive -> "On and responding — instant screenshots + volume shortcut"
                        health.accessibilityEnabled -> "Switched on but not responding. Toggle it off and on again."
                        else -> "Off. Optional — bubble, assistant and tile still work."
                    },
                    actionLabel = "Open",
                ) { Health.openAccessibilitySettings(context) }

                HealthRow(
                    label = "Floating bubble permission",
                    ok = health.overlayGranted,
                    detail = if (health.overlayGranted) {
                        "“Display over other apps” allowed"
                    } else {
                        "Needed for the bubble and floating preview"
                    },
                    actionLabel = "Open",
                ) { Health.openOverlaySettings(context) }

                HealthRow(
                    label = "Battery unrestricted",
                    ok = health.batteryUnrestricted,
                    detail = if (health.batteryUnrestricted) {
                        "The phone won't kill capture in the background"
                    } else {
                        "Important on vivo: also allow Auto-start for MemePocket in system settings"
                    },
                    actionLabel = "Open",
                ) { Health.openBatterySettings(context) }

                HealthRow(
                    label = "Notifications",
                    ok = health.notificationsEnabled,
                    detail = if (health.notificationsEnabled) {
                        "MemePocket can warn you if capture stops"
                    } else {
                        "Allow notifications so failures are never silent"
                    },
                    actionLabel = "Open",
                ) { Health.openNotificationSettings(context) }

                HealthRow(
                    label = "Default assistant",
                    ok = health.assistantHeld,
                    detail = if (health.assistantHeld) {
                        "Assistant gesture clips a meme — and on vivo phones the " +
                            "Smart Button will clip memes too (set it to Google " +
                            "Assistant in Smart Button settings). Survives restarts; " +
                            "keep the bubble permission on so the crop screen can appear."
                    } else {
                        "Optional. Replaces Google Assistant with meme capture — " +
                            "this is also what makes vivo's Smart Button clip memes."
                    },
                    actionLabel = if (health.assistantHeld) "Done" else "Set up",
                ) {
                    val intent = Health.assistantRequestIntent(context)
                    if (intent != null) {
                        try {
                            assistantLauncher.launch(intent)
                        } catch (e: Exception) {
                            toast("Couldn't open assistant settings")
                        }
                    } else {
                        toast("MemePocket is already your assistant")
                    }
                }

                HealthRow(
                    label = "Bubble service",
                    ok = health.bubbleRunning,
                    detail = when {
                        health.bubbleRunning -> "Bubble is on screen and ready"
                        health.bubbleEnabled && health.overlayGranted ->
                            "Bubble is switched on but not running." +
                                (health.bubbleError?.let { " Reason: $it" } ?: "") +
                                " Tap Start to bring it up now."
                        health.bubbleEnabled ->
                            "Bubble is on, but “Display over other apps” is not allowed yet"
                        else -> "Bubble is off — turn it on under Shortcuts"
                    },
                    actionLabel = if (health.bubbleRunning) "Refresh" else "Start",
                ) {
                    if (!health.bubbleRunning && health.bubbleEnabled &&
                        health.overlayGranted
                    ) {
                        val started = BubbleService.start(context)
                        toast(
                            if (started) {
                                "Starting bubble — check the screen edge"
                            } else {
                                "Couldn't start the bubble — see the reason above"
                            },
                        )
                        // Give the service a moment, then re-read health so
                        // the row reflects reality, not the pre-start state.
                        Handler(Looper.getMainLooper()).postDelayed({ onRefresh() }, 700)
                    }
                    onRefresh()
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StickerButton("Fix now", PocketColors.Sunny, Modifier.weight(1f)) {
                        val problem = Health.fixFirstProblem(context)
                        toast(problem ?: "Everything relevant already works ✓")
                        onRefresh()
                    }
                    StickerButton("Test capture", PocketColors.TealSoft, Modifier.weight(1f)) {
                        activity.moveTaskToBack(true)
                        Handler(Looper.getMainLooper()).postDelayed(
                            { CaptureController.startCapture(context) },
                            650,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Setup tips: if the Accessibility toggle is greyed out, open " +
                        "App info → ⋮ → “Allow restricted settings” first. On vivo, " +
                        "also enable Auto-start and lock MemePocket in Recents. " +
                        "After a restart, the assistant gesture and QS tile work " +
                        "immediately; the bubble restarts itself if it was on.",
                    fontSize = 12.sp,
                    color = PocketColors.Muted,
                )
            }
        }

        item {
            SectionCard(title = "Shortcuts", subtitle = "Pick your triggers — several can be on") {
                ToggleRow(
                    label = "Floating bubble",
                    detail = "Tap ✂ to clip, long-press to open, drag to move",
                    checked = settings.bubbleEnabled,
                ) { enabled ->
                    onSettingsChange(settings.copy(bubbleEnabled = enabled))
                    if (enabled) {
                        if (health.overlayGranted) {
                            val started = BubbleService.start(context)
                            toast(
                                if (started) {
                                    "Bubble on — look at the screen edge"
                                } else {
                                    "Bubble couldn't start — check Capture Health"
                                },
                            )
                            Handler(Looper.getMainLooper())
                                .postDelayed({ onRefresh() }, 700)
                        } else {
                            toast("Allow “Display over other apps” first")
                            Health.openOverlaySettings(context)
                        }
                    } else {
                        BubbleService.stop(context)
                    }
                    onRefresh()
                }
                ToggleRow(
                    label = "Double Volume Down",
                    detail = "Press Vol− twice quickly. Needs the Accessibility booster.",
                    checked = settings.doubleVolumeDown,
                ) { enabled ->
                    onSettingsChange(settings.copy(doubleVolumeDown = enabled))
                    if (enabled && !health.accessibilityAlive) {
                        toast("Turn on “MemePocket capture” in Accessibility")
                        Health.openAccessibilitySettings(context)
                    }
                }
                ToggleRow(
                    label = "Volume Up + Down together",
                    detail = "Press both volume keys at once. Needs Accessibility.",
                    checked = settings.volumeCombo,
                ) { enabled ->
                    onSettingsChange(settings.copy(volumeCombo = enabled))
                    if (enabled && !health.accessibilityAlive) {
                        toast("Turn on “MemePocket capture” in Accessibility")
                        Health.openAccessibilitySettings(context)
                    }
                }
                Spacer(Modifier.height(10.dp))
                SmartButtonGuide(
                    assistantHeld = health.assistantHeld,
                    onMakeAssistant = {
                        val intent = Health.assistantRequestIntent(context)
                        if (intent != null) {
                            try {
                                assistantLauncher.launch(intent)
                            } catch (e: Exception) {
                                toast("Couldn't open assistant settings")
                            }
                        } else {
                            toast("MemePocket is already your assistant ✓")
                        }
                    },
                    onOpenSmartButtonSettings = {
                        val opened = Health.openSmartButtonSettings(context)
                        toast(
                            if (opened) {
                                "Set the Smart Button press to Google Assistant"
                            } else {
                                "In Settings, search “Smart Button”"
                            },
                        )
                    },
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Default Assistant: set it up in Capture Health above. " +
                        "Quick Settings tile: pull down the shade, edit tiles, " +
                        "and add “Clip meme” — or use the button below.",
                    fontSize = 12.sp,
                    color = PocketColors.Muted,
                )
                Spacer(Modifier.height(10.dp))
                StickerButton("Add Quick Settings tile", PocketColors.AmberSoft) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        try {
                            val statusBar =
                                context.getSystemService(StatusBarManager::class.java)
                            statusBar.requestAddTileService(
                                ComponentName(context, CaptureTileService::class.java),
                                "Clip meme",
                                Icon.createWithResource(context, R.drawable.ic_tile),
                                context.mainExecutor,
                            ) { result ->
                                toast(
                                    if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                                        result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                                    ) {
                                        "Tile ready in Quick Settings"
                                    } else {
                                        "Add “Clip meme” from the tile editor"
                                    },
                                )
                            }
                        } catch (e: Exception) {
                            toast("Add “Clip meme” from the tile editor")
                        }
                    } else {
                        toast("Pull down the shade → edit tiles → add “Clip meme”")
                    }
                }
            }
        }

        item {
            SectionCard(title = "Preferences", subtitle = "How clips are saved and shared") {
                ToggleRow(
                    label = "Auto-copy to clipboard",
                    detail = "Copy the meme right after capture",
                    checked = settings.autoCopy,
                ) { onSettingsChange(settings.copy(autoCopy = it)) }
                ToggleRow(
                    label = "Also save to gallery",
                    detail = "Off by default — that's the whole point",
                    checked = settings.saveToGallery,
                ) { onSettingsChange(settings.copy(saveToGallery = it)) }
                ToggleRow(
                    label = "Floating preview",
                    detail = "Share / Delete / Open card after each clip",
                    checked = settings.floatingPreview,
                ) { onSettingsChange(settings.copy(floatingPreview = it)) }

                Spacer(Modifier.height(8.dp))
                Text(
                    "Preview time: ${settings.previewSeconds}s",
                    fontWeight = FontWeight.Bold,
                    color = PocketColors.Ink,
                    fontSize = 14.sp,
                )
                var previewSlider by remember(settings.previewSeconds) {
                    mutableFloatStateOf(settings.previewSeconds.toFloat())
                }
                Slider(
                    value = previewSlider,
                    onValueChange = { previewSlider = it },
                    onValueChangeFinished = {
                        onSettingsChange(settings.copy(previewSeconds = previewSlider.toInt()))
                    },
                    valueRange = 2f..15f,
                    steps = 12,
                )

                Text(
                    "Image format",
                    fontWeight = FontWeight.Bold,
                    color = PocketColors.Ink,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip("PNG (sharp)", settings.imageFormatPng) {
                        onSettingsChange(settings.copy(imageFormatPng = true))
                    }
                    FilterChip("JPG (smaller)", !settings.imageFormatPng) {
                        onSettingsChange(settings.copy(imageFormatPng = false))
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "Trash auto-clear: " +
                        if (settings.trashAutoClearDays == 0) "never"
                        else "${settings.trashAutoClearDays} days",
                    fontWeight = FontWeight.Bold,
                    color = PocketColors.Ink,
                    fontSize = 14.sp,
                )
                var trashSlider by remember(settings.trashAutoClearDays) {
                    mutableFloatStateOf(settings.trashAutoClearDays.toFloat())
                }
                Slider(
                    value = trashSlider,
                    onValueChange = { trashSlider = it },
                    onValueChangeFinished = {
                        onSettingsChange(settings.copy(trashAutoClearDays = trashSlider.toInt()))
                    },
                    valueRange = 0f..90f,
                    steps = 17,
                )
                Text(
                    "0 = keep trash forever.",
                    fontSize = 12.sp,
                    color = PocketColors.Muted,
                )
            }
        }

        item {
            SectionCard(title = "About & updates", subtitle = "OTA updates from GitHub Releases") {
                Text(
                    "MemePocket ${BuildConfig.VERSION_NAME}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    color = PocketColors.Ink,
                )
                Text(
                    "Made by Zayn Stark",
                    fontSize = 14.sp,
                    color = PocketColors.Coral,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "github.com/Zorin16/MemePocket",
                    fontSize = 12.sp,
                    color = PocketColors.Muted,
                )
                Spacer(Modifier.height(12.dp))
                StickerButton(
                    if (checkingUpdate) "Checking…" else "Check for updates",
                    PocketColors.Sunny,
                    modifier = Modifier.fillMaxWidth(),
                ) { if (!checkingUpdate) onCheckUpdates() }
                updateMessage?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(message, fontSize = 13.sp, color = PocketColors.Muted)
                }
                downloadProgress?.let { progress ->
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = PocketColors.Coral,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Updates download from GitHub and install over the app — " +
                        "your pocket, trash and settings stay exactly as they are.",
                    fontSize = 12.sp,
                    color = PocketColors.Muted,
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .stickerCard(cornerDp = 22)
            .padding(16.dp),
    ) {
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = PocketColors.Ink)
        Text(subtitle, fontSize = 12.sp, color = PocketColors.Muted)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun HealthRow(
    label: String,
    ok: Boolean,
    detail: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val statusColor by animateColorAsState(
            targetValue = if (ok) PocketColors.GreenSoft else PocketColors.CoralSoft,
            animationSpec = tween(300),
            label = "healthStatus",
        )
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(statusColor, CircleShape)
                .border(2.dp, PocketColors.Ink, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (ok) "✓" else "!",
                fontWeight = FontWeight.ExtraBold,
                color = PocketColors.Ink,
                fontSize = 14.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.Bold, color = PocketColors.Ink, fontSize = 14.sp)
            Text(detail, fontSize = 12.sp, color = PocketColors.Muted)
        }
        Spacer(Modifier.width(8.dp))
        StickerButton(actionLabel, if (ok) Color.White else PocketColors.Sunny) { onAction() }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.Bold, color = PocketColors.Ink, fontSize = 14.sp)
            Text(detail, fontSize = 12.sp, color = PocketColors.Muted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PocketColors.Cream,
                checkedTrackColor = PocketColors.Teal,
                uncheckedThumbColor = PocketColors.Cream,
                uncheckedTrackColor = PocketColors.Muted,
            ),
        )
    }
}


@Composable
private fun SmartButtonGuide(
    assistantHeld: Boolean,
    onMakeAssistant: () -> Unit,
    onOpenSmartButtonSettings: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .stickerCard(PocketColors.AmberSoft, 18)
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Smart Button (vivo) 🔘",
                    fontWeight = FontWeight.Bold,
                    color = PocketColors.Ink,
                    fontSize = 14.sp,
                )
                Text(
                    if (assistantHeld) {
                        "Assistant role held — set the Smart Button to " +
                            "“Google Assistant” and it clips memes."
                    } else {
                        "Use the physical Smart/AI button to clip memes."
                    },
                    fontSize = 12.sp,
                    color = PocketColors.Muted,
                )
            }
            Spacer(Modifier.width(8.dp))
            StickerButton(if (expanded) "Hide" else "Set up", PocketColors.Sunny) {
                expanded = !expanded
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(220)) +
                androidx.compose.animation.expandVertically(tween(280)),
            exit = fadeOut(tween(180)) +
                androidx.compose.animation.shrinkVertically(tween(240)),
        ) {
            Column {
                Spacer(Modifier.height(10.dp))
                Text(
                    "1. Make MemePocket your default assistant (button below).\n" +
                        "2. Open phone Settings → Smart Button and set the press " +
                        "action to “Google Assistant”. On most vivo builds that " +
                        "routes to your default assistant — MemePocket.\n" +
                        "3. Press the Smart Button anywhere to clip a meme.",
                    fontSize = 13.sp,
                    color = PocketColors.Ink,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StickerButton(
                        if (assistantHeld) "✓ Assistant set" else "1. Make assistant",
                        PocketColors.TealSoft,
                    ) { onMakeAssistant() }
                    StickerButton("2. Smart Button settings", PocketColors.Sunny) {
                        onOpenSmartButtonSettings()
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Honest note: vivo doesn't let apps claim the Smart Button " +
                        "directly — it only offers Google Assistant / Google " +
                        "Search / None. If your phone still opens Google after " +
                        "these steps, that build bypasses the default assistant; " +
                        "use the bubble or volume shortcut instead.",
                    fontSize = 12.sp,
                    color = PocketColors.Muted,
                )
            }
        }
    }
}
