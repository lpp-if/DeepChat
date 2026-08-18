@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.deepchat.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.deepchat.data.ChatMessage
import com.example.deepchat.data.Role

/** 入口：主题 + 状态分发（没配 Key 显示引导页，配好了进聊天） */
@Composable
fun ChatApp(vm: ChatViewModel = viewModel(), lastCrash: String? = null) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    ) {
        val state by vm.uiState.collectAsStateWithLifecycle()
        // 不再用引导页挡死界面：没配 Key 也进聊天，发消息时才提示去哪补
        ChatScreen(
            state,
            onSend = vm::send,
            onStop = vm::stop,
            onClearChat = vm::clearChat,
            onDismissError = vm::dismissError,
            onSelectProvider = vm::selectProvider,
            onUpdateProvider = vm::updateProvider,
        )
        lastCrash?.let { CrashDialog(it) }
    }
}

/** 上次崩溃报告：完整堆栈可滚动查看，一键复制或分享出去喂 AI */
@Composable
private fun CrashDialog(stackTrace: String) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text("上次运行时崩溃了") },
        text = {
            Text(
                stackTrace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(stackTrace))
            }) { Text("复制") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, stackTrace)
                    }
                    context.startActivity(android.content.Intent.createChooser(intent, "分享崩溃日志"))
                }) { Text("分享") }
                TextButton(onClick = {}) { Text("知道了") }
            }
        },
    )
}

@Composable
private fun ChatScreen(
    state: ChatUiState,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onClearChat: () -> Unit,
    onDismissError: () -> Unit,
    onSelectProvider: (Int) -> Unit,
    onUpdateProvider: (Int, com.example.deepchat.data.ProviderConfig) -> Unit,
) {
    val listState = rememberLazyListState()
    val lastText = state.messages.lastOrNull()?.text
    var showSettings by remember { mutableStateOf(false) }

    // 消息条数或最后一条内容变化时滚到底部——流式输出时逐字跟随的关键
    LaunchedEffect(state.messages.size, lastText) {
        if (state.messages.isNotEmpty()) listState.scrollToItem(state.messages.size - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("DeepChat")
                        Text(
                            state.providerLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onClearChat) {
                        Icon(
                            androidx.compose.material.icons.Icons.Default.Delete,
                            contentDescription = "清空对话",
                        )
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            androidx.compose.material.icons.Icons.Default.Settings,
                            contentDescription = "设置",
                        )
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.imePadding()) {
                state.errorHint?.let { ErrorBanner(it, onDismissError) }
                if (!state.ready) {
                    InfoBanner("「${state.providerLabel}」未配置 Key，点右上角 ⚙ 去填写")
                }
                InputBar(isStreaming = state.isLoading, onSend = onSend, onStop = onStop)
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.messages, key = { it.id }) { message ->
                MessageBubble(message)
            }
            // 已发出但第一个字还没到：显示"正在思考"
            if (state.isLoading && state.messages.lastOrNull()?.role == Role.USER) {
                item(key = "thinking") { ThinkingRow() }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            state = state,
            onSelect = onSelectProvider,
            onUpdate = onUpdateProvider,
            onDismiss = { showSettings = false },
        )
    }
}

/**
 * 供应商设置对话框：上面选"用哪家"，下面编辑"这家怎么连"。
 * Key 只存进本机 SharedPreferences，不进 Git、不上传。
 */
@Composable
private fun SettingsDialog(
    state: ChatUiState,
    onSelect: (Int) -> Unit,
    onUpdate: (Int, com.example.deepchat.data.ProviderConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val editing = state.providers[state.selectedIndex]
    var baseUrl by remember(editing.id) { mutableStateOf(editing.baseUrl) }
    var model by remember(editing.id) { mutableStateOf(editing.model) }
    var apiKey by remember(editing.id) { mutableStateOf(editing.apiKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("接口设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.providers.forEachIndexed { i, p ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        RadioButton(
                            selected = i == state.selectedIndex,
                            onClick = { onSelect(i) },
                        )
                        Text(p.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Key 只存在本机，不会上传。各家模型名以平台文档为准。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onUpdate(
                    state.selectedIndex,
                    editing.copy(baseUrl = baseUrl.trim(), model = model.trim(), apiKey = apiKey.trim()),
                )
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 单条消息气泡：用户靠右主色，AI 靠左灰底 */
@Composable
private fun MessageBubble(message: ChatMessage) {
    val isUser = message.role == Role.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp,   // 气泡"小尾巴"朝向说话的人
                bottomStart = if (isUser) 16.dp else 4.dp,
            ),
        ) {
            if (isUser) {
                Text(
                    text = message.text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                // AI 回复走 Markdown 渲染：代码块、粗体、列表像样地展示
                MarkdownText(
                    text = message.text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/** "正在思考"指示：一个呼吸的小圆点 + 文字 */
@Composable
private fun ThinkingRow() {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
        label = "dotAlpha",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(6.dp),
    ) {
        Box(
            Modifier
                .size(10.dp)
                .alpha(alpha)
                .background(MaterialTheme.colorScheme.outline, CircleShape)
        )
        Text(
            "正在思考…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

/** 底部输入栏：输入框 + 发送/停止按钮（流式进行中自动变成红色停止键） */
@Composable
private fun InputBar(isStreaming: Boolean, onSend: (String) -> Unit, onStop: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Surface(tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("输入消息…") },
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
            )
            Spacer(Modifier.width(8.dp))
            if (isStreaming) {
                FilledIconButton(
                    onClick = onStop,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        androidx.compose.material.icons.Icons.Default.Close,
                        contentDescription = "停止",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                FilledIconButton(
                    onClick = {
                        onSend(text)
                        text = ""
                    },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                }
            }
        }
    }
}

/** 错误横幅：断网/超时/401 等都在这里提示，App 不崩溃 */
@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    }
}

/** 温和的信息条（区别于红色错误横幅）：提醒配置缺失，但不打断任何操作 */
@Composable
private fun InfoBanner(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            message,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
