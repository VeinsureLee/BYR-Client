package cn.byr.bbs.byrclient

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.net.URI
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private class FlowDraftWriter(
    private val model: ForumViewModel,
    private val generation: Int,
    private val replyId: String,
    private val editId: String,
) {
    private val lock = Mutex()
    private var revision = 0
    var error by mutableStateOf("")
        private set

    fun schedule(board: String, title: String, body: String, attachments: JSONArray) {
        val current = ++revision
        model.viewModelScope.launch {
            lock.withLock {
                if (revision != current || model.sessionEpoch.value != generation) return@withLock
                try {
                    write(board, title, body, attachments)
                    error = ""
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "保存草稿失败"
                }
            }
        }
    }

    suspend fun save(board: String, title: String, body: String, attachments: JSONArray) {
        revision++
        lock.withLock { write(board, title, body, attachments) }
        error = ""
    }

    private suspend fun write(board: String, title: String, body: String, attachments: JSONArray) {
        val draft = flowArgs("Title" to title, "Content" to body, "attachments" to attachments)
        model.call("SaveDraft", key(board).put("draft", draft))
        if (board.isNotBlank() && replyId.isEmpty() && editId.isEmpty()) {
            model.call("SaveDraft", key("").put("draft", draft))
        }
    }

    fun key(board: String) = flowArgs(
        "board" to board, "replyId" to replyId, "editId" to editId, "generation" to generation,
    )
}

@Composable
internal fun FlowCompose(route: Route, model: ForumViewModel, open: (Route) -> Unit, back: () -> Unit) {
    val replyId = route.id.takeIf { route.target == "reply" || route.target == "floor" }.orEmpty()
    val editId = route.id.takeIf { route.target == "edit" }.orEmpty()
    val epoch by model.sessionEpoch.collectAsState()
    val writer = remember(route, epoch) { FlowDraftWriter(model, epoch, replyId, editId) }
    val action = remember(route, epoch, model) { FlowAction(model.viewModelScope) }
    val resolver = LocalContext.current.contentResolver
    val navigate by rememberUpdatedState(open)
    val goBack by rememberUpdatedState(back)
    var active by remember(route, epoch) { mutableStateOf(true) }
    DisposableEffect(route, epoch) { onDispose { active = false } }

    var board by remember(route, epoch) { mutableStateOf(route.board) }
    var boardTitle by remember(route, epoch) { mutableStateOf("") }
    var title by remember(route, epoch) { mutableStateOf("") }
    var body by remember(route, epoch) { mutableStateOf(TextFieldValue("")) }
    var attachments by remember(route, epoch) { mutableStateOf(JSONArray()) }
    var removingAttachment by remember(route, epoch) { mutableStateOf<Pair<Int, JSONObject>?>(null) }
    var anonymous by remember(route, epoch) { mutableStateOf(false) }
    var signature by remember(route, epoch) { mutableStateOf(false) }
    var email by remember(route, epoch) { mutableStateOf(false) }
    var outgo by remember(route, epoch) { mutableStateOf(false) }
    var ready by remember(route, epoch) { mutableStateOf(false) }
    var restoreError by remember(route, epoch) { mutableStateOf("") }
    var loadRevision by remember(route, epoch) { mutableStateOf(0) }
    var pickingBoard by remember { mutableStateOf(false) }
    var insertLink by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var published by remember(route, epoch) { mutableStateOf(false) }
    var publicationUnknown by remember(route, epoch) { mutableStateOf(false) }
    var destination by remember(route, epoch) { mutableStateOf<Route?>(null) }
    val boardInfo = if (board.isBlank()) null else flowResource(model, "LoadBoard", flowArgs("name" to board, "size" to 1))
    val allowAttachments = (boardInfo?.data as? JSONObject)?.optBoolean("allow_attachment") == true

    LaunchedEffect(writer, loadRevision) {
        restoreError = ""
        try {
            val result = model.flowData("LoadDraft", writer.key(board)) as? JSONObject ?: JSONObject()
            if (result.optBoolean("found")) {
                val draft = result.flowObject("draft")
                title = draft.flowText("Title")
                body = TextFieldValue(draft.flowText("Content"))
                attachments = draft.optJSONArray("attachments") ?: JSONArray()
                action.notice = "已恢复本地草稿"
            } else if (editId.isNotBlank()) {
                val article = model.flowData("ReadArticle", flowArgs("board" to board, "id" to editId)) as? JSONObject
                title = article?.flowText("title").orEmpty()
                body = TextFieldValue(article?.flowText("content").orEmpty())
                attachments = article?.optJSONArray("attachment") ?: JSONArray()
            } else if (replyId.isNotBlank()) {
                title = when {
                    route.label.isBlank() -> "Re:"
                    route.label.startsWith("Re:", ignoreCase = true) -> route.label
                    else -> "Re: ${route.label}"
                }
            }
            ready = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            restoreError = failure.message ?: "读取草稿失败"
        }
    }

    fun persist() = writer.schedule(board, title, body.text, attachments)
    fun changeBody(updated: TextFieldValue) {
        val changed = body.text != updated.text
        body = updated
        if (changed) persist()
    }

    val pickAttachment = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ready && !published && board.isNotBlank() && model.sessionEpoch.value == epoch) {
            action.run {
                val file = model.stage(uri)
                try {
                    val selectedName = flowSelectedFileName(resolver, uri)
                    val result = model.flowData(
                        "UploadAttachment",
                        flowArgs("board" to board, "id" to editId, "name" to selectedName,
                            "path" to file.absolutePath, "generation" to epoch),
                    ) as? JSONObject ?: JSONObject()
                    val oldFiles = attachments.flowObjects().flatMap { it.flowObjects("file") }
                    val known = oldFiles.map { it.flowText("url") }.toMutableSet()
                    val added = result.flowObjects("file").filter {
                        val url = it.flowText("url")
                        url.isNotBlank() && known.add(url)
                    }
                    attachments = flowAttachmentGroup(oldFiles + added)
                    var updated = body.text
                    added.forEachIndexed { index, _ -> updated += "\n[upload=${oldFiles.size + index + 1}][/upload]" }
                    body = TextFieldValue(updated, TextRange(updated.length))
                    writer.save(board, title, body.text, attachments)
                    action.notice = "附件已上传"
                } finally {
                    file.delete()
                }
            }
        }
    }
    BackHandler(enabled = action.busy) {}
    FlowPage {
        if (!ready) {
            if (restoreError.isEmpty()) Text("正在加载编辑器…")
            else {
                Text(restoreError, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { loadRevision++ }) { Text("重试") }
            }
        } else {
            val editable = !action.busy && !published
            OutlinedButton(
                onClick = { pickingBoard = true },
                enabled = editable && route.board.isBlank(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("compose-board"),
            ) {
                Text(
                    boardTitle.ifBlank { board.ifBlank { "选择版面" } },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it; persist() },
                label = { Text("标题") },
                singleLine = true,
                enabled = editable,
                modifier = Modifier.fillMaxWidth().testTag("compose-title"),
            )
            OutlinedTextField(
                value = body,
                onValueChange = ::changeBody,
                label = { Text("正文") },
                minLines = 6,
                enabled = editable,
                modifier = Modifier.fillMaxWidth().testTag("compose-content"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { insertLink = true },
                    enabled = editable,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("插入链接") }
                TextButton(
                    onClick = { preview = true },
                    enabled = body.text.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("预览") }
                if (allowAttachments) {
                    TextButton(
                        onClick = { pickAttachment.launch(arrayOf("*/*")) },
                        enabled = editable,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("compose-attachment"),
                    ) { Text("选择附件") }
                }
            }
            attachments.flowObjects().flatMap { it.flowObjects("file") }.forEachIndexed { index, file ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            file.flowText("name"),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { removingAttachment = index to file }, enabled = editable) {
                            Text("删除附件", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (editId.isBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        FlowPostOption("匿名", anonymous, editable) { anonymous = it }
                        FlowPostOption("使用签名", signature, editable) { signature = it }
                        FlowPostOption("回复邮件提醒", email, editable) { email = it }
                        FlowPostOption("允许转出", outgo, editable) { outgo = it }
                    }
                }
            }
            FlowFeedback(action)
            if (writer.error.isNotEmpty()) {
                Text(writer.error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = ::persist, enabled = editable) { Text("重试保存草稿") }
            }
            if (published) {
                Button(onClick = { goBack(); destination?.let(navigate) }) { Text("查看帖子") }
            } else {
                Button(
                    onClick = {
                        action.run {
                            writer.save(board, title, body.text, attachments)
                            val post = flowArgs(
                                "Board" to board, "Title" to title, "Content" to body.text,
                                "ReplyID" to replyId, "Anonymous" to anonymous, "Signature" to signature,
                                "Email" to email, "Outgo" to outgo,
                            )
                            val result = try {
                                model.flowData(
                                    "Publish",
                                    flowArgs("post" to post, "editId" to editId, "generation" to epoch),
                                ) as? JSONObject ?: JSONObject()
                            } catch (failure: ForumException) {
                                if (failure.code == "commit_unknown") publicationUnknown = true
                                throw failure
                            }
                            published = true
                            if (route.target.isBlank()) {
                                val article = result.flowObject("article")
                                val id = article.flowText("group_id").ifBlank { article.flowText("id") }
                                destination = if (id.isEmpty()) Route("board", board = board)
                                else Route("thread", board = board, id = id)
                            }
                            val localError = result.flowText("localError")
                            if (localError.isNotBlank()) {
                                action.error = "帖子已提交。草稿清理失败。$localError"
                            } else if (active && model.sessionEpoch.value == epoch) {
                                goBack()
                                destination?.let(navigate)
                            }
                        }
                    },
                    enabled = editable && !publicationUnknown && board.isNotBlank() &&
                        title.isNotBlank() && body.text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("compose-publish"),
                ) { Text(if (editId.isBlank()) "提交帖子" else "保存修改") }
                TextButton(
                    onClick = {
                        action.run {
                            writer.save(board, title, body.text, attachments)
                            action.notice = "草稿已保存"
                        }
                    },
                    enabled = editable,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("compose-save-draft"),
                ) { Text("保存草稿") }
                if (publicationUnknown) {
                    Text("请先在版面核实是否已经提交。", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { navigate(Route("board", board = board)) }) { Text("查看版面") }
                }
            }
        }
    }
    if (pickingBoard) {
        FlowBoardPicker(model, dismiss = { pickingBoard = false }) { selected ->
            board = selected.flowText("name")
            boardTitle = selected.flowText("description")
            pickingBoard = false
            persist()
        }
    }
    if (insertLink) {
        FlowLinkEditor(dismiss = { insertLink = false }) { marker ->
            val start = body.selection.min
            val end = body.selection.max
            val updated = body.text.replaceRange(start, end, marker)
            changeBody(TextFieldValue(updated, TextRange(start + marker.length)))
            insertLink = false
        }
    }
    removingAttachment?.let { (index, file) ->
        FlowConfirm("删除附件", "从论坛删除这个附件？", dismiss = { removingAttachment = null }) {
            action.run {
                val id = runCatching { URI(file.flowText("url")).path.substringAfterLast('/') }.getOrNull()
                    ?.takeUnless { it.isBlank() || it == "." || it == ".." }
                    ?: throw IllegalArgumentException("附件地址缺少文件 ID")
                model.call("DeleteAttachment", flowArgs("board" to board, "id" to id, "generation" to epoch))
                val remaining = attachments.flowObjects().flatMap { it.flowObjects("file") }
                    .filterIndexed { position, _ -> position != index }
                attachments = flowAttachmentGroup(remaining)
                val removedMarker = index + 1
                body = TextFieldValue(uploadMarker.replace(body.text) { match ->
                    val number = match.groupValues[1].toIntOrNull()
                    when {
                        number == null || number < removedMarker -> match.value
                        number == removedMarker -> ""
                        else -> "[upload=${number - 1}][/upload]"
                    }
                })
                writer.save(board, title, body.text, attachments)
            }
        }
    }
    if (preview) {
        val plain = flowResource(model, "PlainContent", flowArgs("body" to body.text))
        AlertDialog(
            onDismissRequest = { preview = false },
            title = { Text(title.ifBlank { "正文预览" }) },
            text = {
                SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                    Text(plain.data as? String ?: body.text)
                }
            },
            confirmButton = { TextButton(onClick = { preview = false }) { Text("关闭") } },
        )
    }
}

private val uploadMarker = Regex("""\[upload=(\d+)]\[/upload]""", RegexOption.IGNORE_CASE)

private fun flowAttachmentGroup(files: List<JSONObject>): JSONArray =
    if (files.isEmpty()) JSONArray() else JSONArray().put(flowArgs("file" to JSONArray(files)))

private suspend fun flowSelectedFileName(resolver: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }?.takeIf { it.isNotBlank() } ?: "attachment"
}

@Composable
private fun FlowPostOption(label: String, value: Boolean, enabled: Boolean, set: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .toggleable(value = value, enabled = enabled, role = Role.Checkbox, onValueChange = set)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = value, onCheckedChange = null, enabled = enabled)
        Text(
            label,
            Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FlowBoardPicker(model: ForumViewModel, dismiss: () -> Unit, choose: (JSONObject) -> Unit) {
    var sections by remember { mutableStateOf(listOf<String>()) }
    val section = sections.lastOrNull()
    var filter by remember { mutableStateOf("") }
    val resource = if (section == null) flowResource(model, "LoadSections")
    else flowResource(model, "LoadSection", flowArgs("name" to section))
    val value = resource.data as? JSONObject ?: JSONObject()
    val children = value.flowObjects(if (section == null) "section" else "sub_section")
    val boards = value.flowObjects("board").filter {
        it.flowText("name").contains(filter, ignoreCase = true) ||
            it.flowText("description").contains(filter, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("选择版面") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).testTag("compose-board-picker"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (section != null) {
                    TextButton(onClick = { sections = sections.dropLast(1); filter = "" }) { Text("上一级") }
                    OutlinedTextField(filter, { filter = it }, label = { Text("筛选本分区版面") }, singleLine = true)
                }
                FlowStatus(resource, children.isEmpty() && boards.isEmpty(), "暂无版面")
                children.forEach { child ->
                    val name = child.flowText("name")
                    FlowCard(child.flowText("description").ifBlank { name }, tag = "compose-section-$name") {
                        sections = sections + name
                        filter = ""
                    }
                }
                boards.forEach { item ->
                    val name = item.flowText("name")
                    FlowCard(item.flowText("description").ifBlank { name }, name, "compose-board-$name") { choose(item) }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } },
    )
}

@Composable
private fun FlowLinkEditor(dismiss: () -> Unit, insert: (String) -> Unit) {
    var address by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("插入链接") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(address, { address = it; error = false }, label = { Text("链接地址") }, singleLine = true)
                OutlinedTextField(label, { label = it }, label = { Text("显示文字") }, singleLine = true)
                if (error) Text("请输入有效的 HTTP 或 HTTPS 地址", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        confirmButton = {
            TextButton(onClick = {
                val value = address.trim()
                val uri = runCatching { URI(value) }.getOrNull()
                if (uri == null || uri.scheme?.lowercase() !in setOf("http", "https") ||
                    uri.host.isNullOrBlank() || uri.userInfo != null || "]" in value) {
                    error = true
                } else {
                    insert("[url=$value]${label.ifBlank { value }}[/url]")
                }
            }) { Text("插入") }
        },
    )
}
