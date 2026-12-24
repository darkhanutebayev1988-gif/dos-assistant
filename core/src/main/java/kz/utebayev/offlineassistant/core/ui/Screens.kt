package kz.utebayev.offlineassistant.core.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.ScamLevel
import kz.utebayev.offlineassistant.ipc.IpcContract
import kz.utebayev.offlineassistant.core.voice.ModelCatalog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

typealias BiometricGate = (String, () -> Unit) -> Unit

private fun granted(ctx: Context, perm: String) =
    ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

fun providerName(id: String): String = when (id) {
    "openai" -> "OpenAI (ChatGPT)"
    "gemini" -> "Google Gemini"
    "anthropic" -> "Anthropic Claude"
    "xai" -> "xAI Grok"
    "deepseek" -> "DeepSeek"
    else -> id
}

/**
 * v19/v20: all screen strings follow the language chosen in Dos (voiceLang), not the phone's system language.
 * v20: LocalContext stays a ContextWrapper around the Activity (AppLang.wrapUi), so activity-result launchers,
 * lifecycle and back-press owners keep working. v19 crashed: "No ActivityResultRegistryOwner was provided".
 */
@Composable
fun AppLanguage(vm: AssistantViewModel, content: @Composable () -> Unit) {
    val lang = vm.voiceLang
    val base = LocalContext.current
    val lc = remember(lang, base) { kz.utebayev.offlineassistant.core.android.AppLang.wrapUi(base, lang) }
    val activity = remember(base) { kz.utebayev.offlineassistant.core.android.AppLang.findActivity(base) }
    val owner = activity as? androidx.activity.result.ActivityResultRegistryOwner
    if (owner != null) {
        CompositionLocalProvider(
            LocalContext provides lc,
            androidx.compose.ui.platform.LocalConfiguration provides lc.resources.configuration,
            androidx.activity.compose.LocalActivityResultRegistryOwner provides owner,
            content = content,
        )
    } else {
        CompositionLocalProvider(
            LocalContext provides lc,
            androidx.compose.ui.platform.LocalConfiguration provides lc.resources.configuration,
            content = content,
        )
    }
}

@Composable
fun MainScreen(vm: AssistantViewModel, biometric: BiometricGate) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    if (vm.assistantName == null) NameDialog(vm)
    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer, selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val engineBadge = remember(vm.whisperVersion, vm.voiceLang) { vm.voiceLang.uppercase() + " · " + vm.activeEngine().replaceFirstChar { it.uppercase() } }
    Box(Modifier.fillMaxSize().background(appBackground())) {
        Scaffold(containerColor = Color.Transparent, topBar = {
            Column {
                DosHeader(vm.assistantName ?: stringResource(R.string.app_name), stringResource(R.string.app_name), "🔒 " + engineBadge)
                StartupErrorBanner(vm)
            }
        }, bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.Face, null) },
                    label = { Text(stringResource(R.string.tab_command)) }, colors = navColors)
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.List, null) },
                    label = { Text(stringResource(R.string.tab_audit)) }, colors = navColors)
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.Settings, null) },
                    label = { Text(stringResource(R.string.tab_settings)) }, colors = navColors)
            }
        }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize().clipToBounds()) {
                when (tab) {
                    0 -> CommandScreen(vm, biometric)
                    1 -> AuditScreen(vm)
                    else -> SettingsScreen(vm, biometric)
                }
            }
        }
    }
}

@Composable
private fun StartupErrorBanner(vm: AssistantViewModel) {
    val err = vm.startupError ?: return
    val ctx = LocalContext.current
    Card(Modifier.fillMaxWidth().padding(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.startup_error_banner), style = MaterialTheme.typography.titleSmall)
            Text(err, style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("error", err))
                }) { Text(stringResource(R.string.crash_copy)) }
                TextButton(onClick = { vm.clearStartupError() }) { Text(stringResource(R.string.error_dismiss)) }
            }
        }
    }
}

/** First launch: the owner names their assistant. Cannot be dismissed without a valid name. */
@Composable
private fun NameDialog(vm: AssistantViewModel) {
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.name_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.name_dialog_text))
                OutlinedTextField(value = name, onValueChange = { name = it.take(AssistantNames.MAX_LEN); error = false },
                    singleLine = true, isError = error, label = { Text(stringResource(R.string.name_label)) })
                if (error) Text(stringResource(R.string.name_invalid), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = { if (!vm.setAssistantName(name, firstLaunch = true)) error = true }) {
                Text(stringResource(R.string.name_save))
            }
        },
    )
}

@Composable
fun CommandScreen(vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !granted(ctx, Manifest.permission.POST_NOTIFICATIONS)) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(vm.items.size) {
        vm.onItemsChanged()
        if (vm.items.isNotEmpty()) listState.animateScrollToItem(vm.items.size - 1)
    }
    var showMicRationale by remember { mutableStateOf(false) }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startListening() else Toast.makeText(ctx, R.string.mic_denied, Toast.LENGTH_LONG).show()
    }
    val onMic: () -> Unit = {
        when {
            vm.listening -> vm.stopListening()
            granted(ctx, Manifest.permission.RECORD_AUDIO) -> vm.startListening()
            else -> showMicRationale = true
        }
    }
    val waContactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.retryWaMessageAfterPermission() }
    LaunchedEffect(vm.waMsgNeedsContacts) {
        if (vm.waMsgNeedsContacts) { vm.contactsPermissionRequested(); waContactsPerm.launch(Manifest.permission.READ_CONTACTS) }
    }
    LaunchedEffect(vm.waMsgAutoConfirm) {
        val id = vm.waMsgAutoConfirm ?: return@LaunchedEffect
        val card = vm.items.firstOrNull { it.id == id } as? ChatItem.WaMsgDraft
        vm.consumeWaMsgAutoConfirm()
        if (card != null && !card.done && !card.cancelled) biometric(card.name + ": " + card.text) { vm.sendWaMsgAfterBiometric(card, true) }
    }
    LaunchedEffect(vm.listenRequested) { if (vm.listenRequested) { vm.listenRequested = false; if (!vm.listening) onMic() } }
    if (showMicRationale) {
        AlertDialog(
            onDismissRequest = { showMicRationale = false },
            title = { Text(stringResource(R.string.mic_rationale_title)) },
            text = { Text(stringResource(R.string.mic_rationale, vm.assistantName ?: "")) },
            confirmButton = { TextButton(onClick = { showMicRationale = false; micPerm.launch(Manifest.permission.RECORD_AUDIO) }) { Text(stringResource(R.string.mic_rationale_ok)) } },
            dismissButton = { TextButton(onClick = { showMicRationale = false }) { Text(stringResource(R.string.mic_rationale_cancel)) } },
        )
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = listState,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(vm.items, key = { it.id }) { item -> ChatItemView(item, vm, biometric) }
        }
        if (vm.llmThinking) {
            val label = remember(vm.replyLang) { vm.langContext(vm.replyLang).getString(R.string.llm_thinking) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🧠 " + label + "…", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.secondary)
                TextButton(onClick = { vm.cancelLlm() }) { Text(stringResource(R.string.llm_cancel_button)) }
            }
        }
        if (vm.cloudThinking) {
            var dots by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(400); dots = (dots + 1) % 4 } }
            val label = remember(vm.replyLang) { vm.langContext(vm.replyLang).getString(R.string.cloud_thinking) }
            Text("🤖 " + label + ".".repeat(dots), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                color = MaterialTheme.colorScheme.secondary)
        }
        if (vm.listening) {
            Text(stringResource(R.string.voice_listening) + if (vm.partial.isNotEmpty()) " " + vm.partial else "",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.primary)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (vm.wakeEnabled) WakeMuteControl(vm)
            BigMic(vm.listening, onMic)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), maxLines = 4,
                    shape = RoundedCornerShape(26.dp),
                    placeholder = { Text(stringResource(R.string.command_hint, vm.assistantName ?: "")) },
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = { vm.submit(input); input = "" }, enabled = input.isNotBlank(), modifier = Modifier.size(52.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        disabledContentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                    ),
                ) { Icon(Icons.Filled.Send, stringResource(R.string.command_run)) }
            }
        }
    }
}

@Composable
private fun Bubble(title: String?, text: String, color: Color, mine: Boolean = false, warn: Boolean = false) {
    val dos = LocalDos.current
    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (mine) 20.dp else 5.dp, bottomEnd = if (mine) 5.dp else 20.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 340.dp).clip(shape)
                .background(if (mine) Brush.linearGradient(listOf(dos.userStart, dos.userEnd)) else Brush.linearGradient(listOf(color, color)))
                .then(if (warn) Modifier.border(1.dp, dos.gold.copy(alpha = 0.55f), shape) else if (!mine) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), shape) else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            val fg = if (mine) dos.onUser else MaterialTheme.colorScheme.onSurface
            if (title != null) Text(title, style = MaterialTheme.typography.labelMedium, color = if (mine) Color(0xFFFFE7A8) else MaterialTheme.colorScheme.primary)
            Text(text, color = fg, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ChatItemView(item: ChatItem, vm: AssistantViewModel, biometric: BiometricGate) {
    val cs = MaterialTheme.colorScheme
    InLang(vm, vm.itemLang[item.id] ?: vm.replyLang) { ChatItemBody(item, vm, biometric) }
}

/** Renders a chat item (and its buttons) in the language of the command that produced it. v20: keeps the Activity reachable. */
@Composable
private fun InLang(vm: AssistantViewModel, lang: String, content: @Composable () -> Unit) {
    val base = LocalContext.current
    val lc = remember(lang, base) { kz.utebayev.offlineassistant.core.android.AppLang.wrapUi(base, lang) }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalContext provides lc,
        androidx.compose.ui.platform.LocalConfiguration provides lc.resources.configuration,
    ) { content() }
}

@Composable
private fun ChatItemBody(item: ChatItem, vm: AssistantViewModel, biometric: BiometricGate) {
    val cs = MaterialTheme.colorScheme
    val me = vm.assistantName ?: stringResource(R.string.app_name)
    when (item) {
        is ChatItem.Owner -> Column(horizontalAlignment = Alignment.End) {
            Bubble(stringResource(if (item.voice) R.string.from_owner_voice else R.string.from_owner), item.text, cs.primaryContainer, mine = true)
            if (item.voice && item.heard != null) SaidInstead(item.id, item.heard, vm)
        }
        is ChatItem.Info -> Column {
            Bubble(me, item.text, if (item.warning) (if (LocalDos.current.dark) Color(0xFF3B3116) else Color(0xFFFFF1D2)) else cs.surface, warn = item.warning)
            if (item.heard != null) SaidInstead(item.id, item.heard, vm)
        }
        is ChatItem.CorrectionOffer -> CorrectionOfferCard(item, vm, me)
        is ChatItem.Scam -> ScamCard(item, me)
        is ChatItem.ScamAlert -> ScamAlertCard(item, me)
        is ChatItem.PendingCloud -> PendingCloudCard(item, vm)
        is ChatItem.CloudOffer -> CloudOfferCard(item, vm, me, biometric)
        is ChatItem.CloudReply -> CloudReplyCard(item, vm)
        is ChatItem.SmsDraft -> SmsDraftCard(item, vm, biometric)
        is ChatItem.PendingCall -> CallCard(item, vm, biometric)
        is ChatItem.Incoming -> Bubble(item.msg.app, kz.utebayev.offlineassistant.core.messages.Announcement.text(item.msg.sender, item.msg.app, item.msg.text), cs.tertiaryContainer)
        is ChatItem.ReplyDraft -> ReplyDraftCard(item, vm, biometric)
        is ChatItem.CallList -> Bubble(me, item.text, cs.surfaceVariant)
        is ChatItem.CallLogPermission -> CallLogPermissionCard(item, vm)
        is ChatItem.LlmConfirm -> LlmConfirmCard(item, vm, me)
        is ChatItem.WaCall -> WaCallCard(item, vm, biometric)
        is ChatItem.TrustedAddCard -> TrustedAddCardUi(item, vm, biometric)
        is ChatItem.CallHintCard -> CallHintCardUi(item, vm)
        is ChatItem.TrustedChoices -> TrustedChoicesUi(item, vm)
        is ChatItem.WaMsgDraft -> WaMsgDraftCard(item, vm, biometric)
        is ChatItem.WaChoices -> WaChoicesCard(item, vm)
        is ChatItem.LlmChoices -> LlmChoicesCard(item, vm, me)
        is ChatItem.LearnOffer -> LearnOfferCard(item, vm, me)
    }
}

@Composable
private fun CallLogPermissionCard(item: ChatItem.CallLogPermission, vm: AssistantViewModel) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        vm.callLogPermissionResult(item, res[Manifest.permission.READ_CALL_LOG] == true)
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.calls_perm_text))
            if (!item.done) Button(onClick = {
                launcher.launch(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CONTACTS))
            }) { Text(stringResource(R.string.calls_perm_button)) }
        }
    }
}

@Composable
private fun CloudOfferCard(item: ChatItem.CloudOffer, vm: AssistantViewModel, me: String, biometric: BiometricGate) {
    val alwaysSubtitle = stringResource(R.string.biometric_subtitle_online_grant)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(me, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.fallback_offer, providerName(item.providerId)))
            if (!item.answered) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.acceptCloudOffer(item) }) { Text(stringResource(R.string.fallback_once)) }
                    OutlinedButton(onClick = { vm.declineCloudOffer(item) }) { Text(stringResource(R.string.fallback_no)) }
                }
                OutlinedButton(onClick = { biometric(alwaysSubtitle) { vm.grantOnlineAlways(item) } }) { Text(stringResource(R.string.fallback_always)) }
            }
        }
    }
}

@Composable
private fun ScamAlertCard(item: ChatItem.ScamAlert, me: String) {
    val high = item.level == ScamLevel.HIGH
    val title = stringResource(if (high) R.string.scam_alert_title_high else R.string.scam_alert_title)
    val sender = item.sender ?: stringResource(R.string.scam_unknown_sender)
    val time = remember(item.timeMs) { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(item.timeMs)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Bubble(me, "⚠️ " + title + "  ·  " + time, MaterialTheme.colorScheme.errorContainer)
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.scam_sender, sender), style = MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(stringResource(R.string.scam_sms_preview, item.body)) }
                if (item.reasons.isNotEmpty()) Text(stringResource(R.string.scam_reasons, item.reasons.joinToString(", ") { kz.utebayev.offlineassistant.core.security.ScamAlertFormat.reasonLabel(it) }))
                Text(stringResource(R.string.scam_advice), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ScamCard(item: ChatItem.Scam, me: String) {
    val v = item.verdict
    val title = when (v.level) {
        ScamLevel.HIGH -> stringResource(R.string.scam_high)
        ScamLevel.SUSPICIOUS -> stringResource(R.string.scam_suspicious)
        ScamLevel.NONE -> stringResource(R.string.scam_none)
    }
    val body = buildString {
        append(title)
        if (v.reasons.isNotEmpty()) append("\n").append(stringResource(R.string.scam_reasons, v.reasons.joinToString(", ")))
        if (v.level != ScamLevel.NONE) append("\n").append(stringResource(R.string.scam_advice))
    }
    Bubble(me, body, if (v.level == ScamLevel.NONE) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.errorContainer)
}

@Composable
private fun PendingCloudCard(item: ChatItem.PendingCloud, vm: AssistantViewModel) {
    val a = item.preview.anonymized
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.outgoing_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.outgoing_provider, providerName(item.preview.providerId)))
            Text(if (a.redactions.isEmpty()) stringResource(R.string.outgoing_none) else stringResource(R.string.outgoing_redactions, a.summary()))
            Text(stringResource(R.string.outgoing_exact), style = MaterialTheme.typography.labelMedium)
            SelectionContainer { Text(item.preview.exactText, fontFamily = FontFamily.Monospace) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.approveCloud(item) }) { Text(stringResource(R.string.outgoing_allow)) }
                OutlinedButton(onClick = { vm.denyCloud(item) }) { Text(stringResource(R.string.outgoing_deny)) }
            }
        }
    }
}

@Composable
private fun CloudReplyCard(item: ChatItem.CloudReply, vm: AssistantViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.cloud_reply_title, providerName(item.data.providerId)), style = MaterialTheme.typography.labelMedium)
            SelectionContainer { Text(item.data.text) }
            if (item.smsDraftId != null) {
                TextButton(onClick = { vm.useCloudInDraft(item) }) { Text(stringResource(R.string.cloud_fill_confirm)) }
            }
        }
    }
}

@Composable
private fun SmsDraftCard(item: ChatItem.SmsDraft, vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    var body by remember(item.draft.body) { mutableStateOf(item.draft.body) }
    var instruction by remember { mutableStateOf("") }
    val subtitle = stringResource(R.string.biometric_subtitle_sms)
    val smsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) biometric(subtitle) { vm.sendSmsAfterBiometric(item, body) }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.sms_draft_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.sms_to, item.draft.to))
            OutlinedTextField(value = body, onValueChange = { body = it }, enabled = !item.sent,
                label = { Text(stringResource(R.string.sms_body)) }, modifier = Modifier.fillMaxWidth())
            if (item.sent) {
                Text(stringResource(R.string.sms_sent))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (!granted(ctx, Manifest.permission.SEND_SMS)) smsPerm.launch(Manifest.permission.SEND_SMS)
                        else biometric(subtitle) { vm.sendSmsAfterBiometric(item, body) }
                    }, enabled = body.isNotBlank()) { Text(stringResource(R.string.sms_send)) }
                    OutlinedButton(onClick = { vm.cancelDraft(item) }) { Text(stringResource(R.string.sms_cancel)) }
                }
                OutlinedTextField(value = instruction, onValueChange = { instruction = it },
                    label = { Text(stringResource(R.string.sms_ai_instruction)) }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { vm.prepareCloud(instruction, item.id); instruction = "" }, enabled = instruction.isNotBlank()) {
                    Text(stringResource(R.string.sms_ask_cloud))
                }
            }
        }
    }
}

@Composable
private fun CallCard(item: ChatItem.PendingCall, vm: AssistantViewModel, biometric: BiometricGate) {
    val subtitle = stringResource(R.string.biometric_subtitle_call)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.call_confirm, item.display ?: item.call.number))
            if (!item.done) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { biometric(subtitle) { vm.dialAfterBiometric(item) } }) { Text(stringResource(R.string.call_button)) }
                    OutlinedButton(onClick = { vm.cancelDraft(item) }) { Text(stringResource(R.string.sms_cancel)) }
                }
            }
        }
    }
}

@Composable
fun AuditScreen(vm: AssistantViewModel) {
    val ctx = LocalContext.current
    val flow = remember { vm.audit?.dao?.observeRecent(500)?.catch { vm.reportError("audit-log read", it); emit(emptyList()) } ?: emptyFlow() }
    val entries by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    var verifyMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, tint = LocalDos.current.gold, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.audit_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = {
                scope.launch {
                    val broken = try { withContext(Dispatchers.IO) { vm.audit?.verify() } } catch (t: Exception) { vm.reportError("audit-log verify", t); -1L }
                    verifyMsg = if (broken == null) ctx.getString(R.string.audit_verified) else ctx.getString(R.string.audit_broken, broken)
                }
            }) { Text(stringResource(R.string.audit_verify)) }
        }
        verifyMsg?.let { Text(it) }
        if (entries.isEmpty()) Text(stringResource(R.string.audit_empty))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(entries, key = { it.id }) { e ->
                Card(Modifier.fillMaxWidth()) {
                    Row {
                    Box(Modifier.width(5.dp).height(52.dp).background(auditAccent(e.category)))
                    Column(Modifier.padding(10.dp)) {
                        Text("#" + e.id + "  " + fmt.format(Date(e.timestamp)) + "  " + e.category + " / " + e.event,
                            style = MaterialTheme.typography.labelMedium)
                        if (e.detail.isNotEmpty()) Text(e.detail, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(vm.assistantName ?: "") }
    var provider by remember { mutableStateOf(vm.settings.providerId) }
    var contacts by remember { mutableStateOf(vm.settings.useContactNames) }
    var scam by remember { mutableStateOf(vm.settings.scamWarnings) }
    var extra by remember { mutableStateOf(vm.settings.extraDenylist.joinToString(", ")) }
    LaunchedEffect(Unit) { vm.refreshGateway() }
    val contactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contacts = it }
    val smsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { scam = it }
    val subtitle = stringResource(R.string.biometric_subtitle_settings)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard({ Icon(Icons.Filled.Person, null) }) {
        Text(stringResource(R.string.settings_name), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = name, onValueChange = { name = it.take(AssistantNames.MAX_LEN) }, singleLine = true,
            label = { Text(stringResource(R.string.name_label)) }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.settings_name_hint), style = MaterialTheme.typography.bodySmall)

        }
        SectionCard({ Icon(Icons.Filled.Share, null) }) {
        Text(stringResource(R.string.settings_provider), style = MaterialTheme.typography.titleMedium)
        val gp = vm.gatewayProviders
        Text(if (gp == null) stringResource(R.string.settings_gateway_status_none)
            else stringResource(R.string.settings_gateway_status_ok, gp.joinToString { providerName(it) }.ifEmpty { "—" }))
        Row {
            TextButton(onClick = { vm.refreshGateway() }) { Text(stringResource(R.string.settings_refresh)) }
            TextButton(onClick = {
                val li = ctx.packageManager.getLaunchIntentForPackage(IpcContract.GATEWAY_PACKAGE)
                if (li != null) ctx.startActivity(li) else Toast.makeText(ctx, R.string.gateway_missing, Toast.LENGTH_LONG).show()
            }) { Text(stringResource(R.string.settings_open_gateway)) }
        }
        IpcContract.PROVIDERS.forEach { id ->
            Row(Modifier.fillMaxWidth().clickable { provider = id }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = provider == id, onClick = { provider = id })
                Text(providerName(id) + if (gp?.contains(id) == true) "  ✓" else "")
            }
        }

        }
        SectionCard({ Icon(Icons.Filled.Lock, null) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = contacts, onCheckedChange = { on ->
                if (on && !granted(ctx, Manifest.permission.READ_CONTACTS)) contactsPerm.launch(Manifest.permission.READ_CONTACTS) else contacts = on
            })
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.settings_contacts))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = scam, onCheckedChange = { on ->
                if (on && !granted(ctx, Manifest.permission.RECEIVE_SMS)) smsPerm.launch(Manifest.permission.RECEIVE_SMS) else scam = on
            })
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.settings_scam))
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(stringResource(R.string.settings_denylist), style = MaterialTheme.typography.titleMedium)
        Text(BankingDenylist.DEFAULT_BRANDS, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = extra, onValueChange = { extra = it }, label = { Text(stringResource(R.string.settings_denylist_extra)) },
            modifier = Modifier.fillMaxWidth())

        Button(onClick = {
            if (name.isNotBlank() && AssistantNames.normalize(name) == null) {
                Toast.makeText(ctx, R.string.name_invalid, Toast.LENGTH_LONG).show()
            } else {
                biometric(subtitle) {
                    vm.saveSettings(provider, contacts, scam, extra, name)
                    Toast.makeText(ctx, R.string.settings_saved, Toast.LENGTH_SHORT).show()
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_save)) }
        }
        SectionCard({ MicGlyph(Color.White, 22.dp) }) { VoiceSettings(vm, biometric) }
        SectionCard({ Icon(Icons.Filled.Person, null) }) { OwnerVoiceSettings(vm, biometric) }
        SectionCard({ MicGlyph(Color.White, 22.dp) }) { WhisperSettings(vm, biometric) }
        SectionCard({ Icon(Icons.Filled.Create, null) }) { DictionarySettings(vm) }
        SectionCard({ Icon(Icons.Filled.Star, null) }) { LlmSettings(vm) }
        SectionCard({ Icon(Icons.Filled.Warning, null) }) { OnlineAiGrantSettings(vm) }
        SectionCard({ Icon(Icons.Filled.Home, null) }) { AssistantEntrySettings() }
        SectionCard({ Icon(Icons.Filled.Email, null) }) { MessagingSettings(vm, biometric) }
        SectionCard({ Icon(Icons.Filled.Call, null) }) { CallAssistSettings() }
        SectionCard({ Icon(Icons.Filled.CheckCircle, null) }) { TrustedSettings(vm, biometric) }
        Text(stringResource(R.string.settings_stage), style = MaterialTheme.typography.bodySmall)
    }
}


@Composable
private fun VoiceSettings(vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    var lang by remember { mutableStateOf(vm.voiceLang) }
    var tts by remember { mutableStateOf(vm.ttsEnabled) }
    var wake by remember { mutableStateOf(vm.wakeEnabled) }
    var twoWord by remember { mutableStateOf(vm.twoWordWake) }
    var bgExec by remember { mutableStateOf(vm.backgroundExec) }
    val subtitle = stringResource(R.string.biometric_subtitle_settings)
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { wake = it }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importModelFile(uri) }
    @Suppress("UNUSED_VARIABLE") val refresh = vm.modelsVersion // recompose after install/delete
    Text(stringResource(R.string.voice_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.voice_lang), style = MaterialTheme.typography.labelLarge)
    ModelCatalog.all.forEach { m ->
        val installed = vm.isModelInstalled(m)
        val progress = vm.modelProgress[m.id]
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { lang = m.id }) {
                    RadioButton(selected = lang == m.id, onClick = { lang = m.id })
                    Text(stringResource(when (m.id) { "kk" -> R.string.lang_kk; "ru" -> R.string.lang_ru; else -> R.string.lang_en }))
                }
                Text(m.dirName + " · " + (m.bytes / 1_000_000) + " MB · " +
                    stringResource(if (installed) R.string.model_state_installed else R.string.model_state_missing),
                    style = MaterialTheme.typography.bodySmall)
                if (progress != null) Text(progress, color = MaterialTheme.colorScheme.primary)
                else Row {
                    if (!installed) OutlinedButton(onClick = { vm.downloadModel(m) }) { Text(stringResource(R.string.model_download)) }
                    else TextButton(onClick = { vm.deleteModel(m) }) { Text(stringResource(R.string.model_delete)) }
                }
            }
        }
    }
    OutlinedButton(onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.model_import_file))
    }
    vm.modelProgress["file"]?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    Text(stringResource(R.string.model_how), style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = tts, onCheckedChange = { tts = it }); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.voice_tts))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = wake, onCheckedChange = { on ->
            if (on && !granted(ctx, Manifest.permission.RECORD_AUDIO)) micPerm.launch(Manifest.permission.RECORD_AUDIO) else wake = on
        })
        Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.voice_wake, vm.assistantName ?: ""))
    }
    Text(stringResource(R.string.voice_wake_hint), style = MaterialTheme.typography.bodySmall)
    // v18: two-word wake phrase (default ON) and the phrases that are active right now
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = twoWord, onCheckedChange = { twoWord = it }); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.voice_two_word))
    }
    Text(stringResource(R.string.voice_two_word_hint, vm.assistantName ?: ""), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.voice_active_phrases, vm.wakePhrasesShown(twoWord).joinToString(" · ") { "«$it»" }),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    // v21: headless background execution toggle (ON by default)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = bgExec, onCheckedChange = { bgExec = it }); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.voice_bg_exec))
    }
    Text(stringResource(R.string.voice_bg_exec_hint), style = MaterialTheme.typography.bodySmall)
    if (vm.wakeEnabled) WakeMuteControl(vm)
    Button(onClick = {
        biometric(subtitle) {
            vm.setVoice(lang, tts, wake, twoWord, bgExec)
            Toast.makeText(ctx, R.string.settings_saved, Toast.LENGTH_SHORT).show()
        }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.voice_save)) }
}


/** v18 «1 сағат үнсіз» / «Тыңдауды қосу» quick control (shown while the background wake word is on). */
@Composable
fun WakeMuteControl(vm: AssistantViewModel) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { vm.refreshWakeMute(); now = System.currentTimeMillis(); kotlinx.coroutines.delay(15_000) } }
    val muted = kz.utebayev.offlineassistant.core.voice.WakeMute.isMuted(vm.wakeMutedUntil, now)
    val dos = LocalDos.current
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (muted) stringResource(R.string.wake_quick_muted, uiDative(kz.utebayev.offlineassistant.core.voice.WakeMute.clock(vm.wakeMutedUntil)))
            else stringResource(R.string.wake_quick_on, vm.wakePhrasesShown().firstOrNull() ?: ""),
            style = MaterialTheme.typography.labelMedium, color = if (muted) dos.gold else MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { if (muted) vm.unmuteWake() else vm.muteWake1h(); now = System.currentTimeMillis() }) {
            Text(stringResource(if (muted) R.string.wake_quick_resume else R.string.wake_quick_mute))
        }
    }
}

/** v18 «Иесінің дауысы»: enrol 4 phrases, toggle, sensitivity, test, re-record / delete. Everything stays on the phone. */
@Composable
private fun OwnerVoiceSettings(vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    val dos = LocalDos.current
    val cs = MaterialTheme.colorScheme
    val subtitle = stringResource(R.string.biometric_subtitle_voiceprint)
    var pendingMic by remember { mutableStateOf<(() -> Unit)?>(null) }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pendingMic?.invoke() else Toast.makeText(ctx, R.string.mic_denied, Toast.LENGTH_LONG).show()
        pendingMic = null
    }
    val withMic: (() -> Unit) -> Unit = { action ->
        if (granted(ctx, Manifest.permission.RECORD_AUDIO)) action() else { pendingMic = action; micPerm.launch(Manifest.permission.RECORD_AUDIO) }
    }
    Text(stringResource(R.string.owner_voice_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.owner_voice_desc, vm.assistantName ?: ""), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(if (vm.ownerVoiceEnrolled) R.string.owner_voice_enrolled else R.string.owner_voice_not_enrolled),
        style = MaterialTheme.typography.labelLarge, color = if (vm.ownerVoiceEnrolled) cs.primary else cs.onSurfaceVariant)
    if (!vm.wakeEnabled) Text(stringResource(R.string.owner_voice_needs_wake), style = MaterialTheme.typography.bodySmall, color = dos.gold)
    val step = vm.enrollStep
    if (step >= 0) {
        Text(stringResource(R.string.owner_voice_step, step + 1, vm.enrollTotal), style = MaterialTheme.typography.labelLarge, color = cs.secondary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(vm.enrollTotal) { i ->
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp))
                    .background(when { i < step -> cs.primary; i == step -> dos.gold; else -> cs.outlineVariant }))
            }
        }
        Text(stringResource(R.string.owner_voice_say, vm.enrollPhrases()[step]), style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { withMic { vm.recordEnrollStep() } }, enabled = !vm.voiceRecording) {
                Text(stringResource(if (vm.voiceRecording) R.string.owner_voice_recording else R.string.owner_voice_record))
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { vm.cancelEnroll() }, enabled = !vm.voiceRecording) { Text(stringResource(R.string.owner_voice_cancel)) }
        }
    } else {
        Button(onClick = { biometric(subtitle) { vm.startEnroll() } }, enabled = !vm.voiceRecording, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (vm.ownerVoiceEnrolled) R.string.owner_voice_rerecord else R.string.owner_voice_enroll))
        }
    }
    vm.enrollFeedback?.let { Text(it, color = if (vm.enrollFeedbackOk) cs.primary else cs.error, style = MaterialTheme.typography.bodyMedium) }
    if (vm.ownerVoiceEnrolled && step < 0) {
        HorizontalDivider(color = cs.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = vm.ownerVoiceOn, onCheckedChange = { on -> biometric(subtitle) { vm.setOwnerVoice(on, vm.ownerVoiceStrict) } })
            Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.owner_voice_toggle))
        }
        Text(stringResource(R.string.owner_voice_sens), style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf(false to R.string.owner_voice_normal, true to R.string.owner_voice_strict).forEach { (v, label) ->
                val pick = { if (vm.ownerVoiceStrict != v) biometric(subtitle) { vm.setOwnerVoice(vm.ownerVoiceOn, v) } }
                Row(Modifier.clickable { pick() }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = vm.ownerVoiceStrict == v, onClick = { pick() })
                    Text(stringResource(label)); Spacer(Modifier.width(12.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { withMic { vm.testOwnerVoice() } }, enabled = !vm.voiceRecording) {
                Text(stringResource(if (vm.voiceRecording) R.string.owner_voice_recording else R.string.owner_voice_test))
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { biometric(subtitle) { vm.deleteVoiceprint() } }, enabled = !vm.voiceRecording) {
                Text(stringResource(R.string.owner_voice_delete), color = cs.error)
            }
        }
        vm.voiceTestText?.let { Text(it, color = if (vm.voiceTestPassed == true) cs.primary else cs.error, style = MaterialTheme.typography.titleSmall) }
    }
}

/** Phase 2: Kazakh replies add the harmonized dative ending (-ға/-ге/-қа/-ке) to a name or clock time; ru/en unchanged. */
@Composable
private fun uiDative(word: String): String =
    kz.utebayev.offlineassistant.core.voice.KkHarmony.dativeArg(kz.utebayev.offlineassistant.core.android.AppLang.current(LocalContext.current), word)

@Composable
private fun ReplyDraftCard(item: ChatItem.ReplyDraft, vm: AssistantViewModel, biometric: BiometricGate) {
    var text by remember(item.id) { mutableStateOf(item.text) }
    var remember by remember(item.id) { mutableStateOf(false) }
    val subtitle = stringResource(R.string.biometric_subtitle_reply, uiDative(item.sender))
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.msg_reply_title, uiDative(item.sender), item.app), style = MaterialTheme.typography.labelMedium)
            if (item.sent) { Text(item.text); Text(stringResource(R.string.msg_reply_sent, uiDative(item.sender))) }
            else {
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth())
                if (item.needsBiometric && item.grantable) Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = remember, onCheckedChange = { remember = it }); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.msg_reply_remember, uiDative(item.sender)), style = MaterialTheme.typography.bodySmall)
                }
                Text(stringResource(if (item.needsBiometric) R.string.msg_reply_needs_fp else R.string.msg_reply_granted), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (item.needsBiometric) biometric(subtitle) { vm.sendReply(item, text, biometricPassed = true, remember = remember) }
                        else vm.sendReply(item, text, biometricPassed = false, remember = false)
                    }, enabled = text.isNotBlank()) { Text(stringResource(R.string.msg_reply_send)) }
                    OutlinedButton(onClick = { vm.cancelDraft(item) }) { Text(stringResource(R.string.mic_rationale_cancel)) }
                }
            }
        }
    }
}

@Composable
private fun OnlineAiGrantSettings(vm: AssistantViewModel) {
    val g = remember(vm.grantsVersion) { vm.onlineGrant() }
    Text(stringResource(R.string.online_grant_title), style = MaterialTheme.typography.titleSmall)
    if (g == null) Text(stringResource(R.string.online_grant_none))
    else Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.online_grant_active, SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(java.util.Date(g.grantedAtMs))), Modifier.weight(1f))
        TextButton(onClick = { vm.revokeOnlineGrant() }) { Text(stringResource(R.string.online_grant_revoke)) }
    }
    Text(stringResource(R.string.online_grant_scope), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun AssistantEntrySettings() {
    val ctx = LocalContext.current
    Text(stringResource(R.string.assist_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.assist_hint), style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = {
        val ok = runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }.isSuccess
        if (!ok) runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS)) }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.assist_open)) }
    OutlinedButton(onClick = {
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName))) }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.assist_overlay)) }
}

@Composable
private fun TrustedAddCardUi(item: ChatItem.TrustedAddCard, vm: AssistantViewModel, biometric: BiometricGate) {
    val subtitle = stringResource(R.string.biometric_subtitle_settings)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.trusted_confirm_add, item.contact.name))
            if (!item.done) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { biometric(subtitle) { vm.trustedAddAfterBiometric(item) } }) { Text(stringResource(R.string.trusted_add_button)) }
                OutlinedButton(onClick = { vm.cancelDraft(item) }) { Text(stringResource(R.string.sms_cancel)) }
            }
        }
    }
}

@Composable
private fun CallHintCardUi(item: ChatItem.CallHintCard, vm: AssistantViewModel) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.call_hint_q, item.name))
            if (!item.answered) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.answerCallHint(item, "wa") }) { Text(stringResource(R.string.call_hint_wa)) }
                Button(onClick = { vm.answerCallHint(item, "video") }) { Text(stringResource(R.string.call_hint_video)) }
                OutlinedButton(onClick = { vm.answerCallHint(item, "no") }) { Text(stringResource(R.string.call_hint_no)) }
            }
        }
    }
}

@Composable
private fun TrustedChoicesUi(item: ChatItem.TrustedChoices, vm: AssistantViewModel) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(if (item.add) R.string.trusted_choose_add else R.string.trusted_choose_remove))
            if (!item.answered) item.candidates.forEachIndexed { i, c ->
                OutlinedButton(onClick = { vm.chooseTrusted(item, i) }, modifier = Modifier.fillMaxWidth()) { Text(c.second) }
            }
        }
    }
}

@Composable
private fun TrustedSettings(vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    val subtitle = stringResource(R.string.biometric_subtitle_settings)
    @Suppress("UNUSED_VARIABLE") val v = vm.trustedVersion
    val list = vm.trustedContacts()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        if (res.resultCode == android.app.Activity.RESULT_OK && uri != null) biometric(subtitle) { vm.trustedAddPicked(uri) }
    }
    Text(stringResource(R.string.trusted_settings_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.trusted_settings_explain), style = MaterialTheme.typography.bodySmall)
    if (list.isEmpty()) Text(stringResource(R.string.trusted_none), style = MaterialTheme.typography.bodySmall)
    list.forEach { t ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.name, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.removeTrusted(t) }) { Text(stringResource(R.string.trusted_remove_button)) }
        }
    }
    OutlinedButton(onClick = {
        runCatching {
            picker.launch(android.content.Intent(android.content.Intent.ACTION_PICK, android.provider.ContactsContract.Contacts.CONTENT_URI))
        }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.trusted_add_contact)) }
}

@Composable
private fun CallAssistSettings() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(kz.utebayev.offlineassistant.core.android.DosCallAssistService.isEnabled(ctx)) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) on = kz.utebayev.offlineassistant.core.android.DosCallAssistService.isEnabled(ctx)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    Text(stringResource(R.string.a11y_settings_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.a11y_settings_explain), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(if (on) R.string.a11y_on else R.string.a11y_off), color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    OutlinedButton(onClick = {
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.a11y_open)) }
    Text(stringResource(R.string.a11y_xiaomi), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MessagingSettings(vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    var announce by remember { mutableStateOf(vm.announceEnabled) }
    var allow by remember { mutableStateOf(vm.messengerAllowlist) }
    var readText by remember { mutableStateOf(vm.announceReadText) }
    LaunchedEffect(vm.announceEnabled) { announce = vm.announceEnabled }
    LaunchedEffect(vm.announceReadText) { readText = vm.announceReadText }
    var access by remember { mutableStateOf(kz.utebayev.offlineassistant.core.messages.MessengerListener.accessGranted(ctx)) }
    val subtitle = stringResource(R.string.biometric_subtitle_settings)
    @Suppress("UNUSED_VARIABLE") val v = vm.grantsVersion
    LaunchedEffect(Unit) { access = kz.utebayev.offlineassistant.core.messages.MessengerListener.accessGranted(ctx) }
    Text(stringResource(R.string.msg_settings_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.msg_access_explain), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(if (access) R.string.msg_access_on else R.string.msg_access_off), color = if (access) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    OutlinedButton(onClick = {
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.msg_access_open)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = announce, onCheckedChange = { announce = it }); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.msg_announce))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = readText, onCheckedChange = { readText = it }, enabled = announce); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.msg_announce_text))
    }
    Text(stringResource(R.string.msg_apps), style = MaterialTheme.typography.labelLarge)
    kz.utebayev.offlineassistant.core.messages.MessengerApps.KNOWN.forEach { (pkg, label) ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { allow = if (pkg in allow) allow - pkg else allow + pkg }) {
            androidx.compose.material3.Checkbox(checked = pkg in allow, onCheckedChange = { allow = if (it) allow + pkg else allow - pkg })
            Text(label)
        }
    }
    Button(onClick = { biometric(subtitle) { vm.saveMessaging(announce, allow, readText); Toast.makeText(ctx, R.string.settings_saved, Toast.LENGTH_SHORT).show() } },
        modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.msg_save)) }
    Text(stringResource(R.string.msg_grants), style = MaterialTheme.typography.labelLarge)
    val grants = vm.activeReplyGrants()
    if (grants.isEmpty()) Text(stringResource(R.string.msg_grants_none), style = MaterialTheme.typography.bodySmall)
    grants.forEach { g ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.subject, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.revokeGrant(g) }) { Text(stringResource(R.string.msg_grant_revoke)) }
        }
    }
    Text(stringResource(R.string.xiaomi_tips), style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = {
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + ctx.packageName))) }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.xiaomi_open_app_info)) }
}

@Composable
private fun LlmConfirmCard(item: ChatItem.LlmConfirm, vm: AssistantViewModel, me: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("🧠 " + me, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.llm_confirm_q, item.label))
            if (!item.answered) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.confirmLlm(item) }) { Text(stringResource(R.string.llm_yes)) }
                OutlinedButton(onClick = { vm.declineLlm(item) }) { Text(stringResource(R.string.llm_no)) }
            }
            if (!item.answered) OutlinedButton(onClick = { vm.rejectLlm(item) }) { Text(stringResource(R.string.llm_wrong)) }
        }
    }
}

@Composable
private fun LlmChoicesCard(item: ChatItem.LlmChoices, vm: AssistantViewModel, me: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("🧠 " + me, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.llm_choose_q))
            if (!item.answered) item.labels.forEachIndexed { idx, label ->
                OutlinedButton(onClick = { vm.chooseLlm(item, idx) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
            }
        }
    }
}

@Composable
private fun LearnOfferCard(item: ChatItem.LearnOffer, vm: AssistantViewModel, me: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(me, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.llm_learn_q) + "\n«" + item.phrase + "»")
            if (!item.answered) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.answerLearn(item, true) }) { Text(stringResource(R.string.llm_learn_yes)) }
                OutlinedButton(onClick = { vm.answerLearn(item, false) }) { Text(stringResource(R.string.llm_learn_no)) }
            }
        }
    }
}

@Composable
private fun LlmSettings(vm: AssistantViewModel) {
    @Suppress("UNUSED_VARIABLE") val refresh = vm.llmVersion
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importLlmFile(uri) }
    val installed = vm.llmInstalled()
    Text(stringResource(R.string.llm_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.llm_desc), style = MaterialTheme.typography.bodySmall)
    Text(kz.utebayev.offlineassistant.ipc.IpcContract.LLM_FILE + " · " + (kz.utebayev.offlineassistant.ipc.IpcContract.LLM_BYTES / 1_000_000) + " MB · " +
        stringResource(if (installed) R.string.llm_state_installed else R.string.llm_state_missing), style = MaterialTheme.typography.bodySmall)
    if (!vm.llmSupported()) Text(stringResource(R.string.llm_unsupported), color = MaterialTheme.colorScheme.error)
    val p = vm.llmProgress
    if (p != null) Text(p, color = MaterialTheme.colorScheme.primary)
    else if (!installed) {
        Button(onClick = { vm.downloadLlm() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.llm_download)) }
        OutlinedButton(onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.llm_import_file))
        }
    } else TextButton(onClick = { vm.deleteLlm() }) { Text(stringResource(R.string.llm_delete)) }
    OutlinedButton(onClick = { vm.debugOpenWhatsApp() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.wa_debug_button)) }
    run {
        var dbgNum by remember { mutableStateOf("") }
        OutlinedTextField(value = dbgNum, onValueChange = { dbgNum = it.take(20) }, singleLine = true,
            label = { Text(stringResource(R.string.wa_debug_number)) }, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = { vm.debugOpenWhatsAppChat(dbgNum) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.wa_debug_chat_button)) }
    }
    Text(stringResource(R.string.llm_learned_title), style = MaterialTheme.typography.labelLarge)
    val list = vm.learnedList()
    if (list.isEmpty()) Text(stringResource(R.string.llm_learned_empty), style = MaterialTheme.typography.bodySmall)
    list.forEach { (k, v) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("«" + k + "» → " + v.substringAfter("\"intent\":\"").substringBefore('"'), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { vm.forgetLearned(k) }) { Text(stringResource(R.string.llm_forget)) }
        }
    }
}

@Composable
private fun WaCallCard(item: ChatItem.WaCall, vm: AssistantViewModel, biometric: BiometricGate) {
    val subtitle = stringResource(R.string.biometric_subtitle_call)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(if (item.video) R.string.wa_confirm_video else R.string.wa_confirm, item.name))
            if (!item.done) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { biometric(subtitle) { vm.waCallAfterBiometric(item) } }) { Text(stringResource(R.string.wa_button)) }
                OutlinedButton(onClick = { vm.cancelDraft(item) }) { Text(stringResource(R.string.sms_cancel)) }
            }
        }
    }
}

@Composable
private fun WaChoicesCard(item: ChatItem.WaChoices, vm: AssistantViewModel) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(if (item.guess) R.string.wa_guess_q else R.string.wa_pick_q))
            if (!item.answered) item.candidates.forEachIndexed { idx, c ->
                OutlinedButton(onClick = { vm.chooseWa(item, idx) }, modifier = Modifier.fillMaxWidth()) { Text(c.second) }
            }
            if (!item.answered) OutlinedButton(onClick = { vm.noneOfWa(item) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.wa_none)) }
        }
    }
}


/** v16 «Мен былай деп айтқан едім…»: the owner types what he really said; it runs as a normal typed command. */
@Composable
private fun SaidInstead(id: String, heard: String, vm: AssistantViewModel) {
    var open by remember(id) { mutableStateOf(false) }
    var text by remember(id) { mutableStateOf(heard) }
    var done by remember(id) { mutableStateOf(false) }
    if (done) return
    if (!open) {
        TextButton(onClick = { open = true }) { Text(stringResource(R.string.said_instead)) }
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(value = text, onValueChange = { text = it.take(200) }, modifier = Modifier.fillMaxWidth(), maxLines = 3,
            label = { Text(stringResource(R.string.said_hint)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { done = true; vm.correctVoice(heard, text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.said_run)) }
            OutlinedButton(onClick = { open = false }) { Text(stringResource(R.string.mic_rationale_cancel)) }
        }
    }
}

@Composable
private fun CorrectionOfferCard(item: ChatItem.CorrectionOffer, vm: AssistantViewModel, me: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(me, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.dict_offer_q, item.heard, item.correct))
            if (!item.answered) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.answerCorrection(item, true) }) { Text(stringResource(R.string.dict_yes)) }
                OutlinedButton(onClick = { vm.answerCorrection(item, false) }) { Text(stringResource(R.string.dict_no)) }
            }
        }
    }
}

/** v16: Vosk / Whisper / Auto, and the pinned Whisper model (download via the gateway, SHA-256 checked, or pick a file). */
@Composable
private fun WhisperSettings(vm: AssistantViewModel, biometric: BiometricGate) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val refresh = vm.whisperVersion
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importWhisperFile(uri) }
    val installed = vm.whisperInstalled()
    var mode by remember { mutableStateOf(vm.asrEngine) }
    val subtitle = stringResource(R.string.biometric_subtitle_settings)
    Text(stringResource(R.string.whisper_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.whisper_desc), style = MaterialTheme.typography.bodySmall)
    listOf("auto" to R.string.engine_auto, "whisper" to R.string.engine_whisper, "vosk" to R.string.engine_vosk).forEach { (id, label) ->
        Row(Modifier.fillMaxWidth().clickable { mode = id }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = mode == id, onClick = { mode = id })
            Text(stringResource(label))
        }
    }
    Text(stringResource(R.string.engine_now, vm.activeEngine()), style = MaterialTheme.typography.bodySmall)
    Button(onClick = {
        biometric(subtitle) { vm.setEngine(mode); Toast.makeText(ctx, R.string.settings_saved, Toast.LENGTH_SHORT).show() }
    }, enabled = mode != vm.asrEngine, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.engine_save)) }
    Text(kz.utebayev.offlineassistant.ipc.IpcContract.WHISPER_FILE + " · " + (kz.utebayev.offlineassistant.ipc.IpcContract.WHISPER_BYTES / 1_000_000) + " MB · " +
        stringResource(if (installed) R.string.llm_state_installed else R.string.llm_state_missing), style = MaterialTheme.typography.bodySmall)
    if (!vm.whisperSupported()) Text(stringResource(R.string.whisper_unsupported), color = MaterialTheme.colorScheme.error)
    val p = vm.whisperProgress
    if (p != null) Text(p, color = MaterialTheme.colorScheme.primary)
    else if (!installed) {
        Button(onClick = { vm.downloadWhisper() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.whisper_download)) }
        OutlinedButton(onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.whisper_import))
        }
    } else TextButton(onClick = { vm.deleteWhisper() }) { Text(stringResource(R.string.whisper_delete)) }
}

/** v16 «Менің сөздігім»: list / delete pairs, export and import as JSON. */
@Composable
private fun DictionarySettings(vm: AssistantViewModel) {
    @Suppress("UNUSED_VARIABLE") val refresh = vm.dictVersion
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.exportDict(uri) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importDict(uri) }
    Text(stringResource(R.string.dict_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.dict_desc), style = MaterialTheme.typography.bodySmall)
    val list = vm.dictList()
    if (list.isEmpty()) Text(stringResource(R.string.dict_empty), style = MaterialTheme.typography.bodySmall)
    list.forEach { p ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("«" + p.heard + "» → «" + p.correct + "»", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { vm.deleteDict(p.heard) }) { Text(stringResource(R.string.dict_delete)) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { exporter.launch("dos-dictionary.json") }, enabled = list.isNotEmpty()) { Text(stringResource(R.string.dict_export)) }
        OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text(stringResource(R.string.dict_import)) }
    }
}

@Composable
private fun auditAccent(category: String): Color {
    val cs = MaterialTheme.colorScheme
    return when (category.lowercase()) {
        "biometric", "security", "grant", "trusted" -> LocalDos.current.gold
        "action", "blocked", "scam" -> cs.error
        "voice", "asr", "dictionary" -> cs.tertiary
        else -> cs.primary
    }
}

@Composable
private fun WaMsgDraftCard(item: ChatItem.WaMsgDraft, vm: AssistantViewModel, biometric: BiometricGate) {
    val subtitle = item.name + ": " + item.text
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("WhatsApp → " + item.name, style = MaterialTheme.typography.labelMedium)
        Text(item.text, style = MaterialTheme.typography.bodyLarge)
        if (!item.done && !item.cancelled) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { biometric(subtitle) { vm.sendWaMsgAfterBiometric(item, true) } }) { Text(stringResource(R.string.wa_msg_confirm_btn)) }
            OutlinedButton(onClick = { vm.cancelWaMsg(item) }) { Text(stringResource(R.string.wa_msg_cancel_btn)) }
        }
    }
}
