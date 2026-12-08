package cn.byr.bbs.byrclient

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import kotlin.math.abs

/**
 * DeepSeek-style rounded bottom composer: optional quoted floor/user preview,
 * concise 1-line placeholder input, model picker & web search pills beside Send,
 * and upward-drag gesture on the root Search tab to summon the bottom nav bar.
 */
@Composable
internal fun AgentComposerCard(
    embedded: Boolean,
    configured: Boolean,
    streaming: Boolean,
    inputText: String,
    onInputChange: (String) -> Unit,
    pendingQuote: FloorQuotePayload?,
    onClearQuote: () -> Unit,
    providers: List<JSONObject>,
    effectiveProviderId: String,
    effectiveProviderLabel: String,
    onSelectProvider: (String) -> Unit,
    webSearchOn: Boolean,
    onToggleWebSearch: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    open: (Route) -> Unit,
) {
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchBottomNav = LocalSearchBottomNav.current
    var providerMenuOpen by remember { mutableStateOf(false) }

    val composerNavGesture = if (embedded && searchBottomNav != null) {
        Modifier.pointerInput(searchBottomNav) {
            val slop = viewConfiguration.touchSlop
            val triggerPx = with(density) { 24.dp.toPx() }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var travelX = 0f
                var travelY = 0f
                var last = down.position
                var claimed = false
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Main)
                    if (ev.changes.size != 1) break
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) {
                        if (claimed) ch.consume()
                        break
                    }
                    travelX += ch.position.x - last.x
                    travelY += ch.position.y - last.y
                    last = ch.position
                    if (!claimed && abs(travelY) > slop && abs(travelY) > abs(travelX) * 1.2f) {
                        if (travelY < -triggerPx) {
                            ch.consume()
                            claimed = true
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            searchBottomNav.reveal()
                        } else if (travelY > triggerPx && searchBottomNav.isVisible()) {
                            ch.consume()
                            claimed = true
                            searchBottomNav.hide()
                        }
                    } else if (claimed) {
                        ch.consume()
                    }
                }
            }
        }
    } else Modifier

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().then(composerNavGesture).testTag("ai-composer-card"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (embedded && searchBottomNav != null) {
                Box(Modifier.fillMaxWidth().padding(top = 5.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .width(30.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                }
            }
            Surface(
                color = LocalForumColors.current.subtleSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (pendingQuote != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().testTag("ai-pending-quote"),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    val header = if (pendingQuote.kind == "user") {
                                        val uid = pendingQuote.userId.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty()
                                        "引用用户：${pendingQuote.author.ifBlank { pendingQuote.userId }}$uid"
                                    } else {
                                        "引用 #${pendingQuote.position} ${pendingQuote.author.ifBlank { "匿名" }} · ${pendingQuote.threadTitle}"
                                    }
                                    Text(
                                        header,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        pendingQuote.content.replace("\n", " "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = onClearQuote,
                                    modifier = Modifier.size(36.dp).testTag("ai-clear-quote"),
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "取消引用", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    val shortPlaceholder = when {
                        !configured -> "请先配置 API Key"
                        pendingQuote != null -> "针对引用内容提问…"
                        else -> "向 AI 提问…"
                    }
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (inputText.isEmpty()) {
                            Text(
                                shortPlaceholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = inputText,
                            onValueChange = onInputChange,
                            enabled = !streaming,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp).testTag("ai-input"),
                        )
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (configured) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.errorContainer,
                                border = BorderStroke(
                                    1.dp,
                                    if (configured) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.error,
                                ),
                                modifier = Modifier.heightIn(min = 34.dp)
                                    .testTag("ai-provider-chip")
                                    .clickable { providerMenuOpen = true },
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        if (configured) effectiveProviderLabel else "配置 Key",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = if (configured) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onErrorContainer,
                                        maxLines = 1,
                                    )
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = "选择模型",
                                        modifier = Modifier.size(16.dp),
                                        tint = if (configured) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                            DropdownMenu(expanded = providerMenuOpen, onDismissRequest = { providerMenuOpen = false }) {
                                providers.forEach { item ->
                                    val id = item.optString("id")
                                    val hasKey = item.optBoolean("hasKey")
                                    val name = item.optString("name")
                                    val m = item.optString("model")
                                    DropdownMenuItem(
                                        text = { Text(if (hasKey) "$name · $m" else "$name（未配置）") },
                                        leadingIcon = if (id == effectiveProviderId && hasKey) ({
                                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }) else null,
                                        enabled = hasKey,
                                        onClick = {
                                            providerMenuOpen = false
                                            onSelectProvider(id)
                                        },
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("记忆与偏好设置") },
                                    onClick = {
                                        providerMenuOpen = false
                                        open(Route("aiMemory", "AI 记忆与偏好"))
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("API Key 与模型设置") },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        providerMenuOpen = false
                                        open(Route("aiSettings", "AI 模型与 API Key"))
                                    },
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (webSearchOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (webSearchOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.heightIn(min = 34.dp)
                                .testTag("ai-web-toggle")
                                .clickable(onClick = onToggleWebSearch),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (webSearchOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "联网搜索",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (webSearchOn) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (webSearchOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        if (streaming) {
                            FilledIconButton(
                                onClick = onStop,
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                                modifier = Modifier.size(38.dp).testTag("ai-stop"),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "停止生成", modifier = Modifier.size(18.dp))
                            }
                        } else {
                            FilledIconButton(
                                onClick = onSend,
                                enabled = inputText.isNotBlank(),
                                modifier = Modifier.size(38.dp).testTag("ai-send"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
