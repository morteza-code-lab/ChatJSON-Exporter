package dev.chatjson.exporter

import android.content.ClipboardManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.google.gson.JsonObject
import java.io.File
import java.time.*
import java.time.format.*
import java.util.Locale

// Compose dialogs create their own Android context. Retain the selected app language there too.
private val LocalStrings = staticCompositionLocalOf<android.content.Context> { error("Missing localized resources") }

@Composable
private fun tr(@androidx.annotation.StringRes id: Int, vararg args: Any): String {
    val context = LocalStrings.current
    return if (args.isEmpty()) context.getString(id) else context.getString(id, *args)
}

private val light = lightColorScheme(
    primary = Color(0xff006b5d), onPrimary = Color.White,
    background = Color(0xfff4f7f8), surface = Color.White,
    surfaceContainer = Color(0xffeaf0f1), surfaceContainerLow = Color(0xfff6f9fa),
    surfaceContainerHigh = Color(0xffe2eaeb), surfaceVariant = Color(0xffe0e9e9),
    onSurface = Color(0xff122729), onBackground = Color(0xff122729),
    onSurfaceVariant = Color(0xff445658), outline = Color(0xff718282),
    outlineVariant = Color(0xffd5e0df), primaryContainer = Color(0xffcff5e9),
    onPrimaryContainer = Color(0xff004d42), secondaryContainer = Color(0xffceefe9),
    onSecondaryContainer = Color(0xff00564c), secondary = Color(0xff316562)
)
private val dark = darkColorScheme(
    primary = Color(0xff76dcc6), onPrimary = Color(0xff00382e),
    background = Color(0xff0e1719), surface = Color(0xff172427),
    surfaceContainer = Color(0xff1e2d2f), surfaceContainerLow = Color(0xff1b292b),
    surfaceContainerHigh = Color(0xff243538), surfaceVariant = Color(0xff293a3e),
    onSurface = Color(0xffe5efee), onBackground = Color(0xffe5efee),
    onSurfaceVariant = Color(0xffb5c8ca), outline = Color(0xff879b99),
    outlineVariant = Color(0xff34494b), primaryContainer = Color(0xff124b43),
    onPrimaryContainer = Color(0xffbef2e6), secondaryContainer = Color(0xff234e48),
    onSecondaryContainer = Color(0xffb8ede1), secondary = Color(0xff9ad6cf)
)
private val radius = RoundedCornerShape(22.dp)
private val colors @Composable get() = MaterialTheme.colorScheme
private val type @Composable get() = MaterialTheme.typography
private val full = Modifier.fillMaxWidth()
private val gaps = Arrangement.spacedBy(14.dp)

@Composable
fun Exporter(vm: ExportModel, deliver: (Output, File, String?) -> Unit) {
    val context = LocalContext.current
    val current = LocalConfiguration.current
    val language = vm.locale.ifEmpty { if (current.locales[0].language == "fa") "fa" else "en" }
    val config = remember(current, language) { Configuration(current).apply { setLocale(Locale(language)) } }
    val localized = remember(context, config) { context.createConfigurationContext(config) }
    val isDark = when (vm.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val view = LocalView.current
    SideEffect {
        val window = (context as? android.app.Activity)?.window
        if (window != null && android.os.Build.VERSION.SDK_INT == 28) {
            // Pie cannot adjust the navigation bar scrim when the in-app theme changes.
            @Suppress("DEPRECATION")
            window.navigationBarColor = (if (isDark) dark else light).surface.toArgb()
        }
        if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
    CompositionLocalProvider(
        LocalStrings provides localized,
        LocalContext provides localized,
        LocalConfiguration provides config,
        LocalLayoutDirection provides if (language == "fa") LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        MaterialTheme(colorScheme = if (isDark) dark else light) {
            Shell(vm) { action -> vm.prepare(action) { file, text -> deliver(action, file, text) } }
        }
    }
}

@Composable
private fun Shell(vm: ExportModel, send: (Output) -> Unit) {
    val preview = vm.page == PageId.PREVIEW
    BackHandler(enabled = vm.busy || vm.page != PageId.HOME) { vm.back() }
    val snack = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    LaunchedEffect(vm.notice) {
        if (vm.notice != 0) { snack.showSnackbar(ctx.getString(vm.notice)); vm.notice = 0 }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Row(full.statusBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (preview) IconButton(onClick = vm::back, enabled = !vm.busy) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, tr(R.string.back))
                } else Image(painterResource(R.drawable.ic_launcher), null, Modifier.size(36.dp))
                Text(tr(if (preview) R.string.preview else R.string.app_name),
                    style = type.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
        },
        bottomBar = {
            if (!preview) NavigationBar(containerColor = colors.surface) {
                listOf(Triple(PageId.HOME,R.string.home,Icons.Default.Add),
                    Triple(PageId.HISTORY,R.string.history,Icons.AutoMirrored.Filled.List),
                    Triple(PageId.SETTINGS,R.string.settings,Icons.Default.Settings)).forEach { (page,label,icon) ->
                    NavigationBarItem(selected = vm.page == page, enabled = !vm.busy, onClick = { vm.navigate(page) },
                        icon = { Icon(icon, null) }, label = { Text(tr(label)) })
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 18.dp)) {
                when (vm.page) {
                    PageId.HOME -> Home(vm)
                    PageId.SETTINGS -> Settings(vm)
                    PageId.HISTORY -> History(vm)
                    PageId.PREVIEW -> Preview(vm, send)
                }
            }
        }
    }
    vm.failure?.let { problem ->
        val message = when (problem.fault) {
            Fault.LINK -> R.string.invalid
            Fault.MISSING -> R.string.missing
            Fault.RESTRICTED -> R.string.restricted
            Fault.RATE -> R.string.rate
            Fault.EMPTY -> R.string.empty
            Fault.DAMAGED -> R.string.damaged
            Fault.NETWORK -> R.string.network
            Fault.HTTP -> R.string.http
            Fault.STORAGE -> R.string.storage
            Fault.MEMORY -> R.string.memory
            Fault.CLIPBOARD -> R.string.clipboard
            Fault.BUSY -> R.string.busy
        }
        val retry = vm.page == PageId.HOME && problem.fault !in setOf(Fault.LINK,Fault.MISSING,Fault.BUSY)
        AlertDialog(onDismissRequest = { vm.failure = null },
            icon = { Icon(Icons.Default.Warning, null, tint = colors.error) },
            text = { Text(tr(message, problem.status ?: 0)) },
            confirmButton = { TextButton(onClick = { vm.failure = null; if (retry) vm.extract() }) {
                Text(tr(if (retry) R.string.retry else R.string.ok))
            } },
            dismissButton = { if (retry) TextButton(onClick = { vm.failure = null }) { Text(tr(R.string.cancel)) } })
    }
}

@Composable
private fun Panel(tint: Color = colors.surface, content: @Composable ColumnScope.() -> Unit) {
    Surface(full, shape = radius, color = tint) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun ScrollPage(content: @Composable ColumnScope.() -> Unit) {
    Column(full.verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
        verticalArrangement = gaps, content = content)
}

@Composable
private fun Heading(label: Int) = Text(tr(label), style = type.headlineSmall, fontWeight = FontWeight.Bold)
@Composable
private fun Hint(label: Int) = Text(tr(label), style = type.bodyMedium, color = colors.onSurfaceVariant)
@Composable
private fun Progress(vm: ExportModel) {
    val phase = vm.stage ?: return
    LinearProgressIndicator(full)
    Row(full, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(when (phase) {
            Phase.FETCH -> tr(R.string.fetch, vm.downloaded / 1024)
            Phase.PARSE -> tr(R.string.parse)
            Phase.OPEN -> tr(R.string.opening)
            Phase.WRITE -> tr(R.string.writing)
        }, Modifier.weight(1f), style = type.bodyMedium)
        if (phase != Phase.WRITE) TextButton(onClick = vm::cancel) { Text(tr(R.string.cancel)) }
    }
}

@Composable
private fun Home(vm: ExportModel) = ScrollPage {
    Heading(R.string.heading)
    Hint(R.string.summary)
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var confirming by remember { mutableStateOf(false) }
    val export = { keyboard?.hide(); confirming = true }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(tr(R.string.privacy_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = gaps) {
            Text(tr(R.string.privacy))
            Hint(if (vm.rememberHistory) R.string.retain else R.string.no_retain)
        } },
        confirmButton = { Button(onClick = { confirming = false; vm.extract() }) { Text(tr(R.string.start)) } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text(tr(R.string.cancel)) } }
    )
    Panel {
        OutlinedTextField(vm.link, { vm.link = it }, full, enabled = !vm.busy,
            label = { Text(tr(R.string.url)) }, placeholder = { Text("https://chatgpt.com/share/…") },
            textStyle = TextStyle(textDirection = TextDirection.Ltr, fontSize = 15.sp),
            minLines = 2, maxLines = 4, shape = RoundedCornerShape(15.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }))
        Row(full, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = !vm.busy, onClick = {
                val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                vm.receive(if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString().orEmpty() else "")
            }) { Text(tr(R.string.paste)) }
            if (vm.link.isNotEmpty()) TextButton(enabled = !vm.busy, onClick = { vm.link = "" }) { Text(tr(R.string.clear)) }
        }
        if (vm.busy) Progress(vm)
        else Button(onClick = export, enabled = vm.link.isNotBlank(), modifier = full.heightIn(min = 54.dp)) {
            Text(tr(R.string.start), style = type.titleMedium)
        }
    }
    Panel(colors.primaryContainer) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, null, tint = colors.onPrimaryContainer, modifier = Modifier.size(20.dp))
            Text(tr(R.string.local), style = type.titleMedium, color = colors.onPrimaryContainer)
        }
        Text(tr(R.string.privacy_short), style = type.bodyMedium, color = colors.onPrimaryContainer)
        Text(tr(if (vm.rememberHistory) R.string.retain else R.string.no_retain),
            style = type.bodySmall, color = colors.onPrimaryContainer)
    }
    Hint(R.string.share_hint)
}

@Composable
private fun Options(values: List<String>, index: Int, enabled: Boolean = true, change: (Int) -> Unit) {
    Row(full, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        values.forEachIndexed { i, label ->
            FilterChip(selected = i == index, onClick = { change(i) }, enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                label = { Text(label, full, textAlign = TextAlign.Center) })
        }
    }
}

@Composable
private fun Settings(vm: ExportModel) = ScrollPage {
    Heading(R.string.settings)
    Panel {
        Text(tr(R.string.language), style = type.titleMedium)
        val languages = listOf("", "en", "fa")
        Options(listOf(tr(R.string.system), "English", "فارسی"), languages.indexOf(vm.locale)) {
            vm.locale = languages[it]; vm.persist()
        }
        HorizontalDivider()
        Text(tr(R.string.appearance), style = type.titleMedium)
        val themes = listOf("", "light", "dark")
        Options(listOf(tr(R.string.system),tr(R.string.light),tr(R.string.dark)), themes.indexOf(vm.theme)) {
            vm.theme = themes[it]; vm.persist()
        }
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr(R.string.remember), Modifier.weight(1f), style = type.titleMedium)
            Switch(vm.rememberHistory, { vm.rememberHistory = it; vm.persist() })
        }
        Hint(R.string.remember_info)
        HorizontalDivider()
        Text(tr(R.string.local), style = type.titleMedium)
        Hint(R.string.local_body)
    }
    Text(tr(R.string.about), full, textAlign = TextAlign.Center, style = type.bodySmall, color = colors.onSurfaceVariant)
}

@Composable
private fun History(vm: ExportModel) {
    var edit by remember { mutableStateOf<Record?>(null) }
    var remove by remember { mutableStateOf<Record?>(null) }
    val entries = remember(vm.search, vm.records) {
        vm.records.filter { it.name.contains(vm.search, true) || it.title.orEmpty().contains(vm.search, true) }
    }
    Column(full.padding(top = 12.dp), verticalArrangement = gaps) {
        Heading(R.string.history)
        OutlinedTextField(vm.search, { vm.search = it }, full, singleLine = true,
            shape = RoundedCornerShape(18.dp), leadingIcon = { Icon(Icons.Default.Search, null) },
            label = { Text(tr(R.string.search)) })
        Progress(vm)
        LazyColumn(verticalArrangement = gaps, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (entries.isEmpty()) item {
                Panel {
                    Text(tr(if (vm.records.isEmpty()) R.string.history_empty else R.string.no_match), style = type.titleMedium)
                    Hint(R.string.history_help)
                }
            }
            items(entries, key = { it.id }) { row ->
                Surface(onClick = { vm.open(row) }, enabled = !vm.busy, shape = radius, color = colors.surface) {
                    Column(full.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(row.name + ".json", style = type.titleMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        val locale = LocalConfiguration.current.locales[0]
                        val stamp = remember(row.date, locale) {
                            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                                .withLocale(locale).withZone(ZoneId.systemDefault()).format(Instant.parse(row.date))
                        }
                        Text(tr(R.string.count, row.count) + "  ·  " + stamp, style = type.bodySmall,
                            color = colors.onSurfaceVariant)
                        Row(full, horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { edit = row }, enabled = !vm.busy) { Text(tr(R.string.rename)) }
                            TextButton(onClick = { remove = row }, enabled = !vm.busy) {
                                Text(tr(R.string.delete), color = colors.error)
                            }
                        }
                    }
                }
            }
        }
    }
    edit?.let { row ->
        var name by remember(row) { mutableStateOf(row.name) }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(tr(R.string.rename)) },
            text = { OutlinedTextField(name, { name = it }, label = { Text(tr(R.string.file_name)) },
                supportingText = { Text(cleanName(name) + ".json") }, singleLine = true) },
            confirmButton = { TextButton(enabled = cleanName(name).isNotBlank(), onClick = {
                vm.rename(row, name); edit = null
            }) { Text(tr(R.string.rename)) } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text(tr(R.string.cancel)) } })
    }
    remove?.let { row ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text(row.name) },
            text = { Text(tr(R.string.delete_text)) }, confirmButton = {
                TextButton(onClick = { vm.remove(row); remove = null }) {
                    Text(tr(R.string.delete), color = colors.error)
                }
            }, dismissButton = { TextButton(onClick = { remove = null }) { Text(tr(R.string.cancel)) } })
    }
}

@Composable
private fun Preview(vm: ExportModel, send: (Output) -> Unit) {
    val result = vm.output ?: return
    LazyColumn(verticalArrangement = gaps, contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            Column(verticalArrangement = gaps) {
                Text(result.title ?: tr(R.string.untitled), style = type.headlineSmall, fontWeight = FontWeight.Bold)
                Text(tr(R.string.count, result.messages.size()), style = type.titleMedium, color = colors.primary)
                Hint(R.string.scope)
                if (result.warnings.isNotEmpty()) Panel(colors.errorContainer) {
                    Text(tr(R.string.partial), style = type.titleMedium, color = colors.onErrorContainer)
                    val issues = result.warnings.map {
                        when (it) {
                            "streaming" -> R.string.streaming
                            "rendered" -> R.string.rendered
                            "duplicate", "count" -> R.string.mismatch
                            else -> R.string.unreadable
                        }
                    }.distinct()
                    issues.forEach { Text(tr(it), style = type.bodyMedium, color = colors.onErrorContainer) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(vm.acknowledged, { vm.acknowledged = it }, enabled = !vm.busy)
                        Text(tr(R.string.ack), style = type.bodyMedium, color = colors.onErrorContainer)
                    }
                }
                Panel {
                    if (result.raw != null) {
                        Options(listOf(tr(R.string.standard), tr(R.string.raw)), if (vm.raw) 1 else 0, !vm.busy) {
                            vm.raw = it == 1
                        }
                        Hint(if (vm.raw) R.string.raw_info else R.string.standard_info)
                    } else { Text(tr(R.string.standard)); Hint(R.string.raw_missing) }
                    Button(onClick = { send(Output.SAVE) }, modifier = full.heightIn(min = 50.dp), enabled = vm.canOutput) {
                        Text(tr(R.string.save))
                    }
                    Row(full, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { send(Output.SHARE) }, Modifier.weight(1f), enabled = vm.canOutput) {
                            Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(R.string.share))
                        }
                        OutlinedButton(onClick = { send(Output.COPY) }, Modifier.weight(1f), enabled = vm.canOutput) {
                            Text(tr(R.string.copy))
                        }
                    }
                    Progress(vm)
                }
            }
        }
        items(result.messages.size()) { index ->
            Message(result.messages[index].asJsonObject, index + 1)
        }
    }
}

@Composable
private fun Message(m: JsonObject, order: Int) {
    val user = m.str("role") == "user"
    val count = (m.arr("images")?.size() ?: 0) + (m.arr("attachments")?.size() ?: 0)
    Panel(if (user) colors.primaryContainer else colors.surface) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(order.toString(), color = colors.primary, fontWeight = FontWeight.Bold, style = type.labelLarge)
            Text(tr(if (user) R.string.user_role else R.string.assistant_role), style = type.titleMedium)
            m.str("model")?.let { Text(it, style = type.bodySmall) }
        }
        if (count != 0) Text(tr(R.string.attachment, count), style = type.labelLarge)
        val body = m.str("content")
        if (body.isNullOrEmpty()) {
            if (count == 0) Hint(R.string.empty_message)
        } else SelectionContainer {
            Column {
                // Smaller text layouts avoid Canvas/paragraph limits without shortening the export.
                remember(body) { chunks(body) }.forEach {
                    Text(it, style = type.bodyMedium.copy(textDirection = TextDirection.Content))
                }
            }
        }
    }
}

internal fun chunks(text: String): List<String> = buildList {
    var offset = 0
    while (offset < text.length) {
        var next = minOf(text.length, offset + 5000)
        if (next < text.length && text[next].isLowSurrogate()) next--
        add(text.substring(offset, next))
        offset = next
    }
}
