package com.localvault.ui

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localvault.data.local.WalletRow
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.UUID
import android.net.Uri
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.drawable.toBitmap
import com.localvault.data.local.pickerInFlight

// The encrypted library stores a local copy, never an autofill binding. Colour sampling
// needs CPU-readable pixels even when a launcher supplies a hardware-backed bitmap.
internal fun appIcon(context:Context,pkg:String):Bitmap {
    val bitmap=context.packageManager.getApplicationIcon(pkg).toBitmap(192,192)
    return if (bitmap.config==Bitmap.Config.HARDWARE) requireNotNull(bitmap.copy(Bitmap.Config.ARGB_8888,false))
        else bitmap
}

internal val LocalTransfer=staticCompositionLocalOf<VaultTransfer>{error("No picker")}

private object PickLocalImage : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context,input: Array<String>): Intent =
        super.createIntent(context,input).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
}

private object PickLocalFiles : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context,input: Array<String>): Intent =
        super.createIntent(context,input).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
}

private object CreateLocalPdf : ActivityResultContracts.CreateDocument("application/pdf") {
    override fun createIntent(context: Context,input: String): Intent =
        super.createIntent(context,input).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
}
internal class VaultTransfer(
    private val openImage:(WalletRow?,()->Unit)->Unit, val app:(String,String)->Unit,
    val attach:(WalletRow, ()->Unit)->Unit,val exportPdf:(WalletRow,String)->Unit,
    val state:TransferState
) {
    fun image(row: WalletRow? = null, onLaunch:()->Unit = {}) = openImage(row,onLaunch)
}
// Survives configuration changes, but neither URIs nor form contents enter saved instance state.
internal class TransferState : androidx.lifecycle.ViewModel() {
    var pending:ByteArray?=null
    var docScroll=0
    var result by mutableStateOf<Pair<String,List<Uri>>?>(null)
    var pkg by mutableStateOf<Pair<String,String>?>(null)
    var picking by mutableStateOf(false)
    fun finish() {
        pending?.fill(0)
        pending=null
        result=null
        pkg=null
        picking=false
        pickerInFlight=false
    }
    override fun onCleared() { finish() }
}
@Composable
internal fun rememberTransfer(model:VaultContentViewModel):VaultTransfer {
    val activity=LocalActivity.current
    val state=remember(activity) {
        val owner=activity as? androidx.lifecycle.ViewModelStoreOwner
        if(owner==null) TransferState() else androidx.lifecycle.ViewModelProvider(owner)[TransferState::class.java]
    }
    val scope=rememberCoroutineScope()
    val image=rememberLauncherForActivityResult(PickLocalImage){ state.result="icon" to listOfNotNull(it) }
    val docs=rememberLauncherForActivityResult(PickLocalFiles){ state.result="attach" to it }
    val pdf=rememberLauncherForActivityResult(CreateLocalPdf){ state.result="pdf" to listOfNotNull(it) }
    fun pick(row:WalletRow,mark:String?,onLaunch:()->Unit = {}) {
        if(state.picking)return
        state.picking=true
        scope.launch {
            try {
                state.pending=model.sealPending(JSONObject().put("id",row.id).put("data",row.content).put("mark",mark).toString())
                if(mark!=null)pdf.launch("Document.pdf")
                else {
                    pickerInFlight=true
                    docs.launch(arrayOf("image/*","application/pdf"))
                }
                onLaunch()
            } catch(c:CancellationException){state.finish();throw c}
            catch(_:Exception){state.finish();model.report("无法打开文件选择器")}
        }
    }
    return VaultTransfer({ row,onLaunch ->
        if (!state.picking) {
            state.picking = true
            scope.launch {
                try {
                    state.pending = row?.let {
                        model.sealPending(JSONObject().put("id", it.id).put("data", it.content).toString())
                    }
                    image.launch(arrayOf("image/*"))
                    onLaunch()
                } catch (e:CancellationException) { state.finish();throw e }
                  catch (_:Exception) { state.finish();model.report("无法打开文件选择器") }
            }
        }
    },{pkg,name->state.pkg=pkg to name},
        {row,close->pick(row,null,close)},{row,mark->pick(row,mark)},state)
}
@Composable
internal fun TransferResults(transfer:VaultTransfer,model:VaultContentViewModel) {
    val state=transfer.state
    val ctx=LocalContext.current
    var imported by remember{mutableStateOf<WalletRow?>(null)}
    var icon by remember{mutableStateOf<Pair<WalletRow,Bitmap?>?>(null)}
    var loading by remember{mutableStateOf(false)}
    fun showIcon(b:Bitmap,title:String,existing:WalletRow?=null) {
        val row=existing ?: WalletRow("icon:"+UUID.randomUUID(),"icon",JSONObject().put("title",title).toString())
        icon=row to b
    }
    val result=state.result
    val app=state.pkg
    LaunchedEffect(result,app){
        if(result==null&&app==null)return@LaunchedEffect
        loading=true
        var writing=false
        try {
            if(app!=null){
                showIcon(withContext(Dispatchers.IO){appIcon(ctx,app.first)},app.second)
            }else if(result!=null){
                val (type,uris)=result
                if(type=="icon"){
                    val original=state.pending?.let { pending ->
                        val j=JSONObject(model.openPending(pending))
                        WalletRow(j.getString("id"),"icon",j.getString("data"))
                    }
                    icon=original?.let { it to null }
                    if(uris.isEmpty())return@LaunchedEffect
                    require(uris.single().scheme=="content")
                    val image=withContext(Dispatchers.IO){
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver,uris.single())) { decoder,_,_->
                            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                            decoder.setTargetSize(192,192)
                        }
                    }
                    showIcon(image,"",original)
                }else{
                    val j=JSONObject(model.openPending(requireNotNull(state.pending)))
                    val row=WalletRow(j.getString("id"),"doc",j.getString("data"))
                    if(type=="attach"){
                        imported=row
                        val updated=if(uris.isEmpty())row else withContext(Dispatchers.IO){attachDocuments(model,ctx,row,uris)}
                        imported=updated
                    }else if(uris.isNotEmpty()){
                        writing=true
                        withContext(Dispatchers.IO){ exportDocumentPdf(model,ctx,row,j.optString("mark"),uris.single()) }
                        model.confirm("已导出 PDF")
                    }
                }
            }
        }catch(c:CancellationException){
            if (writing) model.report("PDF 导出中断，请检查目标文件。")
            throw c
        }
        catch(_:Exception){
            model.report(if (writing) "PDF 导出失败，目标文件可能不完整。"
                else "文件处理失败，请检查文件、权限及可用空间。")
        }
        finally{
            if(isActive || writing){
                state.finish()
            }
            loading=false
        }
    }
    var showProgress by remember { mutableStateOf(false) }
    LaunchedEffect(loading) { if (loading) delay(260); showProgress=loading }
    if(loading && showProgress)SubSheet("处理文件中",{},cancel=""){LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp))}
    if(!loading) imported?.let{
        DocumentsEditor(it.takeUnless{r->r.id=="draft:doc"},it.takeIf{r->r.id=="draft:doc"},model,returning=true){imported=null}
    }
    if(!loading) icon?.let{IconEdit(it.first,it.second){icon=null}}
}

