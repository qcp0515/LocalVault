package com.localvault.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localvault.data.security.InvalidPinException
import com.localvault.data.security.PinCooldownException
import com.localvault.data.security.VaultSession
import com.localvault.data.security.WrongPinException
import com.localvault.domain.security.VaultLockedException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GateUiState(
    val loading: Boolean = true,
    val needsSetup: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val unavailable: Boolean = false,
    val inputEpoch: Long = 0,
)

@HiltViewModel
class VaultViewModel @Inject constructor(private val session: VaultSession, internal val feedback: VaultFeedback) : ViewModel() {
    val vaultState = session.state
    internal fun isCurrent(unlock: com.localvault.domain.security.VaultState.Unlocked) =
        vaultState.value == unlock
    private val mutableUi = MutableStateFlow(GateUiState())
    val ui = mutableUi.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                mutableUi.value = GateUiState(loading = false, needsSetup = !session.isInitialized())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableUi.value = GateUiState(loading = false, unavailable = true,
                    error = "密码库状态异常，已停止访问。请保留应用数据，不要卸载或清除存储。")
            }
        }
    }

    fun submit(pin: CharArray) {
        if (mutableUi.value.busy || mutableUi.value.loading || mutableUi.value.unavailable) {
            pin.fill('\u0000')
            return
        }
        val setup = mutableUi.value.needsSetup
        mutableUi.value = mutableUi.value.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                session.unlock(pin, create = setup)
                feedback.success()
                mutableUi.value = GateUiState(loading = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (error is WrongPinException) feedback.reject()
                val message = when (error) {
                    is InvalidPinException -> "请使用 6–64 位数字，避免重复或连续排列。"
                    is WrongPinException -> if (error.retryAfterMillis > 0)
                        "PIN 不正确，请 ${seconds(error.retryAfterMillis)} 秒后重试。" else "PIN 不正确。"
                    is PinCooldownException -> "尝试次数过多，请 ${seconds(error.remainingMillis)} 秒后重试。"
                    is VaultLockedException -> "应用已锁定，请重新解锁。"
                    else -> "无法打开密码库。请保留应用数据；不会自动重建或清空密码库。"
                }
                // A first setup interrupted after metadata persistence is retried as unlock.
                val needsSetup = try { !session.isInitialized() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { false }
                mutableUi.value = GateUiState(loading = false, needsSetup = needsSetup, error = message)
            } finally {
                pin.fill('\u0000')
                mutableUi.value = mutableUi.value.copy(busy = false)
            }
        }
    }

    fun lock() = session.lock()
    fun clearInput() {
        mutableUi.value = mutableUi.value.copy(inputEpoch = mutableUi.value.inputEpoch + 1)
    }
    private fun seconds(milliseconds: Long): Long = (milliseconds + 999) / 1000
}
