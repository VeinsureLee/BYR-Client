package cn.byr.bbs.byrclient

import android.app.Application
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import portable.Bridge
import portable.CredentialStorage
import portable.Portable
import portable.StreamListener
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class ForumException(val code: String, message: String) : Exception(message)

internal data class FloorQuotePayload(
    val kind: String = "floor", // "floor" | "user"
    val userId: String = "",
    val board: String = "",
    val boardTitle: String = "",
    val threadId: String = "",
    val threadTitle: String = "",
    val floorId: String = "",
    val position: Int = 0,
    val author: String = "",
    val postTime: String = "",
    val content: String = "",
    val threadUrl: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind)
        .put("userId", userId)
        .put("board", board)
        .put("boardTitle", boardTitle)
        .put("threadId", threadId)
        .put("threadTitle", threadTitle)
        .put("floorId", floorId)
        .put("position", position)
        .put("author", author)
        .put("postTime", postTime)
        .put("content", content)
        .put("threadUrl", threadUrl)
}

internal data class ProfileBoardBatch(
    val key: String,
    val board: String,
    val boardTitle: String,
    val page: Int,
    val totalPages: Int,
    val articles: List<JSONObject>,
)

internal data class ProfilePostsSnapshot(
    val user: JSONObject? = null,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
    val started: Boolean = false,
    val cursor: Int = 0,
    val boardPage: Int = 1,
    val hasMore: Boolean = true,
    val scanned: Int = 0,
    val totalBoards: Int = 0,
    val checkingBoard: String = "",
    val updatedAt: Long = 0L,
    val batches: List<ProfileBoardBatch> = emptyList(),
)

internal class ForumViewModel(application: Application) : AndroidViewModel(application) {
    private val workers = Executors.newFixedThreadPool(6)
    private val mediaWorkers = Executors.newFixedThreadPool(4)
    private val priorityMediaWorkers = Executors.newCachedThreadPool()
    private val aiWorkers = Executors.newCachedThreadPool()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val stateDir = File(application.filesDir, "BYR-Client").apply { mkdirs() }
    private val mediaDir = File(stateDir, "media").apply { mkdirs() }
    @Volatile private var bridge: Bridge? = null

    private val _connection = MutableStateFlow(Connection())
    val connection = _connection.asStateFlow()
    private val _username = MutableStateFlow("")
    val username = _username.asStateFlow()
    private val _sessionEpoch = MutableStateFlow(0)
    val sessionEpoch = _sessionEpoch.asStateFlow()
    private val _preferences = MutableStateFlow(JSONObject())
    val preferences = _preferences.asStateFlow()
    private val _aiSettings = MutableStateFlow(JSONObject())
    val aiSettings = _aiSettings.asStateFlow()
    private val _clientUpdate = MutableStateFlow(ClientUpdateState())
    val clientUpdate = _clientUpdate.asStateFlow()
    private var checkedClientUpdate = false

    // Cache survives recomposition but is scoped by session generation and
    // cleared whenever the account changes.
    internal val readingCache = ReadingCache()
    private val stagedQuotes = LinkedHashMap<String, FloorQuotePayload>()
    private val profilePostsCache = LinkedHashMap<String, ProfilePostsSnapshot>()
    private val inFlightAssets = HashMap<String, CompletableDeferred<File>>()

    internal val aiSessions: AiSessionStore = AiSessionStore(
        scope = viewModelScope,
        callApi = ::call,
        streamApi = ::streamCall,
        currentEpoch = { _sessionEpoch.value },
        onProviderUsed = ::markAIProviderUsedLocally,
    )

    fun getProfilePostsSnapshot(epoch: Int, key: String): ProfilePostsSnapshot? =
        synchronized(profilePostsCache) { profilePostsCache["$epoch:$key"] }

    fun putProfilePostsSnapshot(epoch: Int, key: String, snapshot: ProfilePostsSnapshot) {
        synchronized(profilePostsCache) {
            profilePostsCache["$epoch:$key"] = snapshot
            while (profilePostsCache.size > 16) {
                val first = profilePostsCache.keys.iterator().next()
                profilePostsCache.remove(first)
            }
        }
    }

    fun clearProfilePostsSnapshot(epoch: Int, key: String) {
        synchronized(profilePostsCache) {
            profilePostsCache.remove("$epoch:$key")
        }
    }

    fun stageFloorQuote(quote: FloorQuotePayload): String {
        val id = UUID.randomUUID().toString().substring(0, 8)
        synchronized(stagedQuotes) {
            stagedQuotes[id] = quote
            while (stagedQuotes.size > 16) {
                val first = stagedQuotes.keys.iterator().next()
                stagedQuotes.remove(first)
            }
        }
        return id
    }

    fun peekFloorQuote(id: String): FloorQuotePayload? = synchronized(stagedQuotes) { stagedQuotes[id] }

    data class Connection(val ready: Boolean = false, val error: String = "")

    init {
        restore()
    }

    fun restore() {
        if (_connection.value.ready) return
        _connection.value = Connection()
        viewModelScope.launch {
            try {
                if (bridge == null) {
                    bridge = withContext(Dispatchers.IO) {
                        Portable.openWithAI(
                            BuildConfig.FORUM_BASE_URL,
                            stateDir.absolutePath,
                            CredentialVault(getApplication(), "forum-session.aes", "byr-forum-session", File(stateDir, "session.json")),
                            CredentialVault(getApplication(), "ai-secrets.aes", "byr-ai-secrets", null),
                        )
                    }
                }
                call("Restore")
                refreshSession()
                refreshPreferences()
                refreshAISettings()
                _connection.value = Connection(ready = true)
                checkForClientUpdate()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = if (error is ForumException) error.message.orEmpty() else "无法打开论坛状态，请重试"
                _connection.value = Connection(error = message)
            }
        }
    }

    suspend fun refreshSession() {
        val session = call("SessionInfo").getJSONObject("data")
        val generation = session.optInt("Generation")
        if (generation != _sessionEpoch.value) {
            readingCache.clear()
            aiSessions.resetForAccountSwitch()
            synchronized(stagedQuotes) { stagedQuotes.clear() }
            synchronized(profilePostsCache) { profilePostsCache.clear() }
            synchronized(inFlightAssets) { inFlightAssets.clear() }
        }
        _sessionEpoch.value = generation
        _username.value = if (session.optBoolean("Authenticated")) session.optString("Username") else ""
    }

    suspend fun refreshPreferences() {
        _preferences.value = call("Preferences").getJSONObject("data")
    }

    fun checkForClientUpdate(manual: Boolean = false) {
        val current = _clientUpdate.value
        if (BuildConfig.FORUM_BASE_URL.isNotEmpty() || current.checking || current.available != null) return
        if (!manual && checkedClientUpdate) return
        checkedClientUpdate = true
        _clientUpdate.value = ClientUpdateState(checking = true)
        viewModelScope.launch {
            try {
                val response = request("CheckForClientUpdate") { client, id ->
                    client.checkForClientUpdate(id, BuildConfig.VERSION_NAME)
                }
                val available = response.optJSONObject("data")?.let {
                    ClientUpdate(it.getString("version"), it.getString("downloadUrl"))
                }
                _clientUpdate.value = ClientUpdateState(
                    available = available,
                    notice = "当前没有更新的稳定版本".takeIf { manual && available == null },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val notice = if ((error as? ForumException)?.code == "update_unavailable") {
                    error.message
                } else {
                    "检查更新失败，请稍后重试"
                }
                _clientUpdate.value = ClientUpdateState(notice = notice.takeIf { manual })
            }
        }
    }

    fun dismissClientUpdate() {
        _clientUpdate.value = ClientUpdateState()
    }

    fun saveNavOrder(order: List<String>) {
        val array = org.json.JSONArray()
        order.forEach { array.put(it) }
        val optimistic = runCatching { JSONObject(_preferences.value.toString()) }.getOrElse { JSONObject() }
        optimistic.put("navOrder", array)
        _preferences.value = optimistic
        viewModelScope.launch {
            runCatching {
                val response = call("UpdatePreferences", JSONObject().put("navOrder", array))
                response.optJSONObject("data")?.let { _preferences.value = it }
            }
        }
    }

    suspend fun refreshAISettings() {
        try {
            _aiSettings.value = call("AISettings").optJSONObject("data") ?: JSONObject()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep previous snapshot if settings temporarily fail to load.
        }
    }

    private fun markAIProviderUsedLocally(providerId: String) {
        val clean = providerId.trim().lowercase()
        if (clean.isEmpty()) return
        val current = _aiSettings.value
        if (current.optString("activeProvider") == clean) return
        val updated = runCatching { JSONObject(current.toString()) }.getOrElse { JSONObject() }
        updated.put("activeProvider", clean)
        _aiSettings.value = updated
    }

    /**
     * Remembers the chosen provider immediately so all subsequent chats default
     * to the last used model without maintaining a separate "default" setting.
     */
    fun selectAIProvider(providerId: String) {
        val clean = providerId.trim().lowercase()
        if (clean.isEmpty()) return
        markAIProviderUsedLocally(clean)
        viewModelScope.launch {
            runCatching {
                val resp = call("SelectAIProvider", JSONObject().put("provider", clean))
                resp.optJSONObject("data")?.let { _aiSettings.value = it }
            }
        }
    }

    suspend fun call(operation: String, payload: JSONObject = JSONObject()): JSONObject {
        val input = payload.toString()
        return request(operation) { client, id -> client.call(id, operation, input) }
    }

    suspend fun streamCall(
        operation: String,
        payload: JSONObject,
        onEvent: (JSONObject) -> Unit,
    ): JSONObject = suspendCancellableCoroutine { continuation ->
        val client = bridge
        if (client == null) {
            continuation.resumeWithException(ForumException("initializing", "论坛正在启动"))
            return@suspendCancellableCoroutine
        }
        val id = UUID.randomUUID().toString()
        if (!client.reserve(id)) {
            continuation.resumeWithException(ForumException("closed", "论坛已关闭"))
            return@suspendCancellableCoroutine
        }
        val input = payload.toString()
        val listener = StreamListener { raw ->
            val event = runCatching { JSONObject(raw) }.getOrNull() ?: return@StreamListener
            mainHandler.post { onEvent(event) }
        }
        aiWorkers.submit {
            val start = android.os.SystemClock.elapsedRealtime()
            try {
                val result = JSONObject(client.streamCall(id, operation, input, listener))
                val error = result.optJSONObject("error")
                if (error != null) throw ForumException(error.optString("code"), error.optString("message", "请求失败"))
                logRequest(id, operation, "ok", start)
                mainHandler.post { if (continuation.isActive) continuation.resume(result) }
            } catch (error: Exception) {
                val failure = (error as? ForumException) ?: ForumException("bridge", "无法完成 AI 请求，请重试")
                logRequest(id, operation, failure.code, start)
                mainHandler.post { if (continuation.isActive) continuation.resumeWithException(failure) }
            }
        }
        continuation.invokeOnCancellation {
            client.cancel(id)
        }
    }

    private fun assetCacheKey(account: String, generation: Int, url: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest("$account:$generation:$url".toByteArray())
            .joinToString("") { "%02x".format(it) }

    fun cachedAssetFile(url: String): File? {
        if (url.isBlank()) return null
        val destination = File(mediaDir, "image-${assetCacheKey(_username.value, _sessionEpoch.value, url)}")
        return destination.takeIf { it.isFile && it.length() > 0L }
    }

    fun invalidateCachedAsset(file: File?) {
        if (file == null) return
        if (file.parentFile == mediaDir && file.name.startsWith("image-")) {
            runCatching { file.delete() }
        }
    }

    suspend fun asset(url: String, priority: Boolean = false): File {
        val generation = _sessionEpoch.value
        val account = _username.value
        val cacheKey = assetCacheKey(account, generation, url)
        val destination = File(mediaDir, "image-$cacheKey")
        if (destination.isFile && destination.length() > 0L) {
            if (generation != _sessionEpoch.value) throw ForumException("stale_session", "账号已切换")
            return destination
        }
        var owner = false
        val deferred = synchronized(inFlightAssets) {
            val existing = inFlightAssets[cacheKey]
            if (existing != null) {
                existing
            } else {
                owner = true
                CompletableDeferred<File>().also { inFlightAssets[cacheKey] = it }
            }
        }
        if (owner) {
            // Execute download on a dedicated media pool so inline floor photos
            // never block API RPCs or full-screen viewer loads, and run the
            // download in viewModelScope so cancelling one inline composable
            // doesn't abort another waiter (like the full-screen viewer).
            val pool = if (priority) priorityMediaWorkers else mediaWorkers
            viewModelScope.launch {
                try {
                    if (!destination.isFile || destination.length() == 0L) {
                        request("FetchAsset", pool) { client, id -> client.asset(id, url, destination.absolutePath) }
                    }
                    if (!destination.isFile || destination.length() == 0L) {
                        throw ForumException("file", "图片下载不完整")
                    }
                    deferred.complete(destination)
                } catch (failure: Throwable) {
                    deferred.completeExceptionally(failure)
                } finally {
                    synchronized(inFlightAssets) {
                        if (inFlightAssets[cacheKey] === deferred) inFlightAssets.remove(cacheKey)
                    }
                }
            }
        }
        val file = deferred.await()
        if (generation != _sessionEpoch.value) throw ForumException("stale_session", "账号已切换")
        return file
    }

    suspend fun saveAsset(source: File, uri: Uri) = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val output = resolver.openOutputStream(uri, "wt") ?: throw ForumException("file", "无法打开保存位置")
        output.use { target -> source.inputStream().use { it.copyTo(target) } }
        Unit
    }

    suspend fun stage(uri: Uri): File = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val staged = File.createTempFile("upload-", ".tmp", mediaDir)
        try {
            val input = resolver.openInputStream(uri) ?: throw ForumException("file", "无法打开文件")
            input.use { source -> staged.outputStream().use { source.copyTo(it) } }
            staged
        } catch (error: Exception) {
            staged.delete()
            throw error
        }
    }

    suspend fun mediaCacheBytes(): Long = withContext(Dispatchers.IO) {
        cachedImages().sumOf(File::length)
    }

    suspend fun clearMediaCache() = withContext(Dispatchers.IO) {
        if (cachedImages().any { !it.delete() && it.exists() }) {
            throw ForumException("file", "部分缓存暂时无法清理")
        }
    }

    private fun cachedImages(): List<File> =
        mediaDir.listFiles { file -> file.isFile && file.name.startsWith("image-") }?.toList().orEmpty()

    private suspend fun request(
        operation: String,
        executor: java.util.concurrent.ExecutorService = workers,
        invoke: (Bridge, String) -> String,
    ): JSONObject =
        suspendCancellableCoroutine { continuation ->
            val client = bridge
            if (client == null) {
                continuation.resumeWithException(ForumException("initializing", "论坛正在启动"))
                return@suspendCancellableCoroutine
            }
            val id = UUID.randomUUID().toString()
            if (!client.reserve(id)) {
                continuation.resumeWithException(ForumException("closed", "论坛已关闭"))
                return@suspendCancellableCoroutine
            }
            executor.submit {
                val start = android.os.SystemClock.elapsedRealtime()
                try {
                    val result = JSONObject(invoke(client, id))
                    val error = result.optJSONObject("error")
                    if (error != null) throw ForumException(error.optString("code"), error.optString("message", "请求失败"))
                    logRequest(id, operation, "ok", start)
                    // Compose test interceptors can resume inline on this
                    // worker thread; UI callbacks and navigation must stay on
                    // the main looper.
                    mainHandler.post { if (continuation.isActive) continuation.resume(result) }
                } catch (error: Exception) {
                    val failure = (error as? ForumException) ?: ForumException("bridge", "无法完成请求，请重试")
                    logRequest(id, operation, failure.code, start)
                    mainHandler.post { if (continuation.isActive) continuation.resumeWithException(failure) }
                }
            }
            continuation.invokeOnCancellation {
                client.cancel(id)
            }
        }

    private fun logRequest(id: String, operation: String, code: String, start: Long) {
        val elapsed = android.os.SystemClock.elapsedRealtime() - start
        Log.d("ByrRequest", "$id $operation $code $elapsed ms")
    }

    override fun onCleared() {
        aiSessions.resetForAccountSwitch()
        bridge?.close()
        workers.shutdown()
        mediaWorkers.shutdown()
        priorityMediaWorkers.shutdown()
        aiWorkers.shutdown()
    }
}

/** Android owns the encryption key and ciphertext. Go owns the credential document. */
private class CredentialVault(
    context: Application,
    fileName: String,
    private val keyAlias: String,
    private val legacy: File? = null,
) : CredentialStorage {
    private val document = AtomicFile(File(context.noBackupFilesDir, fileName))

    @Synchronized
    override fun load(): ByteArray {
        if (!document.baseFile.exists()) {
            val legacyBytes = legacy?.takeIf(File::isFile)?.readBytes() ?: return byteArrayOf()
            // Move a pre-Compose credential document under Keystore on first
            // open. save() verifies the ciphertext can be read back before it
            // removes the plaintext file; failure still allows this session.
            try {
                save(legacyBytes)
            } catch (error: Exception) {
                Log.w("ByrCredential", "legacy credential migration deferred", error)
            }
            return legacyBytes
        }
        return decrypt(document.readFully())
    }

    @Synchronized
    override fun save(value: ByteArray) {
        val cipher = Cipher.getInstance(CipherName)
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
        require(cipher.iv.size == IvBytes)
        val content = cipher.iv + cipher.doFinal(value)
        val output = document.startWrite()
        try {
            output.write(content)
            document.finishWrite(output)
        } catch (error: Exception) {
            document.failWrite(output)
            throw error
        }
        // Verify the bytes that reached disk. AtomicFile.finishWrite can record
        // a failure without throwing, so never call load() here: it may re-enter
        // the legacy migration path and recurse.
        if (!decrypt(document.readFully()).contentEquals(value)) {
            throw IllegalStateException("credential write verification failed")
        }
        if (legacy?.isFile == true) legacy.delete()
    }

    private fun decrypt(content: ByteArray): ByteArray {
        require(content.size > IvBytes)
        val cipher = Cipher.getInstance(CipherName)
        cipher.init(Cipher.DECRYPT_MODE, existingKey(), GCMParameterSpec(128, content.copyOfRange(0, IvBytes)))
        return cipher.doFinal(content, IvBytes, content.size - IvBytes)
    }

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun existingKey() = store().getKey(keyAlias, null) as SecretKey

    private fun encryptionKey(): SecretKey {
        val storage = store()
        if (storage.containsAlias(keyAlias)) return storage.getKey(keyAlias, null) as SecretKey
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private companion object {
        const val IvBytes = 12
        const val CipherName = "AES/GCM/NoPadding"
    }
}
