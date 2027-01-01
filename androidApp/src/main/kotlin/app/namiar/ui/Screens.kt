package app.namiar.ui

import android.Manifest
import android.app.Activity as AndroidActivity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.namiar.NamiarApp
import app.namiar.protocol.Activity as Motion
import app.namiar.protocol.MemberLocation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.graphics.StrokeCap
import androidx.lifecycle.LifecycleEventObserver

// root composable: setup screen until registered, then the map screen
@Composable
fun NamiarScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    // read during composition, otherwise opening the history does not re-run the effect
    val lightBars = st.registered && (st.history == null || !dark)
    SideEffect {
        val window = (view.context as? AndroidActivity)?.window ?: return@SideEffect
        val c = WindowCompat.getInsetsController(window, view)
        c.isAppearanceLightStatusBars = lightBars
        c.isAppearanceLightNavigationBars = !dark
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!st.registered) SetupScreen(st, vm)
        else Box {
            HomeScreen(st, vm) // stays composed, so the map and sheet keep their state
            var shown by remember { mutableStateOf(st.history) } // kept for the exit animation
            st.history?.let { shown = it }
            AnimatedVisibility(
                visible = st.history != null,
                enter = slideInHorizontally(tween(320)) { it } + fadeIn(tween(320)),
                exit = slideOutHorizontally(tween(260)) { it } + fadeOut(tween(260)),
            ) {
                shown?.let { h -> HistoryScreen(h, onBack = vm::closeHistory, onRetry = { vm.openHistory(h.member) }) }
            }
        }
    }
}

// first launch: server address + display name
@Composable
private fun SetupScreen(st: UiState, vm: MainViewModel) {
    var url by remember { mutableStateOf(st.serverUrl) }
    var name by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
        Box(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(NamiarColors.Deep, NamiarColors.Brand)))
        ) {
            Column(
                Modifier.statusBarsPadding().padding(horizontal = 28.dp).padding(top = 36.dp, bottom = 44.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LogoMark(68.dp)
                Spacer(Modifier.height(4.dp))
                Text("Namiar", style = MaterialTheme.typography.headlineLarge, color = Color.White)
                Text(
                    "Wiesz, gdzie są Twoi bliscy. Bez wysysania baterii.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.82f),
                )
            }
        }

        Column(
            Modifier.navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Połącz z serwerem", style = MaterialTheme.typography.titleLarge)
            Text(
                "Podaj adres swojego serwera Namiar i imię, pod którym zobaczą Cię inni.",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, shape = RoundedCornerShape(14.dp),
                label = { Text("Adres serwera") },
                placeholder = { Text("https://namiar.example.com") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, shape = RoundedCornerShape(14.dp),
                label = { Text("Twoje imię") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
            Button(
                onClick = { vm.register(url, name) },
                enabled = !st.busy && url.startsWith("http") && name.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text(if (st.busy) "Łączenie…" else "Zacznij", style = MaterialTheme.typography.labelLarge) }
            AnimatedVisibility(visible = st.error != null) { ErrorBanner(friendlyError(st.error)) }
        }
    }
}

// brand mark drawn with Canvas (no image assets)
@Composable
private fun LogoMark(boxSize: Dp) {
    Box(
        Modifier.size(boxSize).clip(RoundedCornerShape(boxSize * 0.3f)).background(Color.White.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(boxSize * 0.52f)) {
            val w = size.width
            val h = size.height
            val left = Path().apply { moveTo(w * .5f, 0f); lineTo(w * .5f, h * .72f); lineTo(w * .08f, h); close() }
            val right = Path().apply { moveTo(w * .5f, 0f); lineTo(w * .92f, h); lineTo(w * .5f, h * .72f); close() }
            drawPath(left, Color.White)
            drawPath(right, Color(0xFFA8F0E6))
        }
    }
}

// full-bleed map with a floating top bar and a bottom sheet
@Composable
private fun HomeScreen(st: UiState, vm: MainViewModel) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val myId = remember { (ctx.applicationContext as NamiarApp).store.get("userId") } // used to mark and sort "You"
    var dialog by remember { mutableIntStateOf(0) } // 0 = none, 1 = create circle, 2 = join circle
    var focus by remember { mutableStateOf(FocusRequest(null, 0)) } // camera request sent to the map
    var topH by remember { mutableIntStateOf(0) } // overlay heights in px, passed to the map as padding
    var sheetH by remember { mutableIntStateOf(0) } // full sheet height in px
    var peekPx by remember { mutableIntStateOf(0) } // height of the part that stays visible when collapsed (handle + header)
    var collapsed by remember { mutableStateOf(false) } // settled state of the sheet
    var offsetPx by remember { mutableFloatStateOf(0f) } // how far the sheet is pushed down right now
    val density = LocalDensity.current
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val peekVisiblePx = with(density) { 14.dp.roundToPx() } + peekPx + navBottomPx // visible height when collapsed
    val maxOffsetPx = (sheetH - peekVisiblePx).coerceAtLeast(0).toFloat() // lowest position of the sheet
    // the map is re-padded only after the sheet has settled, not on every drag frame
    val mapBottomPx = if (collapsed) (sheetH - maxOffsetPx).roundToInt() else sheetH
    val scope = rememberCoroutineScope()
    // keeps the offset valid when the content (and so the sheet height) changes
    LaunchedEffect(maxOffsetPx, collapsed) { offsetPx = if (collapsed) maxOffsetPx else 0f }
    // animates to a snap point (0 = expanded, maxOffsetPx = collapsed), then records it
    suspend fun settle(target: Float, velocity: Float = 0f) {
        animate(offsetPx, target, velocity) { value, _ -> offsetPx = value }
        collapsed = target > 0f
    }

    // refresh "x min ago" labels every 30 s, only while the screen is visible
    val owner = LocalLifecycleOwner.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { now = System.currentTimeMillis(); delay(30_000) }
        }
    }

    // Android 11+: foreground and background location must be requested in two steps
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.setSharing(true)
    }
    val fgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val ok = res[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (ok) {
            val needBg = Build.VERSION.SDK_INT >= 29 && ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
            if (needBg) bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else vm.setSharing(true)
        }
    }
    // step 1: foreground location (+ notifications on Android 13+); step 2 is in the callback above
    fun startSharing() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        fgLauncher.launch(perms.toTypedArray())
    }

    Box(Modifier.fillMaxSize()) {
        MembersMap(st.members, focus, topH, mapBottomPx, Modifier.fillMaxSize()) // the map fills the whole screen

        // top bar: circle switcher
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .onSizeChanged { topH = it.height }
                .statusBarsPadding().padding(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = cs.surface.copy(alpha = 0.96f),
                shadowElevation = 8.dp,
            ) {
                Row(Modifier.height(46.dp).padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (st.circles.isEmpty()) {
                        Text("Namiar", Modifier.padding(start = 14.dp).weight(1f), style = MaterialTheme.typography.titleMedium)
                    } else {
                        LazyRow(
                            Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items(st.circles, key = { it.id }) { c ->
                                Pill(c.name, selected = c.id == st.selected?.id) { vm.select(c) }
                            }
                        }
                    }
                    IconButton(onClick = { dialog = 1 }) { Icon(Icons.Default.Add, "Nowy krąg", tint = cs.primary) }
                    TextButton(onClick = { dialog = 2 }) { Text("Dołącz") }
                }
            }
        }

        // show-everyone button, floats above the sheet
        if (st.members.any { it.point != null }) {
            SmallFloatingActionButton(
                onClick = { focus = FocusRequest(null, focus.tick + 1) },
                modifier = Modifier.align(Alignment.BottomEnd).offset { IntOffset(0, -(sheetH - offsetPx.roundToInt())) }.padding(12.dp), // follows the sheet while it moves
                containerColor = cs.surface,
                contentColor = cs.primary,
                shape = RoundedCornerShape(14.dp),
            ) { Icon(Icons.Default.LocationOn, "Pokaż wszystkich") }
        }

        // bottom sheet: circle info, members, sharing switch (drag it down to collapse, up to expand)
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { sheetH = it.height }
                .offset { IntOffset(0, offsetPx.roundToInt()) }
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta -> offsetPx = (offsetPx + delta).coerceIn(0f, maxOffsetPx) },
                    onDragStopped = { velocity ->
                        // a fling decides first, otherwise snap to the nearer point
                        val target = when {
                            velocity > 800f -> maxOffsetPx
                            velocity < -800f -> 0f
                            offsetPx > maxOffsetPx / 2 -> maxOffsetPx
                            else -> 0f
                        }
                        settle(target, velocity)
                    },
                ),
            shape = androidx.compose.ui.graphics.RectangleShape,
            color = cs.surface,
            shadowElevation = 20.dp,
        ) {
            Column(
                Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val sel = st.selected

                // the part that stays on screen when the sheet is collapsed (tap or drag it)
                Column(
                    Modifier
                        .onSizeChanged { peekPx = it.height }
                        .heightIn(min = 20.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { scope.launch { settle(if (collapsed) 0f else maxOffsetPx) } },
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (st.busy) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 5.dp),
                            strokeCap = StrokeCap.Butt,
                        )
                    }

                    if (sel != null) CircleHeader(
                        sel.name,
                        sel.inviteCode,
                        st.members.size,
                        isOwner = sel.ownerId == myId,
                    ) { dialog = it }
                }

                if (sel == null) {
                    EmptyCircles(onCreate = { dialog = 1 }, onJoin = { dialog = 2 })
                } else {
                    val sorted = remember(st.members, myId) { // "You" first, then alphabetical
                        st.members.sortedWith(
                            compareByDescending<MemberLocation> { it.userId == myId }.thenBy { it.name.lowercase() }
                        )
                    }
                    if (sorted.size == 1) { // hint when nobody else has joined yet
                        HintCard("Jesteś tu sam. Przekaż bliskim kod zaproszenia, a pojawią się na mapie.")
                    }
                    LazyColumn(Modifier.heightIn(max = 236.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(sorted, key = { it.userId }) { m ->
                            MemberRow(m, isMe = m.userId == myId, now = now, onHistory = { vm.openHistory(m) }) {
                                if (m.point != null) focus = FocusRequest(m.userId, focus.tick + 1)
                            }
                        }
                    }
                }

                SharingCard(on = st.sharing) { if (it) startSharing() else vm.setSharing(false) }
                AnimatedVisibility(visible = st.error != null) { ErrorBanner(friendlyError(st.error)) }
            }
        }

        // opaque strip behind the system navigation bar, so the collapsed sheet doesn't show through it
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .windowInsetsBottomHeight(WindowInsets.navigationBars)
                .background(cs.surface)
                .pointerInput(Unit) { detectTapGestures {} } // no taps on the hidden content
        )
    }

    // rename / leave dialogs
    val circle = st.selected
    if (dialog == 3 && circle != null) NameDialog("Nazwa kręgu", circle.name, { dialog = 0 }) { vm.renameCircle(circle.id, it) }
    if (dialog == 4) NameDialog("Twoje imię", vm.myName, { dialog = 0 }) { vm.renameMe(it) }
    if (dialog == 5 && circle != null) AlertDialog(
        onDismissRequest = { dialog = 0 },
        title = { Text("Wyjść z kręgu „${circle.name}”?") },
        text = { Text("Przestaniecie widzieć się w tym kręgu. Wrócisz tylko z kodem zaproszenia.") },
        confirmButton = { Button(onClick = { vm.leaveCircle(circle.id); dialog = 0 }) { Text("Wyjdź") } },
        dismissButton = { TextButton(onClick = { dialog = 0 }) { Text("Anuluj") } },
    )

    // create / join dialog
    if (dialog == 1 || dialog == 2) {
        var text by remember(dialog) { mutableStateOf("") }
        val creating = dialog == 1
        AlertDialog(
            onDismissRequest = { dialog = 0 },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surface,
            title = { Text(if (creating) "Nowy krąg" else "Dołącz do kręgu") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (creating) "Nazwij grupę, np. „Rodzina” albo „Wyjazd”. Kod zaproszenia dostaniesz od razu."
                        else "Wpisz kod zaproszenia od osoby, która utworzyła krąg.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = if (creating) it else it.uppercase().filter { c -> !c.isWhitespace() } },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        label = { Text(if (creating) "Nazwa kręgu" else "Kod zaproszenia") },
                        keyboardOptions = KeyboardOptions(
                            capitalization = if (creating) KeyboardCapitalization.Sentences else KeyboardCapitalization.Characters
                        ),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = text.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    onClick = {
                        if (creating) vm.createCircle(text) else vm.joinCircle(text)
                        dialog = 0
                    },
                ) { Text(if (creating) "Utwórz" else "Dołącz") }
            },
            dismissButton = { TextButton(onClick = { dialog = 0 }) { Text("Anuluj") } },
        )
    }

    BackgroundSetupDialog(sharing = st.sharing)
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it.take(64) }, singleLine = true) },
        confirmButton = {
            Button(enabled = text.isNotBlank(), onClick = { onSave(text); onDismiss() }) { Text("Zapisz") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } },
    )
}

// circle chip in the top bar
@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) cs.primary else cs.surfaceVariant,
    ) {
        Text(
            text, Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge, maxLines = 1,
            color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
        )
    }
}

// circle name, member count, invite code (tap to copy) and a share button
@Composable
private fun CircleHeader(name: String, code: String, count: Int, isOwner: Boolean, onAction: (Int) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(peopleText(count), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Surface(
            onClick = {
                clipboard.setText(AnnotatedString(code))
                Toast.makeText(ctx, "Kod skopiowany", Toast.LENGTH_SHORT).show()
            },
            shape = CircleShape,
            color = cs.primaryContainer,
        ) {
            Text(
                code, Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                fontSize = 14.sp, letterSpacing = 1.5.sp, color = cs.onPrimaryContainer,
            )
        }
        IconButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "Dołącz do mojego kręgu „$name” w Namiarze. Kod zaproszenia: $code")
            }
            ctx.startActivity(Intent.createChooser(send, "Zaproś do kręgu"))
        }) { Icon(Icons.Default.Share, "Udostępnij kod", tint = cs.primary) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Więcej", tint = cs.primary) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                fun pick(action: Int) { menu = false; onAction(action) }
                if (isOwner) DropdownMenuItem(text = { Text("Zmień nazwę kręgu") }, onClick = { pick(3) })
                DropdownMenuItem(text = { Text("Zmień moje imię") }, onClick = { pick(4) })
                DropdownMenuItem(text = { Text("Wyjdź z kręgu") }, onClick = { pick(5) })
            }
        }
    }
}

// tap to focus the map on this person
@Composable
private fun MemberRow(m: MemberLocation, isMe: Boolean, now: Long, onHistory: () -> Unit, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val status = statusOf(m, now)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(cs.surfaceVariant.copy(alpha = 0.55f))
            .clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(m.name, m.userId, status.dot)
        Column(Modifier.weight(1f)) {
            Text(
                if (isMe) "${m.name} (Ty)" else m.name,
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                status.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (status.moving) cs.primary else cs.onSurfaceVariant,
                fontWeight = if (status.moving) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
        BatteryPill(m.point?.battery ?: -1)
        IconButton(onClick = onHistory) { Icon(Icons.Default.DateRange, "Historia podróży", tint = cs.primary) }
    }
}

// colored initial with a connection dot (see dotColor)
@Composable
private fun Avatar(name: String, userId: String, dot: Color) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(46.dp)) {
        Box(
            Modifier.fillMaxSize().clip(CircleShape).background(memberColor(userId)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.trim().take(1).uppercase().ifEmpty { "?" },
                style = MaterialTheme.typography.titleMedium, color = Color.White,
            )
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(15.dp).clip(CircleShape).background(cs.surface)
                .padding(2.5.dp).clip(CircleShape)
                .background(dot)
        )
    }
}

// turns red at 15% or less
@Composable
private fun BatteryPill(percent: Int) {
    if (percent < 0) return
    val cs = MaterialTheme.colorScheme
    val low = percent <= 15
    Surface(shape = CircleShape, color = if (low) cs.errorContainer else cs.surface) {
        Text(
            "$percent%", Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (low) cs.onErrorContainer else cs.onSurfaceVariant,
        )
    }
}

// the main on/off switch for sharing my location
@Composable
private fun SharingCard(on: Boolean, onToggle: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val container by animateColorAsState(if (on) cs.primaryContainer else cs.surfaceVariant, label = "sharing")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(container)
            .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (on) NamiarColors.Live else NamiarColors.Idle))
        Column(Modifier.weight(1f)) {
            Text(
                if (on) "Udostępniasz lokalizację" else "Lokalizacja wyłączona",
                style = MaterialTheme.typography.titleSmall,
                color = if (on) cs.onPrimaryContainer else cs.onSurface,
            )
            Text(
                if (on) "Osoby z kręgu widzą, gdzie jesteś" else "Nikt nie widzi Cię na mapie",
                style = MaterialTheme.typography.bodySmall,
                color = if (on) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
            )
        }
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

// onboarding state: no circles yet
@Composable
private fun EmptyCircles(onCreate: () -> Unit, onJoin: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Person, null, tint = cs.primary)
        }
        Text("Zacznij od kręgu", style = MaterialTheme.typography.titleMedium)
        Text(
            "Krąg to grupa osób, które widzą nawzajem swoją lokalizację na mapie.",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onCreate, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("Utwórz krąg") }
            OutlinedButton(onClick = onJoin, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("Mam kod") }
        }
    }
}

// soft info box
@Composable
private fun HintCard(text: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.primaryContainer.copy(alpha = 0.55f)).padding(14.dp),
        style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer,
    )
}

// inline error message
@Composable
private fun ErrorBanner(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.errorContainer).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Default.Warning, null, tint = cs.onErrorContainer)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = cs.onErrorContainer)
    }
}

// m/s -> km/h
internal fun speedKmh(m: MemberLocation): Int = ((m.point?.speed ?: 0f) * 3.6f).roundToInt()

// what a member row displays
private data class Status(val text: String, val dot: Color, val moving: Boolean)

// green: phone reports in, yellow: heartbeats are missing, gray: not sharing or silent for long
private fun dotColor(m: MemberLocation, now: Long): Color {
    val age = m.seenAt?.let { now - it }
    return when {
        !m.sharing || age == null || age > 45 * 60_000 -> NamiarColors.Idle
        age > 15 * 60_000 -> NamiarColors.Late
        else -> NamiarColors.Live
    }
}

// builds the status line, e.g. moving speed + how long ago (UI texts are Polish)
private fun statusOf(m: MemberLocation, now: Long): Status {
    val p = m.point ?: return Status("Brak lokalizacji", dotColor(m, now), moving = false)
    val mins = ((now - p.ts) / 60_000).coerceAtLeast(0)
    val kmh = speedKmh(m)
    val what = when {
        !m.sharing -> "Nie udostępnia"
        kmh >= 1 && p.activity == Motion.DRIVING -> "Jedzie · $kmh km/h"
        kmh >= 1 -> "W ruchu · $kmh km/h"
        else -> "Stoi"
    }
    val ago = when {
        mins < 1 -> "teraz"
        mins < 60 -> "$mins min temu"
        mins < 1440 -> "${mins / 60} godz. temu"
        else -> "${mins / 1440} dn. temu"
    }
    return Status("$what · $ago", dotColor(m, now), moving = m.sharing && kmh >= 1 && mins < 3)
}

// Polish plural forms: 1 osoba, 2-4 osoby, 5+ osób
private fun peopleText(n: Int): String = when {
    n == 1 -> "1 osoba"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "$n osoby"
    else -> "$n osób"
}

// turns raw network errors into short readable messages
private fun friendlyError(raw: String?): String {
    val e = raw ?: return ""
    return when {
        "404" in e -> "Nie znaleziono. Sprawdź kod zaproszenia."
        "401" in e || "403" in e -> "Brak dostępu. Uruchom aplikację ponownie."
        "resolve" in e || "timeout" in e.lowercase() || "connect" in e.lowercase() || "Brak adresu" in e ->
            "Brak połączenia z serwerem. Sprawdź adres i internet."
        else -> e
    }
}

// pokazuje się, gdy udostępnianie jest włączone, a system może ubić serwis w tle
@Composable
private fun BackgroundSetupDialog(sharing: Boolean) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val store = remember { (ctx.applicationContext as NamiarApp).store }
    val owner = LocalLifecycleOwner.current
    var batteryOk by remember { mutableStateOf(isIgnoringBattery(ctx)) }
    var bgOk by remember { mutableStateOf(hasBackgroundLocation(ctx)) }
    var dismissed by remember { mutableStateOf(store.get("setupDismissed") == "1") }

    // po powrocie z ustawień od razu sprawdzamy, co użytkownik zmienił
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                batteryOk = isIgnoringBattery(ctx)
                bgOk = hasBackgroundLocation(ctx)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    if (!sharing || dismissed || (batteryOk && bgOk)) return

    AlertDialog(
        onDismissRequest = {},
        shape = RoundedCornerShape(28.dp),
        containerColor = cs.surface,
        title = { Text("Żeby lokalizacja działała w tle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "Telefon może usypiać aplikację, gdy z niej nie korzystasz. " +
                            "Wtedy bliscy przestają Cię widzieć na mapie. Zmień dwa ustawienia:",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                )
                SetupStep(
                    done = bgOk,
                    title = "Lokalizacja: „Zawsze zezwalaj”",
                    desc = "Bez tego lokalizacja działa tylko przy otwartej aplikacji.",
                    action = "Otwórz ustawienia",
                    onClick = { openAppSettings(ctx) },
                )
                SetupStep(
                    done = batteryOk,
                    title = "Bateria: „Bez ograniczeń”",
                    desc = "Wyłącza oszczędzanie baterii dla Namiaru, więc system go nie zabije.",
                    action = "Zmień",
                    onClick = { requestIgnoreBattery(ctx) },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { dismissed = true; store.put("setupDismissed", "1") },
                shape = RoundedCornerShape(14.dp),
            ) { Text(if (batteryOk && bgOk) "Gotowe" else "Później") }
        },
    )
}

@Composable
private fun SetupStep(done: Boolean, title: String, desc: String, action: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (done) cs.primaryContainer else cs.surfaceVariant).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text((if (done) "✓ " else "") + title, style = MaterialTheme.typography.titleSmall)
        Text(desc, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        if (!done) TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp)) { Text(action) }
    }
}

private fun isIgnoringBattery(ctx: Context): Boolean =
    ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

private fun hasBackgroundLocation(ctx: Context): Boolean =
    Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(
        ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

private fun openAppSettings(ctx: Context) {
    ctx.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
    )
}

private fun requestIgnoreBattery(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        )
    } catch (_: Exception) {
        // niektóre telefony nie mają tego okna, wtedy pokazujemy ustawienia aplikacji
        openAppSettings(ctx)
    }
}