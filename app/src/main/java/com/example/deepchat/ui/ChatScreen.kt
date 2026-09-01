@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package com.example.deepchat.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.deepchat.data.AGENT_SYSTEM_PROMPT
import com.example.deepchat.data.ChatMessage
import com.example.deepchat.data.ChatSession
import com.example.deepchat.data.ContextUsage
import com.example.deepchat.data.LlamaEngine
import com.example.deepchat.data.Presets
import com.example.deepchat.data.ProviderConfig
import com.example.deepchat.data.Role
import com.example.deepchat.data.ToolRegistry
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material.icons.filled.Lock

// ==================== 入口 ====================

@Composable
fun ChatApp(vm: ChatViewModel = viewModel(), lastCrash: String? = null) {
    DeepChatTheme {
        val state by vm.uiState.collectAsStateWithLifecycle()
        ChatScreen(
            state = state,
            onSend = vm::send,
            onStop = vm::stop,
            onNewSession = vm::newSession,
            onSwitchSession = vm::switchSession,
            onDeleteSession = vm::deleteSession,
            onDismissError = vm::dismissError,
            onSelectProvider = vm::selectProvider,
            onUpdateProvider = vm::updateProvider,
            onSetAgentMode = vm::setPermMode,
        )
        state.pendingApproval?.let { pa ->
            ApprovalDialog(pa, onApprove = { vm.approveTool(true) }, onReject = { vm.approveTool(false) })
        }
        var crashVisible by remember { mutableStateOf(lastCrash != null) }
        if (crashVisible) lastCrash?.let { CrashDialog(it, onDismiss = { crashVisible = false }) }
    }
}

// ==================== 崩溃对话框 ====================

@Composable
private fun CrashDialog(stackTrace: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                "上次运行时崩溃了",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                stackTrace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(stackTrace))
            }) { Text("复制", fontWeight = FontWeight.SemiBold) }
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
                TextButton(onClick = onDismiss) { Text("知道了") }
            }
        },
    )
}

// ==================== 主界面 ====================

@Composable
private fun ChatScreen(
    state: ChatUiState,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onNewSession: () -> Unit,
    onSwitchSession: (Long) -> Unit,
    onDeleteSession: (Long) -> Unit,
    onDismissError: () -> Unit,
    onSelectProvider: (Int) -> Unit,
    onUpdateProvider: (Int, ProviderConfig) -> Unit,
    onSetAgentMode: (String) -> Unit,
) {
    // 0 = 对话，1 = 轨迹（DSH 的 双 Tab）
    var tab by rememberSaveable { mutableStateOf(0) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }

    val sessionTitle = state.sessions
        .firstOrNull { it.id == state.currentSessionId }?.title
        ?.ifEmpty { null } ?: "DeepChat"

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            SessionDrawer(
                state = state,
                onNewSession = {
                    onNewSession()
                    tab = 0
                    scope.launch { drawerState.close() }
                },
                onSwitch = {
                    onSwitchSession(it)
                    tab = 0
                    scope.launch { drawerState.close() }
                },
                onDelete = onDeleteSession,
                onOpenSettings = { showSettings = true; scope.launch { drawerState.close() } },
            )
        },
        gesturesEnabled = drawerState.isOpen,
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // 顶部栏：标题行 + 对话/轨迹 Tab
                ChatTopBar(
                    title = sessionTitle,
                    tab = tab,
                    onTabChange = { tab = it },
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onSettingsClick = { showSettings = true },
                )

                // 提示条区域
                Column {
                    state.errorHint?.let { ErrorBanner(it, onDismissError) }
                    if (!state.ready) {
                        InfoBanner("「${state.providerLabel}」未配置 Key，点右上角设置图标填写")
                    }
                }

                // 中间内容区
                val isWelcome = state.messages.size <= 1 &&
                    state.messages.firstOrNull()?.role == Role.ASSISTANT

                if (isWelcome && tab == 0) {
                    WelcomeScreen(
                        welcomeText = state.messages.firstOrNull()?.text ?: "",
                        onSend = onSend,
                        ready = state.ready,
                        modifier = Modifier.weight(1f),
                    )
                } else if (tab == 0) {
                    DialogTab(
                        state = state,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    TrajectoryTab(
                        state = state,
                        modifier = Modifier.weight(1f),
                    )
                }

                // 底部：状态行 + 输入卡 + 统计栏
                BottomArea(
                    state = state,
                    onSend = onSend,
                    onStop = onStop,
                    enabled = state.ready,
                    onOpenSettings = { showSettings = true },
                    onAgentMode = onSetAgentMode,
                    onSelectProvider = onSelectProvider,
                    onThinkingMode = { mode ->
                        state.selectedIndex.takeIf { it in state.providers.indices }?.let { idx ->
                            onUpdateProvider(idx, state.providers[idx].copy(thinkingMode = mode))
                        }
                    },
                )
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            state = state,
            onSelect = onSelectProvider,
            onUpdate = onUpdateProvider,
            onDismiss = { showSettings = false },
        )
    }
}

// ==================== 顶部栏（标题 + 对话/轨迹 Tab）====================

@Composable
private fun ChatTopBar(
    title: String,
    tab: Int,
    onTabChange: (Int) -> Unit,
    onMenuClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onMenuClick) {
                    Icon(
                        Icons.Filled.Menu,
                        contentDescription = "菜单",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    title,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onSettingsClick) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "设置",
                        tint = DshLabelTertiary,
                    )
                }
            }
            // Tab 行：选中 = 亮字 + 主色下划线（DSH 样式）
            Row(modifier = Modifier.padding(start = 12.dp)) {
                TabLabel("对话", selected = tab == 0) { onTabChange(0) }
                TabLabel("轨迹", selected = tab == 1) { onTabChange(1) }
            }
        }
    }
}

@Composable
private fun TabLabel(text: String, selected: Boolean, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    // 下划线用 drawBehind 画在文字正下方：不会像 fillMaxWidth 那样把 Tab 撑满整行
    val density = androidx.compose.ui.platform.LocalDensity.current
    val underlineHeight = with(density) { 2.5.dp.toPx() }
    val underlinePad = with(density) { 12.dp.toPx() }
    Text(
        text,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .drawBehind {
                if (selected) {
                    drawRect(
                        color = primary,
                        topLeft = Offset(underlinePad, size.height - underlineHeight),
                        size = Size(size.width - underlinePad * 2, underlineHeight),
                    )
                }
            },
        fontSize = 15.sp,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        color = if (selected) MaterialTheme.colorScheme.onSurface else DshLabelTertiary,
    )
}

// ==================== 对话 Tab ====================

@Composable
private fun DialogTab(state: ChatUiState, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val lastText = state.messages.lastOrNull()?.text
    val expandedThinking = remember { mutableStateMapOf<Long, Boolean>() }

    // 流式输出时跟随滚动；用户往上翻了就让位（随便看历史不被拽回），滚回底部附近自动恢复。
    // 判据用 firstVisibleItemIndex（"谁在视口顶"，跟随状态下稳定等于最后一条），
    // 不能用 canScrollForward——内容一生长它就闪变 true，跟随会中途停摆
    LaunchedEffect(state.messages.size, lastText) {
        if (state.messages.isNotEmpty() &&
            listState.firstVisibleItemIndex >= state.messages.size - 2
        ) {
            kotlinx.coroutines.delay(50)
            listState.scrollToItem(state.messages.size - 1)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(items = state.messages, key = { it.id }) { message ->
            when (message.role) {
                Role.USER -> UserCard(message)
                Role.TOOL -> ToolChipRow(message)
                Role.ASSISTANT -> AssistantBlock(
                    message = message,
                    expanded = expandedThinking[message.id] == true,
                    onToggle = { expandedThinking[message.id] = !(expandedThinking[message.id] ?: false) },
                )
            }
        }
    }
}

/** 用户消息：通栏灰卡片（DSH 样式），右下角时间 */
@Composable
private fun UserCard(message: ChatMessage) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = message.text,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                lineHeight = 26.sp,
            )
        }
        if (message.createdAt > 0) {
            Text(
                formatTime(message.createdAt),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                fontSize = 11.sp,
                color = DshLabelTertiary,
                textAlign = TextAlign.End,
            )
        }
    }
}

/** 工具调用行：一行小字"Tool call · 名字 · 参数"（详情去轨迹页看） */
@Composable
private fun ToolChipRow(message: ChatMessage) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            Icons.Filled.Build,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = if (message.isError) DshToolError else DshToolOk,
        )
        Spacer(modifier = Modifier.width(7.dp))
        val argsOneLine = message.toolArgs.orEmpty()
            .replace('\n', ' ').trim()
            .take(60)
        Text(
            "Tool call · ${message.toolName.orEmpty()} · $argsOneLine",
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 助手消息：可折叠的思考块 + 正文 Markdown + 复制按钮 */
@Composable
private fun AssistantBlock(
    message: ChatMessage,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 思考折叠条（有思考内容才出现）
        message.thinking?.takeIf { it.isNotBlank() }?.let { think ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clickable(onClick = onToggle)
                    .padding(vertical = 2.dp),
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = DshThink,
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    "深度思考" + (message.durationMs?.let { "（用时 ${formatDuration(it)}）" } ?: ""),
                    fontSize = 13.sp,
                    color = DshLabelTertiary,
                )
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = DshLabelTertiary,
                )
            }
            if (expanded) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DshBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                ) {
                    Text(
                        think,
                        modifier = Modifier
                            .padding(12.dp)
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                        color = DshLabelTertiary,
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (message.text.isNotBlank()) {
            MarkdownText(
                text = message.text,
                color = MaterialTheme.colorScheme.onSurface,
            )
            // 复制按钮
            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Transparent,
                    modifier = Modifier.clickable {
                        clipboard.setText(AnnotatedString(message.text))
                        copied = true
                        android.os.Handler(android.os.Looper.getMainLooper())
                            .postDelayed({ copied = false }, 2000)
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = if (copied) MaterialTheme.colorScheme.primary else DshLabelTertiary,
                        )
                        Text(
                            if (copied) "已复制" else "复制",
                            fontSize = 11.sp,
                            color = if (copied) MaterialTheme.colorScheme.primary else DshLabelTertiary,
                        )
                    }
                }
            }
        }
    }
}

// ==================== 轨迹 Tab ====================

@Composable
private fun TrajectoryTab(state: ChatUiState, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val trajectory = remember(state.messages, state.liveSteps) {
        computeTrajectory(state.messages, state.liveSteps)
    }
    val expanded = remember { mutableStateMapOf<Long, Boolean>() }
    val lastText = (trajectory.lastOrNull() as? TrajectoryItem.Think)?.text
        ?: (trajectory.lastOrNull() as? TrajectoryItem.Answer)?.text ?: ""

    // 跟随策略同对话 Tab：用户翻上去看历史就不拽人
    LaunchedEffect(trajectory.size, lastText.length) {
        if (trajectory.isNotEmpty() &&
            listState.firstVisibleItemIndex >= trajectory.size - 2
        ) {
            kotlinx.coroutines.delay(50)
            listState.scrollToItem(trajectory.size - 1)
        }
    }

    if (trajectory.isEmpty()) {
        Column(
            modifier = modifier.fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "还没有轨迹记录",
                fontSize = 15.sp,
                color = DshLabelTertiary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "让 AI 调用一次工具，这里就会出现它的完整思考与操作过程",
                fontSize = 12.sp,
                color = DshLabelTertiary.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items = trajectory, key = { item ->
            when (item) {
                is TrajectoryItem.Turn -> -item.id
                is TrajectoryItem.Think -> item.id
                is TrajectoryItem.Tool -> item.id
                is TrajectoryItem.Answer -> item.id
            }
        }) { item ->
            when (item) {
                is TrajectoryItem.Turn -> TurnHeader(item)
                is TrajectoryItem.Think -> TrajThinkCell(
                    item = item,
                    expanded = expanded[item.id] == true,
                    onToggle = { expanded[item.id] = !(expanded[item.id] ?: false) },
                )
                is TrajectoryItem.Tool -> TrajToolCell(
                    item = item,
                    expanded = expanded[item.id] == true,
                    onToggle = { expanded[item.id] = !(expanded[item.id] ?: false) },
                )
                is TrajectoryItem.Answer -> TrajAnswerCell(
                    item = item,
                    expanded = expanded[item.id] == true,
                    onToggle = { expanded[item.id] = !(expanded[item.id] ?: false) },
                )
            }
        }
    }
}

@Composable
private fun TurnHeader(item: TrajectoryItem.Turn) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
    ) {
        Text(
            "第 ${item.index} 轮",
            fontSize = 12.sp,
            color = DshLabelTertiary,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(DshBorder),
        )
        if (item.createdAt > 0) {
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                formatTime(item.createdAt),
                fontSize = 11.sp,
                color = DshLabelTertiary,
            )
        }
    }
    Text(
        item.userText.replace('\n', ' '),
        modifier = Modifier.padding(top = 2.dp),
        fontSize = 12.sp,
        color = DshLabelTertiary.copy(alpha = 0.8f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 轨迹页骨架：图标 + 标题 + 摘要 + 右侧耗时；点开看全文 */
@Composable
private fun TrajCellScaffold(
    icon: @Composable () -> Unit,
    title: String,
    titleColor: Color,
    summary: String,
    durationMs: Long?,
    expanded: Boolean,
    onToggle: () -> Unit,
    detail: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(vertical = 4.dp),
        ) {
            icon()
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = titleColor,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                summary,
                fontSize = 13.sp,
                color = DshLabelTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            durationMs?.let {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    formatDuration(it),
                    fontSize = 11.sp,
                    color = DshLabelTertiary,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = DshLabelTertiary,
            )
        }
        if (expanded) detail()
    }
}

@Composable
private fun TrajThinkCell(item: TrajectoryItem.Think, expanded: Boolean, onToggle: () -> Unit) {
    val summary = when {
        item.running && item.text.isEmpty() -> "正在思考…"
        item.running -> item.text.takeLast(40).replace('\n', ' ') + "…"
        else -> item.text.take(80).replace('\n', ' ')
    }
    TrajCellScaffold(
        icon = {
            Icon(
                Icons.Filled.Info,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = DshThink,
            )
        },
        title = "Think",
        titleColor = DshThink,
        summary = summary,
        durationMs = if (item.running) null else item.durationMs,
        expanded = expanded,
        onToggle = onToggle,
        detail = {
            Surface(
                color = MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DshBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    item.text.ifEmpty { "（思考中…）" },
                    modifier = Modifier
                        .padding(12.dp)
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = DshLabelTertiary,
                )
            }
        },
    )
}

@Composable
private fun TrajToolCell(item: TrajectoryItem.Tool, expanded: Boolean, onToggle: () -> Unit) {
    val color = if (item.isError) DshToolError else DshToolOk
    val summary = when {
        item.running -> "执行中…"
        item.result != null -> item.result.replace('\n', ' ').take(60)
        else -> item.args.replace('\n', ' ').take(60)
    }
    TrajCellScaffold(
        icon = {
            Icon(
                Icons.Filled.Build,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = color,
            )
        },
        title = "Tool call · ${item.name}",
        titleColor = MaterialTheme.colorScheme.onSurfaceVariant,
        summary = summary,
        durationMs = if (item.running) null else item.durationMs,
        expanded = expanded,
        onToggle = onToggle,
        detail = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TrajDetailBox("参数", item.args)
                item.result?.let { TrajDetailBox("结果", it, isError = item.isError) }
            }
        },
    )
}

@Composable
private fun TrajAnswerCell(item: TrajectoryItem.Answer, expanded: Boolean, onToggle: () -> Unit) {
    val summary = item.text.replace('\n', ' ').take(60)
    val meta = buildString {
        item.durationMs?.let { append(" · ${formatDuration(it)}") }
        item.usage?.let { u ->
            if (u.outputTokens > 0) append(" · ${u.outputTokens} tok")
        }
    }
    TrajCellScaffold(
        icon = {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text("D", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        },
        title = "回答",
        titleColor = MaterialTheme.colorScheme.onSurfaceVariant,
        summary = summary,
        durationMs = null,
        expanded = expanded,
        onToggle = onToggle,
        detail = {
            Surface(
                color = MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DshBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    MarkdownText(
                        text = item.text,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (meta.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(meta.removePrefix(" · "), fontSize = 11.sp, color = DshLabelTertiary)
                    }
                }
            }
        },
    )
}

@Composable
private fun TrajDetailBox(label: String, content: String, isError: Boolean = false) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, DshBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (isError) DshToolError else DshLabelTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                content,
                modifier = Modifier
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
                fontSize = 13.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ==================== 欢迎页 ====================

@Composable
private fun WelcomeScreen(
    welcomeText: String,
    onSend: (String) -> Unit,
    ready: Boolean,
    modifier: Modifier = Modifier,
) {
    val suggestions = listOf(
        "帮我设一个早上七点的闹钟",
        "用 write_file 给我记一条备忘",
        "打开百度首页",
        "用简单的语言解释量子计算",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(modifier = Modifier.height(32.dp))

        // Logo（DSH 风格：纯色圆角方块）
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "D",
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            "DeepChat",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            letterSpacing = (-1).sp,
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            welcomeText,
            style = MaterialTheme.typography.bodyMedium,
            color = DshLabelTertiary,
            lineHeight = 22.sp,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(40.dp))

        if (ready) {
            Text(
                "试试这些",
                style = MaterialTheme.typography.labelLarge,
                color = DshLabelTertiary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                suggestions.chunked(2).forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEach { suggestion ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onSend(suggestion) },
                            ) {
                                Text(
                                    suggestion,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (row.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

// ==================== 底部：状态行 + 输入卡 + 统计栏 ====================

@Composable
private fun BottomArea(
    state: ChatUiState,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    enabled: Boolean,
    onOpenSettings: () -> Unit,
    onAgentMode: (String) -> Unit,
    onSelectProvider: (Int) -> Unit,
    onThinkingMode: (String?) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp),
    ) {
        // 状态行（DSH 的 "Deep diving..."）：生成中才出现
        if (state.isLoading) {
            StatusRow(state.statusText ?: "思考中")
            Spacer(modifier = Modifier.height(6.dp))
        }

        val provider = state.providers.getOrNull(state.selectedIndex)
        // 上下文占用估算：口径和真正发给引擎的内容一致——本地人设常驻、云端纯对话不带 system，
        // 工具说明书只在智能体模式算，消息和请求一样只取最近 20 条
        val contextUsage = remember(state.messages, state.selectedIndex, state.agentMode) {
            provider?.let { p ->
                val local = p.id == Presets.LOCAL_ONDEVICE.id
                ContextUsage.compute(
                    systemPrompt = when {
                        local -> LlamaEngine.SYSTEM_LINE
                        state.agentMode -> AGENT_SYSTEM_PROMPT
                        else -> ""
                    },
                    toolsJson = if (state.agentMode) ToolRegistry.specsJson() else "",
                    messages = state.messages.takeLast(20),
                    windowTokens = p.contextWindow,
                )
            }
        }
        InputCard(
            isStreaming = state.isLoading,
            enabled = state.ready,
            modelLabel = provider?.model.orEmpty(),
            providers = state.providers,
            selectedIndex = state.selectedIndex,
            onSelectProvider = onSelectProvider,
            permMode = state.permMode,
            onPermMode = onAgentMode,
            // 思考 chip 只对实测认 thinking.type 参数的平台显示（GLM/MiMo）
            showThinking = provider?.id == "glm" || provider?.id == "mimo",
            thinkingMode = provider?.thinkingMode,
            onThinkingMode = onThinkingMode,
            contextUsage = contextUsage,
            onOpenSettings = onOpenSettings,
            onSend = onSend,
            onStop = onStop,
        )

        // 统计栏：DSH 的一整行在手机上放不下，这里只显示摘要，点开弹窗看全量
        val metrics = remember(state.messages) { computeMetrics(state.messages) }
        if (metrics.rounds > 0 || metrics.steps > 0) {
            var showStats by remember { mutableStateOf(false) }
            Text(
                metricsShortLine(metrics),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = { showStats = true })
                    .padding(top = 6.dp, bottom = 4.dp),
                fontSize = 11.sp,
                color = DshLabelTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (showStats) {
                SessionStatsDialog(metrics, onDismiss = { showStats = false })
            }
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StatusRow(text: String) {
    val transition = rememberInfiniteTransition(label = "status")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    Text(
        text,
        modifier = Modifier
            .padding(start = 8.dp, top = 6.dp)
            .alpha(alpha),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** 上下文占用小圆环（DSH：发送键旁的圆圈）。填充比例 = 估算占用，快满时变黄、顶满变红 */
@Composable
private fun ContextRing(usage: ContextUsage.Breakdown) {
    var menu by remember { mutableStateOf(false) }
    val ringColor = when {
        usage.usedFraction >= 0.95f -> Color(0xFFFF3B30)
        usage.usedFraction >= 0.80f -> DshAmber
        else -> MaterialTheme.colorScheme.primary
    }
    Box {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clickable(onClick = { menu = true }),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(15.dp)) {
                val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(color = DshLabelTertiary.copy(alpha = 0.30f), style = stroke)
                if (usage.usedFraction > 0f) {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * usage.usedFraction,
                        useCenter = false,
                        style = stroke,
                    )
                }
            }
        }
        DropdownMenu(
            expanded = menu,
            onDismissRequest = { menu = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.width(248.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "上下文占用",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "${(usage.usedFraction * 100).toInt()}%",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ringColor,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        "${ContextUsage.formatTokens(usage.totalTokens)} / " +
                            ContextUsage.formatTokens(usage.windowTokens, approximate = false),
                        fontSize = 12.sp,
                        color = DshLabelTertiary,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { usage.usedFraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = ringColor,
                    trackColor = DshLabelTertiary.copy(alpha = 0.20f),
                )
                Spacer(modifier = Modifier.height(10.dp))
                UsageRow(Color(0xFF8E8E93), "系统提示词", usage.systemTokens)
                UsageRow(Color(0xFFAF52DE), "工具", usage.toolsTokens)
                UsageRow(Color(0xFF007AFF), "对话消息", usage.messagesTokens)
            }
        }
    }
}

/** 上下文弹窗里的一行：彩色小方块 + 名称 + 估算值。0 占用的行直接不显示 */
@Composable
private fun UsageRow(dotColor: Color, label: String, tokens: Int) {
    if (tokens <= 0) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 3.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).background(dotColor, RoundedCornerShape(2.dp)))
        Spacer(modifier = Modifier.width(7.dp))
        Text(label, fontSize = 12.sp, color = DshLabelTertiary)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            ContextUsage.formatTokens(tokens),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 本会话统计全量（点底栏摘要弹出），六项口径与 DSH 页脚一致 */
@Composable
private fun SessionStatsDialog(m: SessionMetrics, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                "本会话统计",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column {
                StatsRow("对话轮数", "${m.rounds} 轮")
                StatsRow("工具步数", "${m.steps} 步")
                StatsRow("LLM 总耗时", formatDuration(m.llmMs))
                StatsRow("工具调用耗时", formatDuration(m.toolMs))
                StatsRow("首 token 平均", formatDuration(m.firstTokenMs))
                StatsRow("解码速度", m.tokensPerSec?.let { "${it.toInt()} tok/s" } ?: "—")
                StatsRow(
                    "缓存命中",
                    m.cacheRate?.let {
                        "${(it * 100).toInt()}% · 命中 ${ContextUsage.formatTokens(m.cacheHitTokens.toInt(), approximate = false)}"
                    } ?: "—",
                )
                StatsRow(
                    "输入 token",
                    if (m.inputTokens > 0) ContextUsage.formatTokens(m.inputTokens.toInt(), approximate = false) else "—",
                )
                StatsRow(
                    "输出 token",
                    if (m.outputTokens > 0) ContextUsage.formatTokens(m.outputTokens.toInt(), approximate = false) else "—",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("好的") }
        },
    )
}

@Composable
private fun StatsRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, fontSize = 13.sp, color = DshLabelTertiary)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** DSH 大圆角输入卡：上输入下按钮行（+ / 盾牌权限 | 模型名 / 脑icon思考档 / 发送-停止圆钮） */
@Composable
private fun InputCard(
    isStreaming: Boolean,
    enabled: Boolean,
    modelLabel: String,
    providers: List<ProviderConfig>,
    selectedIndex: Int,
    onSelectProvider: (Int) -> Unit,
    permMode: String,
    onPermMode: (String) -> Unit,
    showThinking: Boolean,
    thinkingMode: String?,
    onThinkingMode: (String?) -> Unit,
    contextUsage: ContextUsage.Breakdown?,
    onOpenSettings: () -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var permMenu by remember { mutableStateOf(false) }
    var thinkMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    val agentMode = permMode
    // 思考档位归一（兼容旧值 on/off），标签走 DSH 的 低/高/最高
    val thinkingLevel = when (thinkingMode) {
        "low", "high", "max" -> thinkingMode
        "on" -> "high"
        "off" -> "low"
        else -> "high"
    }
    val thinkingLabel = when (thinkingLevel) {
        "low" -> "低"
        "max" -> "最高"
        else -> "高"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    // 硬件键盘（含模拟器、蓝牙键盘）的回车也走发送：软键盘的"发送"键
                    // 走下面的 imeAction/onSend，这里是物理回车的对等路径
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyUp && ev.key == Key.Enter &&
                            text.isNotBlank() && enabled
                        ) {
                            onSend(text)
                            text = ""
                            true
                        } else false
                    },
                placeholder = {
                    Text(
                        if (enabled) "给智能体发消息" else "请先配置 API Key",
                        color = DshLabelTertiary,
                    )
                },
                maxLines = 4,
                shape = RoundedCornerShape(20.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    // 回车键 = 发送（和微信/DeepSeek App 一致）；多行内容靠粘贴进来
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (text.isNotBlank() && enabled) {
                            onSend(text)
                            text = ""
                        }
                    },
                ),
                enabled = enabled,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                // "+"：打开模型设置
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "设置",
                        tint = DshLabelTertiary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                // 盾牌：权限四档（DSH：变更前确认/自动编辑/计划模式/完全访问）
                Box {
                    IconButton(onClick = { permMenu = true }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = "权限",
                            tint = DshAmber,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = permMenu,
                        onDismissRequest = { permMenu = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        PermMenuItem(
                            icon = Icons.Filled.Build,
                            title = "变更前确认",
                            subtitle = "改文件前先问我。",
                            selected = agentMode == "confirm",
                            onClick = { onPermMode("confirm"); permMenu = false },
                        )
                        PermMenuItem(
                            icon = Icons.Filled.Check,
                            title = "自动编辑",
                            subtitle = "自动编辑文件。",
                            selected = agentMode == "auto",
                            onClick = { onPermMode("auto"); permMenu = false },
                        )
                        PermMenuItem(
                            icon = Icons.Filled.Info,
                            title = "计划模式",
                            subtitle = "编辑前先出计划。",
                            selected = agentMode == "plan",
                            onClick = { onPermMode("plan"); permMenu = false },
                        )
                        PermMenuItem(
                            icon = Icons.Filled.Lock,
                            title = "完全访问",
                            subtitle = "减少确认次数。",
                            selected = agentMode == "full",
                            onClick = { onPermMode("full"); permMenu = false },
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // 模型名（点开展开菜单：按供应商分组、勾选当前项，选中即切不进设置页）
                Box {
                    Text(
                        (modelLabel.ifEmpty { "选择模型" }).take(20),
                        fontSize = 12.sp,
                        color = DshLabelTertiary,
                        modifier = Modifier.clickable(onClick = { modelMenu = true }),
                    )
                    DropdownMenu(
                        expanded = modelMenu,
                        onDismissRequest = { modelMenu = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                        // 不限高的话六组内容会撑到快满屏；压到约 1/3 屏，超出滚动（M3 菜单自带滚动）
                        modifier = Modifier.heightIn(max = 320.dp),
                    ) {
                        providers.forEachIndexed { idx, p ->
                            // 分组头：供应商名一行（DSH 的 DeepSeek / xiaomi-token-plan-cn 分节样式）
                            Text(
                                p.label,
                                fontSize = 11.sp,
                                color = DshLabelTertiary,
                                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp),
                            )
                            DropdownMenuItem(
                                text = { Text(p.model.ifBlank { "（未配置模型）" }, fontSize = 14.sp) },
                                trailingIcon = {
                                    if (idx == selectedIndex) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                                onClick = { onSelectProvider(idx); modelMenu = false },
                            )
                        }
                    }
                }
                // 思考级别 chip（DSH 的脑图标 低/高/最高）
                if (showThinking) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(onClick = { thinkMenu = true }),
                        ) {
                            Icon(
                                Icons.Filled.Info,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = DshLabelTertiary,
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                thinkingLabel + " ⌄",
                                fontSize = 12.sp,
                                color = DshLabelTertiary,
                            )
                        }
                        DropdownMenu(
                            expanded = thinkMenu,
                            onDismissRequest = { thinkMenu = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            listOf("low" to "低", "high" to "高", "max" to "最高").forEach { (value, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, fontSize = 14.sp) },
                                    trailingIcon = {
                                        if (thinkingLevel == value) {
                                            Icon(
                                                Icons.Filled.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    },
                                    onClick = { onThinkingMode(value); thinkMenu = false },
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                // 上下文占用圆环（DSH：发送键旁的圆圈，点开看三段占用）
                contextUsage?.let { ContextRing(it) }
                Spacer(modifier = Modifier.width(6.dp))
                // 发送 / 停止 圆钮
                if (isStreaming) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.clickable(onClick = onStop),
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(13.dp)
                                    .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(3.dp)),
                            )
                        }
                    }
                } else {
                    val canSend = text.isNotBlank() && enabled
                    Surface(
                        shape = CircleShape,
                        color = if (canSend) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.clickable(enabled = canSend) {
                            onSend(text)
                            text = ""
                        },
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.KeyboardArrowUp,
                                contentDescription = "发送",
                                modifier = Modifier.size(21.dp),
                                tint = if (canSend) Color.White else DshLabelTertiary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckMark() {
    Icon(
        Icons.Filled.Check,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
        tint = MaterialTheme.colorScheme.primary,
    )
}

/** 权限四档菜单项：图标 + 标题 + 副标题（照 DSH 样式） */
@Composable
private fun PermMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        leadingIcon = {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = DshLabelTertiary)
        },
        text = {
            Column {
                Text(title, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                Spacer(modifier = Modifier.height(1.dp))
                Text(subtitle, fontSize = 11.sp, color = DshLabelTertiary)
            }
        },
        trailingIcon = { if (selected) CheckMark() },
        onClick = onClick,
    )
}

/** 工具执行审批弹窗（变更前确认 / 计划模式） */
@Composable
private fun ApprovalDialog(
    approval: ToolApproval,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onReject,
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                if (approval.isPlan) "计划确认" else "工具执行确认",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Text(
                buildString {
                    append("AI 想调用「${approval.toolName}」\n")
                    if (approval.toolArgs.isNotBlank()) {
                        append("参数：${approval.toolArgs.replace('\n', ' ').take(120)}\n\n")
                    }
                    append(if (approval.isPlan) "批准后，本轮后续的工具调用将自动执行。" else "允许执行吗？")
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onApprove) {
                Text("批准", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onReject) { Text("拒绝", color = MaterialTheme.colorScheme.error) }
        },
    )
}

// ==================== 侧滑会话栏 ====================

@Composable
private fun SessionDrawer(
    state: ChatUiState,
    onNewSession: () -> Unit,
    onSwitch: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    ModalDrawerSheet(
        drawerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        drawerTonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部品牌区
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("D", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        "DeepChat",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        state.providerLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = DshLabelTertiary,
                    )
                }
            }

            // 新建会话按钮（DSH：灰底圆角）
            Surface(
                onClick = onNewSession,
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "新会话",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(state.sessions, key = { it.id }) { session ->
                    SessionRow(
                        session = session,
                        active = session.id == state.currentSessionId,
                        onClick = { onSwitch(session.id) },
                        onDelete = { onDelete(session.id) },
                    )
                }
            }

            // 底部设置入口
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Surface(
                onClick = onOpenSettings,
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .navigationBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                        tint = DshLabelTertiary,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        "设置",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ==================== 会话列表项 ====================

@Composable
private fun SessionRow(
    session: ChatSession,
    active: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = { showDeleteConfirm = true },
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    session.title.ifEmpty { "新会话" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    if (session.updatedAt > 0) formatTime(session.updatedAt) else "刚刚",
                    style = MaterialTheme.typography.labelSmall,
                    color = DshLabelTertiary,
                )
            }
            if (active) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    "删除会话？",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = { Text("「${session.title.ifEmpty { "新会话" }}」将被永久删除，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete()
                    showDeleteConfirm = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }
}

private fun formatTime(epochMs: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))

// ==================== 设置底部弹窗 ====================

@Composable
private fun SettingsSheet(
    state: ChatUiState,
    onSelect: (Int) -> Unit,
    onUpdate: (Int, ProviderConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editing = state.providers[state.selectedIndex]
    var baseUrl by remember(editing.id) { mutableStateOf(editing.baseUrl) }
    var model by remember(editing.id) { mutableStateOf(editing.model) }
    var apiKey by remember(editing.id) { mutableStateOf(editing.apiKey) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .background(
                            DshLabelTertiary.copy(alpha = 0.4f),
                            RoundedCornerShape(2.dp),
                        )
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    "模型设置",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "选择服务商并配置连接信息",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DshLabelTertiary,
                )
                Spacer(modifier = Modifier.height(20.dp))
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 供应商选择
            Text(
                "服务商",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.providers.forEachIndexed { i, p ->
                    val selected = i == state.selectedIndex
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(i) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelect(i) },
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    p.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                                if (p.model.isNotBlank()) {
                                    Text(
                                        p.model,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DshLabelTertiary,
                                    )
                                }
                            }
                            if (p.id.startsWith("local")) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                ) {
                                    Text(
                                        "本地",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

            // 连接配置
            Text(
                "连接配置",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("Base URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
            )

            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("模型名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
            )

            Text(
                "Key 只保存在本机，不会上传到任何服务器。",
                style = MaterialTheme.typography.bodySmall,
                color = DshLabelTertiary,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // 保存按钮
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onUpdate(
                            state.selectedIndex,
                            editing.copy(
                                baseUrl = baseUrl.trim(),
                                model = model.trim(),
                                apiKey = apiKey.trim(),
                            ),
                        )
                        onDismiss()
                    },
            ) {
                Text(
                    "保存设置",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// ==================== 横幅提示 ====================

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp,
            )
            TextButton(onClick = onDismiss) {
                Text("知道了", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun InfoBanner(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(MaterialTheme.colorScheme.secondary, CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                message,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp,
            )
        }
    }
}
