package com.zerotrace.presentation.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.HistoryToggleOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.zerotrace.domain.model.ChatMessage
import com.zerotrace.domain.model.GroupChat
import com.zerotrace.domain.model.MessageDeliveryStatus
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PeerConnectionState
import com.zerotrace.presentation.components.StatusPill
import com.zerotrace.presentation.components.ZeroTraceTopBar
import com.zerotrace.presentation.components.formatTimestamp
import com.zerotrace.presentation.components.formatTtlLabel

// Screen 8: One-to-One Encrypted Chat Screen
@Composable
fun DirectChatScreen(
    peer: Peer?,
    messages: List<ChatMessage>,
    defaultTtlSeconds: Long,
    defaultNoHistory: Boolean,
    onBack: () -> Unit,
    onSendMessage: (body: String, ttlSeconds: Long, noHistory: Boolean) -> Unit,
    onEditMessage: (messageId: String, newBody: String) -> Unit,
    onDeleteMessage: (messageId: String) -> Unit,
    onRetryPending: () -> Unit,
    onOpenVerification: () -> Unit,
    onStartVoiceCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    onOpenFileTransfer: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var draft by remember { mutableStateOf("") }
    var ttlSeconds by remember(defaultTtlSeconds) { mutableLongStateOf(defaultTtlSeconds) }
    var noHistory by remember(defaultNoHistory) { mutableStateOf(defaultNoHistory) }
    var showTtlMenu by remember { mutableStateOf(false) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = peer?.displayAlias ?: "Encrypted Chat",
                subtitle = peer?.let {
                    when (it.connectionState) {
                        PeerConnectionState.CONNECTED_DIRECT -> "Direct E2EE • Epoch ${it.sessionEpoch}"
                        PeerConnectionState.CONNECTING -> "Establishing direct P2P handshake..."
                        PeerConnectionState.NAT_BLOCKED_UNREACHABLE -> "Unreachable (NAT/firewall)"
                        PeerConnectionState.OFFLINE -> "Offline • Local encrypted queue only"
                    }
                },
                onNavigateBack = onBack,
                actions = {
                    if (peer != null) {
                        IconButton(onClick = onStartVoiceCall, modifier = Modifier.testTag("chat_voice_call_btn")) {
                            Icon(Icons.Default.Call, contentDescription = "Start direct encrypted voice call")
                        }
                        IconButton(onClick = onStartVideoCall, modifier = Modifier.testTag("chat_video_call_btn")) {
                            Icon(Icons.Default.Videocam, contentDescription = "Start direct encrypted video call")
                        }
                        IconButton(onClick = onOpenVerification, modifier = Modifier.testTag("chat_verify_btn")) {
                            Icon(Icons.Default.Security, contentDescription = "Verify peer safety number")
                        }
                    }
                }
            )
        },
        containerColor = cs.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Strict Local-Only Offline Policy Notice Banner
            if (peer != null && peer.connectionState != PeerConnectionState.CONNECTED_DIRECT) {
                Surface(
                    color = cs.tertiaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.CloudOff, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Peer is offline. Messages stay encrypted locally and retry direct delivery when reachable — never uploaded to any server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRetryPending, modifier = Modifier.testTag("retry_pending_button")) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                }
            }

            // Ephemeral Controls Strip (Disappearing TTL + No-History Mode)
            Row(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    FilterChip(
                        selected = ttlSeconds > 0L,
                        onClick = { showTtlMenu = true },
                        label = { Text("Disappear: ${formatTtlLabel(ttlSeconds)}") },
                        leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("chat_ttl_chip")
                    )
                    DropdownMenu(expanded = showTtlMenu, onDismissRequest = { showTtlMenu = false }) {
                        listOf(0L, 30L, 300L, 3600L, 86400L).forEach { sec ->
                            DropdownMenuItem(
                                text = { Text(formatTtlLabel(sec)) },
                                onClick = {
                                    ttlSeconds = sec
                                    showTtlMenu = false
                                }
                            )
                        }
                    }
                }
                FilterChip(
                    selected = noHistory,
                    onClick = { noHistory = !noHistory },
                    label = { Text(if (noHistory) "No-History ON" else "No-History") },
                    leadingIcon = { Icon(Icons.Default.HistoryToggleOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("chat_no_history_chip")
                )
            }

            // Messages Stream
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        StatusPill(
                            text = "AES-256-GCM • ECDH RATCHET • LOCAL ONLY",
                            color = cs.primary,
                            containerColor = cs.primaryContainer,
                            icon = Icons.Default.Lock
                        )
                    }
                }
                items(messages, key = { it.id }) { msg ->
                    MessageBubble(
                        message = msg,
                        showSenderName = false,
                        onRequestEdit = { if (msg.isOutgoing && !msg.isDeleted) editingMessage = msg },
                        onRequestDelete = { if (!msg.isDeleted) onDeleteMessage(msg.id) }
                    )
                }
            }

            // Composer Bar
            ChatComposerBar(
                draft = draft,
                onDraftChange = { draft = it },
                enabled = peer != null && !peer.isBlocked,
                placeholder = if (peer?.isBlocked == true) "Peer is blocked" else "Write an encrypted message...",
                onAttachClick = onOpenFileTransfer,
                onSend = {
                    val toSend = draft
                    draft = ""
                    onSendMessage(toSend, ttlSeconds, noHistory)
                }
            )
        }
    }

    editingMessage?.let { msg ->
        EditMessageDialog(
            initialBody = msg.body,
            onDismiss = { editingMessage = null },
            onSave = { updated ->
                editingMessage = null
                onEditMessage(msg.id, updated)
            }
        )
    }
}

// Screen 9: Encrypted Group Chat Screen
@Composable
fun GroupChatScreen(
    group: GroupChat?,
    allPeers: List<Peer>,
    localPeerId: String?,
    messages: List<ChatMessage>,
    defaultNoHistory: Boolean,
    onBack: () -> Unit,
    onSendGroupMessage: (body: String, ttlSeconds: Long, noHistory: Boolean) -> Unit,
    onDeleteGroupMessage: (messageId: String) -> Unit,
    onAddMember: (String) -> Unit,
    onRemoveMemberAndRekey: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var draft by remember { mutableStateOf("") }
    var ttlSeconds by remember(group?.defaultTtlSeconds) { mutableLongStateOf(group?.defaultTtlSeconds ?: 0L) }
    var noHistory by remember(defaultNoHistory) { mutableStateOf(defaultNoHistory) }
    var showTtlMenu by remember { mutableStateOf(false) }
    var showMembersDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = group?.name ?: "Encrypted Group",
                subtitle = group?.let { "${it.memberPeerIds.size} members • Epoch ${it.keyEpoch} (${it.keyFingerprint})" },
                onNavigateBack = onBack,
                actions = {
                    if (group != null) {
                        IconButton(
                            onClick = { showMembersDialog = true },
                            modifier = Modifier.testTag("group_members_button")
                        ) {
                            Icon(Icons.Default.Group, contentDescription = "Manage group members and key rotation")
                        }
                    }
                }
            )
        },
        containerColor = cs.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Ephemeral Controls Strip (Disappearing TTL + No-History Mode)
            Row(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    FilterChip(
                        selected = ttlSeconds > 0L,
                        onClick = { showTtlMenu = true },
                        label = { Text("Disappear: ${formatTtlLabel(ttlSeconds)}") },
                        leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("group_ttl_chip")
                    )
                    DropdownMenu(expanded = showTtlMenu, onDismissRequest = { showTtlMenu = false }) {
                        listOf(0L, 30L, 300L, 3600L, 86400L).forEach { sec ->
                            DropdownMenuItem(
                                text = { Text(formatTtlLabel(sec)) },
                                onClick = {
                                    ttlSeconds = sec
                                    showTtlMenu = false
                                }
                            )
                        }
                    }
                }
                FilterChip(
                    selected = noHistory,
                    onClick = { noHistory = !noHistory },
                    label = { Text(if (noHistory) "No-History ON" else "No-History") },
                    leadingIcon = { Icon(Icons.Default.HistoryToggleOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("group_no_history_chip")
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (group != null) {
                    item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            StatusPill(
                                text = "GROUP KEY EPOCH ${group.keyEpoch} • REKEYS ON REMOVAL",
                                color = cs.secondary,
                                containerColor = cs.secondaryContainer,
                                icon = Icons.Default.Lock
                            )
                        }
                    }
                }
                items(messages, key = { it.id }) { msg ->
                    MessageBubble(
                        message = msg,
                        showSenderName = !msg.isOutgoing,
                        onRequestEdit = {},
                        onRequestDelete = { if (!msg.isDeleted) onDeleteGroupMessage(msg.id) }
                    )
                }
            }

            ChatComposerBar(
                draft = draft,
                onDraftChange = { draft = it },
                enabled = group != null,
                placeholder = "Encrypted group message (Epoch ${group?.keyEpoch ?: 1})...",
                onAttachClick = null,
                onSend = {
                    val toSend = draft
                    draft = ""
                    onSendGroupMessage(toSend, ttlSeconds, noHistory)
                }
            )
        }
    }

    if (showMembersDialog && group != null) {
        GroupMembersDialog(
            group = group,
            allPeers = allPeers.filterNot { it.isBlocked },
            localPeerId = localPeerId,
            onDismiss = { showMembersDialog = false },
            onAddMember = onAddMember,
            onRemoveMember = onRemoveMemberAndRekey
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    showSenderName: Boolean,
    onRequestEdit: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var showMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isOutgoing) Alignment.End else Alignment.Start
    ) {
        Box {
            Surface(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .combinedClickable(
                        onClick = { if (!message.isDeleted) showMenu = true },
                        onLongClick = { if (!message.isDeleted) showMenu = true }
                    ),
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = if (message.isOutgoing) 16.dp else 4.dp,
                    bottomEnd = if (message.isOutgoing) 4.dp else 16.dp
                ),
                color = if (message.isOutgoing) cs.primaryContainer else cs.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (message.isOutgoing) cs.primary.copy(alpha = 0.45f) else cs.outline
                )
            ) {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    if (showSenderName) {
                        Text(
                            text = message.senderAlias,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.secondary
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        text = message.body,
                        style = MaterialTheme.typography.bodyLarge,
                        fontStyle = if (message.isDeleted) FontStyle.Italic else FontStyle.Normal,
                        color = if (message.isDeleted) cs.onSurfaceVariant else cs.onSurface
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTimestamp(message.timestampMillis),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                        if (message.isEdited) {
                            Text("edited", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                        if (message.expiresAtMillis != null) {
                            Icon(
                                Icons.Default.Timer,
                                contentDescription = "Temporary message",
                                tint = cs.tertiary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        if (message.isOutgoing) {
                            val (icon, label, tint) = when (message.deliveryStatus) {
                                MessageDeliveryStatus.PENDING_LOCAL -> Triple(Icons.Default.Schedule, "Pending local", cs.tertiary)
                                MessageDeliveryStatus.SENT_DIRECT -> Triple(Icons.Default.Done, "Sent", cs.secondary)
                                MessageDeliveryStatus.DELIVERED -> Triple(Icons.Default.DoneAll, "Delivered", cs.primary)
                                MessageDeliveryStatus.FAILED_UNREACHABLE -> Triple(Icons.Default.CloudOff, "Unreachable", cs.error)
                            }
                            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(13.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
                        }
                    }
                }
            }

            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                if (message.isOutgoing && !message.isGroup) {
                    DropdownMenuItem(
                        text = { Text("Edit Message") },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onRequestEdit()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Delete Message") },
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onRequestDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun ChatComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    enabled: Boolean,
    placeholder: String,
    onAttachClick: (() -> Unit)?,
    onSend: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (onAttachClick != null) {
                IconButton(
                    onClick = onAttachClick,
                    enabled = enabled,
                    modifier = Modifier.testTag("chat_attach_file_button")
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Send encrypted P2P file", tint = cs.secondary)
                }
            }
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                enabled = enabled,
                placeholder = { Text(placeholder) },
                maxLines = 4,
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_message_input")
            )
            IconButton(
                onClick = onSend,
                enabled = enabled && draft.isNotBlank(),
                modifier = Modifier.testTag("chat_send_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send encrypted message",
                    tint = if (enabled && draft.isNotBlank()) cs.primary else cs.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EditMessageDialog(
    initialBody: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialBody) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Message") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onSave(text) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun GroupMembersDialog(
    group: GroupChat,
    allPeers: List<Peer>,
    localPeerId: String?,
    onDismiss: () -> Unit,
    onAddMember: (String) -> Unit,
    onRemoveMember: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val nonMembers = allPeers.filter { it.peerId !in group.memberPeerIds }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Members • Epoch ${group.keyEpoch}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Removing a member immediately generates a fresh 256-bit group key (Epoch ${group.keyEpoch + 1}) and distributes it only to remaining members.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                group.memberPeerIds.forEach { memberId ->
                    val label = if (memberId == localPeerId) {
                        "You (Local Device)"
                    } else {
                        allPeers.firstOrNull { it.peerId == memberId }?.displayAlias ?: memberId.take(14)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        if (memberId != localPeerId) {
                            IconButton(
                                onClick = { onRemoveMember(memberId) },
                                modifier = Modifier.testTag("remove_group_member_$memberId")
                            ) {
                                Icon(Icons.Default.PersonRemove, contentDescription = "Remove member and rotate group key", tint = cs.error)
                            }
                        }
                    }
                }
                if (nonMembers.isNotEmpty()) {
                    Text("Add Peer", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                    nonMembers.forEach { peer ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(peer.displayAlias, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onAddMember(peer.peerId) }) {
                                Icon(Icons.Default.PersonAdd, contentDescription = "Add peer to group", tint = cs.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
