package com.localvault.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class DocAction { DELETE, EXPORT, SHARE }

@Composable
internal fun DocumentsDetails(row: WalletRow, model: VaultContentViewModel, close: () -> Unit) = key(row.id) {
    val doc = remember(row.content) { row.documentInfo() }
    val scope = rememberCoroutineScope()
    var action by remember { mutableStateOf<DocAction?>(null) }
    var busy by remember { mutableStateOf(false) }
    val preview = LocalWalletPreview.current
    var visible by remember(preview) { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { visible = false }
    var error by remember { mutableStateOf<String?>(null) }
    fun update(next: DocumentInfo) {
        if (busy) return
        busy = true
        scope.launch {
            error = if (model.putRow(next.saved(row.id))) {
                model.feedback.success()
                null
            } else "更新失败，请重试"
            busy = false
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SubGroup {
            SubSelect("证件类型",doc.type)
            SubLine()
            SubSelect("归属人",doc.owner)
            if (doc.number.isNotEmpty()) {
                SubLine()
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp,end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("号码",fontSize = 16.sp)
                    Text(if (visible) doc.number else doc.masked,Modifier.weight(1f).padding(12.dp),
                        color = subDim,fontSize = 15.sp,textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    CompositionLocalProvider(LocalContentColor provides subBlue) {
                        IconButton({ visible = !visible }) {
                            VaultIcon(if (visible) Glyph.HIDE else Glyph.EYE,if (visible) "隐藏号码" else "显示号码",Modifier.size(21.dp))
                        }
                        IconButton({ model.copyDocumentNumber(doc.number) }) { VaultIcon(Glyph.COPY,"复制证件号",Modifier.size(20.dp)) }
                    }
                }
            }
            SubLine()
            SubSelect("有效期",doc.due?.stamp() ?: "长期有效")
            if (doc.due != null) {
                SubLine()
                SubToggle(leadLabel(doc.days.toIntOrNull() ?: 30) + "提醒",doc.alert,!busy) {
                    update(doc.copy(alert = it))
                }
            }
            doc.custom.forEach { (label,value) ->
                SubLine()
                SubSelect(label,value.ifBlank { "—" })
            }
            if (doc.notes.isNotEmpty()) {
                SubLine()
                SubSelect("备注",doc.notes)
            }
        }
        if (doc.pages.isNotEmpty()) {
            key(preview) { SubGroup { DocumentPages(doc,model) } }
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button({action = DocAction.EXPORT},Modifier.weight(1f).heightIn(min = 50.dp),
                    enabled = !busy,colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = Color.White)) {
                    Text("导出 PDF",fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
                }
                FilledTonalButton({action = DocAction.SHARE},Modifier.weight(1f).heightIn(min = 50.dp),
                    enabled = !busy,colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = subBlue.copy(alpha = .13f),contentColor = subBlue)) {
                    Text("分享 PDF",fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
                }
            }
        }
        SubGroup { SubToggle("常用证件",doc.pin,!busy) { update(doc.copy(pin = it)) } }
        error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
        TextButton({ action = DocAction.DELETE },Modifier.fillMaxWidth(),enabled = !busy) {
            Text("删除资料",color = MaterialTheme.colorScheme.error,fontSize = 16.sp)
        }
    }
    when (action) {
        DocAction.DELETE -> VaultDialog("删除这份资料？",Glyph.TRASH,{ action = null },
            DialogAction("删除",destructive = true) {
                if (!busy) {
                    busy = true
                    scope.launch {
                        if (model.removeRow(row.id)) close() else error = "删除失败，请重试"
                        busy = false
                        action = null
                    }
                }
            },description = "本条资料、库内附件和到期提醒将被删除，无法恢复。",busy = busy)
        DocAction.EXPORT, DocAction.SHARE -> PdfOptions(row,doc,model,action == DocAction.SHARE) { action = null }
        null -> Unit
    }
}

@Composable
private fun PdfOptions(row: WalletRow,doc: DocumentInfo,model: VaultContentViewModel,share: Boolean,close: () -> Unit) {
    val transfer = LocalTransfer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf(false) }
    var mark by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val action = if (share) "分享" else "导出"
    fun confirm() {
        if (busy || transfer.state.picking) return
        if (!share) {
            transfer.exportPdf(row,mark.trim())
            return
        }
        busy = true
        scope.launch {
            try {
                shareDocument(model,context,row,mark.trim())
                close()
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    SubSheet("$action PDF",{if (!busy) close()},confirmDiscard = busy) {
        Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SubGroup {
                SubSelect("页数","${doc.pages.size} 页")
                SubLine()
                SubInput("用途水印",mark,"可选",length = 64) { mark = it }
                SubLine()
                SubSelect("预览",if (mark.isBlank()) "无水印" else "含水印") { preview = true }
            }
            Text(if (share) "接收方可保存未加密的 PDF。分享后无法撤回对方已保存的副本。"
                else "导出的 PDF 不加密，其他应用可以读取。请妥善保管。",
                color = subDim,fontSize = 14.sp,modifier = Modifier.padding(horizontal = 6.dp))
            if (error) Text("无法直接分享。文件较大时，请先导出 PDF。",color = MaterialTheme.colorScheme.error)
            Button(::confirm,Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = !busy && !transfer.state.picking,
                colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = Color.White)) {
                Text(if (busy) "正在生成 PDF…" else "确认$action",fontSize = 17.sp,fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (preview) DocumentPreview(doc,model,0,mark.trim()) { preview = false }
}

