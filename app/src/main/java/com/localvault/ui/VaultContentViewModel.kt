package com.localvault.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localvault.data.autofill.FillAccounts
import com.localvault.data.local.WalletRow
import com.localvault.data.repository.WalletStore
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import com.localvault.data.backup.BackupRepository
import com.localvault.data.security.BiometricAuth
import com.localvault.data.security.SensitiveClipboard
import com.localvault.data.security.VaultSession
import com.localvault.data.settings.ThemeMode
import com.localvault.data.settings.ThemeAccent
import com.localvault.data.settings.VaultPreferences
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.model.VaultEntry
import com.localvault.domain.repository.VaultRepository
import com.localvault.domain.security.GeneratorOptions
import com.localvault.domain.security.PasswordGenerator
import com.localvault.domain.model.matchesEntrySearch
import com.localvault.domain.security.VaultState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

class EntryPageData(val generation: Long, val entries: List<EntrySummary>)
class WalletPage(val generation: Long, val rows: List<WalletRow>)

// Each event has its own identity, including repeated copies of the same field.
internal class VaultNotice(val text: String, val success: Boolean = false, val extended: Boolean = !success)

@HiltViewModel
class VaultContentViewModel @Inject constructor(
    private val repository: VaultRepository,
    private val session: VaultSession,
    private val preferences: VaultPreferences,
    internal val feedback: VaultFeedback,
    private val generator: PasswordGenerator,
    private val clipboard: SensitiveClipboard,
    private val backup: BackupRepository,
    val biometric: BiometricAuth,
    val fillAccounts: FillAccounts,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    val search = MutableStateFlow("")
    val category = MutableStateFlow<EntryCategory?>(null)
    val settings = preferences.settings
    private val mutableMessage = MutableStateFlow<VaultNotice?>(null)
    internal val message = mutableMessage.asStateFlow()
    private val mutableImportUri = MutableStateFlow<Uri?>(null)
    val importUri = mutableImportUri.asStateFlow()
    private class PendingExport(val file: File, val revision: Long)
    private var pendingExport: PendingExport? = null // Ciphertext only; safe across the file picker.
    private val store = WalletStore(session)

    @OptIn(ExperimentalCoroutinesApi::class)
    val wallet = session.state.flatMapLatest { state ->
        if (state !is VaultState.Unlocked) flowOf(null) else flow<WalletPage?> {
            val records = session.withVault { db, _ -> db.wallet().observe() }
            emitAll(records.map {
                session.requireGeneration(state.generation)
                WalletPage(state.generation, it)
            })
        }.catch { error ->
            if (error is CancellationException) throw error
            if (!gateClosed()) report("无法读取资料，请重新解锁。")
            emit(null)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private suspend fun attempt(message: String, operation: suspend () -> Unit): Boolean = try {
        operation()
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { if (!gateClosed()) report(message); false }

    suspend fun putRow(row: WalletRow, clearDraft: Boolean = false): Boolean =
        attempt("保存失败，原有记录未变更。") { store.put(listOf(row), clearDraft) }

    suspend fun setPreference(key: String, value: Boolean): Boolean =
        attempt("保存失败，原有记录未变更。") {
            store.updatePreferences { row -> row.changed { put(key,value) } }
        }

    suspend fun putRows(rows: List<WalletRow>): Boolean =
        attempt("保存失败，原有记录未变更。") { store.put(rows) }

    suspend fun setPins(rows: List<WalletRow>, favorites: Map<String, Boolean>): Boolean =
        attempt("置顶保存失败，原有顺序未变更。") { store.setPins(rows, favorites) }

    suspend fun removeRow(id: String): Boolean =
        attempt("删除失败，请稍后重试。") { store.remove(id) }

    suspend fun fileLength(id:String):Long=session.withVault { db,_ -> requireNotNull(db.wallet().file(id)).length }
    suspend fun fileBlock(id:String,seq:Int):ByteArray?=session.withVault { db,_ -> db.wallet().block(id,seq) }
    private val transientAad = "localvault/v2/external-picker".toByteArray()
    internal suspend fun sealPending(text:String):ByteArray=session.withVault { _,key ->
        val bytes=text.toByteArray()
        try { com.localvault.data.security.AesGcm().encrypt(key,bytes,transientAad) } finally { bytes.fill(0) }
    }
    internal suspend fun openPending(bytes:ByteArray):String=session.withVault { _,key ->
        val clear=com.localvault.data.security.AesGcm().decrypt(key,bytes,transientAad)
        try { clear.toString(Charsets.UTF_8) } finally { clear.fill(0) }
    }

    suspend fun storeFile(id: String, input: InputStream): Boolean =
        attempt("附件保存失败，请检查空间和文件大小（单个不超过 256 MiB）。") { store.store(id, input) }

    suspend fun readFile(id: String, out: OutputStream): Boolean =
        attempt("附件读取失败。") { store.read(id, out) }

    suspend fun discardFile(id: String) {
        attempt("附件暂未清理，下次解锁时将重新处理。") { store.discard(id) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val page = session.state.flatMapLatest { state ->
        if (state !is VaultState.Unlocked) flowOf(null) else combine(search, category) { query, filter -> query to filter }
            .flatMapLatest { (query, filter) -> repository.observeSummaries(query, filter) }
            .map { EntryPageData(state.generation, it) }
            .catch { error ->
                if (error is CancellationException) throw error
                report("读取条目失败，请重新解锁。")
                emit(EntryPageData(state.generation, emptyList()))
            }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val backupChanges = combine(session.state, settings) { state, prefs -> state to prefs.backupRevision }
        .flatMapLatest { (state, revision) ->
            if (state !is VaultState.Unlocked) flowOf(0) else
                kotlinx.coroutines.flow.flow {
                    val changes = session.withVault { db, _ -> db.entries().changesSince(revision) }
                    changes.collect { emit(it) }
                }.catch { emit(0) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), 0)

    var verifyOnly = false
        private set

    suspend fun favorite(id: String, value: Boolean): Boolean = try {
        repository.setFavorite(id, value)
        confirm(if (value) "已收藏" else "已取消收藏")
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { report("收藏状态保存失败。"); false }

    init {
        viewModelScope.launch {
            session.state.collect {
                if (it is VaultState.Locked) {
                    search.value = ""
                    category.value = null
                    mutableMessage.value?.takeUnless { it.extended }?.let(::clearMessage)
                }
            }
        }
    }

    fun report(message: String) { mutableMessage.value = VaultNotice(message) }
    internal fun confirm(message: String, extended: Boolean = false) {
        mutableMessage.value = VaultNotice(message, success = true, extended = extended)
    }
    fun gateClosed() = session.state.value !is VaultState.Unlocked
    internal fun clearMessage(notice: VaultNotice) { mutableMessage.compareAndSet(notice, null) }
    suspend fun get(id: String) = repository.get(id)

    suspend fun readDraft() = repository.readDraft()

    suspend fun keepDraft(entry: VaultEntry, metadata: WalletRow? = null): Boolean = try {
        repository.writeDraft(entry, metadata)
        feedback.success()
        confirm("草稿已保留")
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { false }
    finally { entry.close() }

    suspend fun clearDraft(): Boolean = try {
        repository.clearDraft()
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { false }

    suspend fun save(entry: VaultEntry, finishDraft: Boolean, metadata: WalletRow? = null): Boolean = try {
        repository.save(entry, finishDraft, metadata)
        if (finishDraft) {
            val term = search.value.trim()
            if (!matchesEntrySearch(entry.title, entry.username, entry.website, term)) search.value = ""
            if (category.value != entry.category) category.value = null
        }
        feedback.success()
        confirm("已保存")
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { report("保存失败，请确认已解锁且字段长度符合限制。"); false }
    finally { entry.close() }

    fun delete(id: String) = viewModelScope.launch {
        try { repository.delete(id); confirm("已删除") }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("删除失败，请重新解锁后重试。") }
    }

    fun copyEntry(id: String) = viewModelScope.launch {
        try {
            requireNotNull(repository.get(id)).use { entry ->
                if (session.state.value is VaultState.Unlocked) copy(entry.password.toString(Charsets.UTF_8))
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("复制失败，请重新解锁后重试。") }
    }

    fun generate(options: GeneratorOptions): String {
        val chars = generator.generate(options)
        return try { chars.concatToString() } finally { chars.fill('\u0000') }
    }
    fun copy(password: String) = copyField(password, "已复制密码")
    fun copyAccount(account: String) = copyField(account, "已复制账号")
    fun copyDocumentNumber(number: String) = copyField(number, "已复制证件号")

    private fun copyField(value: String, confirmation: String) {
        if (session.state.value !is VaultState.Unlocked) return
        try {
            clipboard.copy(value)
            feedback.success()
            confirm(confirmation)
        } catch (_: SecurityException) {
            report("系统暂不允许访问剪贴板，请返回应用后重试。")
        }
    }
    fun haptics(enabled: Boolean) = viewModelScope.launch {
        try { preferences.setHaptics(enabled) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("振动反馈设置保存失败，请重试。") }
    }
    fun screenCapture(enabled: Boolean) = viewModelScope.launch {
        if (enabled && gateClosed()) return@launch
        try { preferences.setScreenCapture(enabled) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("截屏和录屏设置保存失败，仍使用之前的设置。") }
    }
    fun theme(value: ThemeMode) = viewModelScope.launch {
        try { preferences.setTheme(value) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("主题设置保存失败。") }
    }
    fun accent(value: ThemeAccent) = viewModelScope.launch {
        try { preferences.setAccent(value) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("主题颜色保存失败。") }
    }
    fun timeout(value: Int) = viewModelScope.launch {
        try { preferences.setLockMinutes(value) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("锁定设置保存失败，仍使用之前的设置。") }
    }
    fun disableBiometric() = viewModelScope.launch {
        try { biometric.disable(); confirm("已关闭生物识别") }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("关闭生物识别失败，请重试。") }
    }

    suspend fun changePin(old: CharArray, new: CharArray): Boolean = try {
        session.changePin(old, new)
        feedback.success()
        confirm("PIN 已修改")
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: com.localvault.data.security.WrongPinException) { feedback.reject(); false }
    catch (_: Exception) { false }
    finally { old.fill('\u0000'); new.fill('\u0000') }

    suspend fun prepareExport(passphrase: CharArray): Boolean = try {
        pendingExport?.file?.delete()
        pendingExport = null
        var target: File? = null
        try {
            pendingExport = withContext(Dispatchers.IO) {
                val file = File.createTempFile("vault-", ".encrypted", context.cacheDir)
                target = file
                val revision = file.outputStream().buffered().use { backup.write(it, passphrase) }
                PendingExport(file, revision)
            }
            target = null
        } finally { target?.delete() }
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { false }
    finally { passphrase.fill('\u0000') }

    fun writeExport(uri: Uri?) {
        val bytes = pendingExport
        pendingExport = null
        if (uri == null) {
            bytes?.file?.delete()
            return
        }
        if (bytes == null) {
            report("导出已中断，请重新导出。刚选择的文件可能为空。")
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                        bytes.file.inputStream().use { input -> input.copyTo(output, 64 * 1024) }
                    }
                }
                preferences.recordBackup(bytes.revision)
                feedback.success()
                confirm("加密备份已保存。请妥善保管独立备份口令。", extended = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { report("文件写入失败，目标文件可能不完整，请重新导出。") }
            finally { bytes.file.delete() }
        }
    }

    override fun onCleared() {
        pendingExport?.file?.delete()
        super.onCleared()
    }

    fun queueImport(uri: Uri?, verify: Boolean = false) { verifyOnly = verify; mutableImportUri.value = uri }
    suspend fun importBackup(passphrase: CharArray, overwrite: Boolean): Boolean {
        val verify = verifyOnly
        val uri = mutableImportUri.value ?: run { passphrase.fill('\u0000'); return false }
        return try {
            val count = withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).buffered().use {
                    backup.read(it, passphrase, if (verify) null else overwrite)
                }
            }
            mutableImportUri.value = null
            val result = if (verify) "备份校验通过，共 $count 条记录。当前密码库未改动。" else "已导入 $count 条记录"
            confirm(result, extended = true)
            true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            false
        } finally { passphrase.fill('\u0000') }
    }
}

