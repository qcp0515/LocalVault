package com.localvault.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localvault.data.autofill.FillAccounts
import com.localvault.data.backup.BackupSnapshot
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
    private var pendingExport: BackupSnapshot? = null // Ciphertext only; safe across the file picker.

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

    suspend fun keepDraft(entry: VaultEntry): Boolean = try {
        repository.writeDraft(entry)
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

    suspend fun save(entry: VaultEntry, finishDraft: Boolean): Boolean = try {
        repository.save(entry, finishDraft)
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
            repository.get(id)?.use { entry ->
                if (session.state.value is VaultState.Unlocked) copy(entry.password.toString(Charsets.UTF_8))
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("复制失败，请重新解锁后重试。") }
    }

    fun generate(options: GeneratorOptions): String {
        val chars = generator.generate(options)
        return try { chars.concatToString() } finally { chars.fill('\u0000') }
    }
    fun copy(password: String) {
        if (session.state.value !is VaultState.Unlocked) return
        try {
            clipboard.copy(password)
            feedback.success()
            confirm("已复制")
        } catch (_: SecurityException) {
            report("系统暂不允许访问剪贴板，请返回应用后重试。")
        }
    }
    fun haptics(enabled: Boolean) = viewModelScope.launch {
        try { preferences.setHaptics(enabled) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { report("振动反馈设置保存失败，请重试。") }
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
        pendingExport = backup.snapshot(passphrase)
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { false }
    finally { passphrase.fill('\u0000') }

    fun writeExport(uri: Uri?) {
        val bytes = pendingExport
        pendingExport = null
        if (uri == null) return
        if (bytes == null) {
            report("导出已中断，请重新导出。刚选择的文件可能为空。")
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes.bytes) }
                }
                preferences.recordBackup(bytes.revision)
                feedback.success()
                confirm("加密备份已保存。请妥善保管独立备份口令。", extended = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { report("文件写入失败，目标文件可能不完整，请重新导出。") }
        }
    }

    fun queueImport(uri: Uri?, verify: Boolean = false) { verifyOnly = verify; mutableImportUri.value = uri }
    suspend fun importBackup(passphrase: CharArray, overwrite: Boolean): Boolean {
        val verify = verifyOnly
        val uri = mutableImportUri.value ?: run { passphrase.fill('\u0000'); return false }
        return try {
            val bytes = withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).use {
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val count = it.read(chunk)
                        if (count < 0) break
                        require(buffer.size() + count <= BackupRepository.MAX_FILE_SIZE)
                        buffer.write(chunk, 0, count)
                    }
                    buffer.toByteArray()
                }
            }
            val count = if (verify) backup.verify(bytes, passphrase) else backup.import(bytes, passphrase, overwrite)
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
