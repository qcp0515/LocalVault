package com.localvault.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The gallery never opens a source merely because an entry scrolled into view. */
@Composable
internal fun DocumentPages(
    doc: DocumentInfo,model: VaultContentViewModel,modify: ((DocumentInfo) -> Unit)? = null,
) {
    var shown by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Int?>(null) }
    var index by remember { mutableIntStateOf(0) }
    val selected = index.coerceIn(doc.pages.indices)
    var deleting by remember { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val pageCount = doc.pages.size
    Row(Modifier.fillMaxWidth().clickable { shown = !shown }.heightIn(min = 54.dp)
        .padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
        Text("原件",fontSize = 16.sp)
        Text(" · $pageCount 页",Modifier.weight(1f),color = subDim,fontSize = 15.sp)
        Text(if (shown) "隐藏" else "查看",color = subBlue,fontSize = 15.sp)
        Spacer(Modifier.width(6.dp))
        CompositionLocalProvider(LocalContentColor provides subBlue) {
            VaultIcon(if (shown) Glyph.HIDE else Glyph.EYE,modifier = Modifier.size(20.dp))
        }
    }
    AnimatedVisibility(visible = shown) {
        Column(Modifier.fillMaxWidth()) {
            LazyRow(Modifier.fillMaxWidth(),state = scroll,contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(doc.pages,key = { i,page -> "${page.thumb}:$i" }) { i,page ->
                    val active = i == selected
                    val label = page.caption(i,doc.twoSides)
                    Column(Modifier.width(112.dp).clip(MaterialTheme.shapes.small)
                        .clickable {
                            if (active || modify == null) preview = i
                            index = i
                        }.semantics { this.selected = active },horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(86.dp)
                            .border(if (active) 2.dp else 1.dp,if (active) subBlue else subDim.copy(alpha = .15f),
                                MaterialTheme.shapes.small).padding(5.dp).clip(MaterialTheme.shapes.extraSmall),
                            contentAlignment = Alignment.Center) {
                            PageImage(model,DocPage(page.thumb,""),260,"",label,Modifier.fillMaxSize())
                        }
                        Text(label,Modifier.padding(top = 6.dp),fontSize = 13.sp,color = if (active) subBlue else subDim)
                    }
                }
            }
            if (modify != null) {
                LaunchedEffect(selected,pageCount) {
                    if (scroll.layoutInfo.visibleItemsInfo.none { it.index == selected }) scroll.animateScrollToItem(selected)
                }
                fun move(to: Int) {
                    if (to in doc.pages.indices) {
                        modify(doc.moved(selected,to))
                        index = to
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ move(selected - 1) },enabled = selected > 0) { Text("前移") }
                    TextButton({ move(selected + 1) },enabled = selected < pageCount-1) { Text("后移") }
                    TextButton({ preview = selected }) { Text("放大") }
                    TextButton({ deleting = true }) { Text("移除",color = MaterialTheme.colorScheme.error) }
                }
            } else Spacer(Modifier.height(14.dp))
        }
    }
    if (deleting && modify != null) {
        val page = doc.pages[selected]
        val label = page.caption(selected,doc.twoSides)
        val retainsPdf = page.pdfIndex >= 0 && doc.pages.count { it.source == page.source } > 1
        VaultDialog("移除$label？",Glyph.TRASH,{ deleting = false },
            DialogAction("移除",destructive = true) {
                deleting = false
                index = minOf(selected,pageCount - 2).coerceAtLeast(0)
                modify(doc.without(selected))
            },
            description = if (retainsPdf)
                "保存后不再预览或导出此页。原 PDF 会保留在加密库中，直至移除其全部页面。"
                else "保存后此页将从资料中移除。手机上的源文件不受影响。")
    }
    preview?.let { start -> DocumentPreview(doc,model,start,"") { displayed ->
        index = displayed
        preview = null
    } }
}

@Composable
private fun PageImage(model: VaultContentViewModel,page: DocPage,edge: Int,mark: String,label: String,modifier: Modifier) {
    val context = LocalContext.current
    var bitmap by remember(page,edge,mark) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(page,edge,mark) { mutableStateOf(false) }
    LaunchedEffect(page,edge,mark) {
        try {
            bitmap = withContext(Dispatchers.IO) {
                renderDocPage(model,context,page,edge).also { if (mark.isNotBlank()) burnMark(it,mark) }
            }
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { failed = true }
    }
    val image = bitmap
    when {
        image != null -> Image(image.asImageBitmap(),label,modifier)
        failed -> Text("无法预览",color = Color(0xFF98989E),fontSize = 13.sp)
        else -> CircularProgressIndicator(Modifier.size(22.dp),color = subBlue,strokeWidth = 2.dp)
    }
}

@Composable
internal fun DocumentPreview(
    doc: DocumentInfo,model: VaultContentViewModel,start: Int,mark: String,close: (Int) -> Unit,
) {
    val pager = rememberPagerState(initialPage = start.coerceIn(doc.pages.indices)) { doc.pages.size }
    val scope = rememberCoroutineScope()
    val active = pager.currentPage
    val total = doc.pages.size
    val label = doc.pages[active].caption(active,doc.twoSides)
    var scale by remember(active) { mutableFloatStateOf(1f) }
    var offset by remember(active) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    fun update(zoom: Float, pan: Offset) {
        scale = zoom.coerceIn(1f,6f)
        val limitX = viewport.width*(scale-1f)/2f
        val limitY = viewport.height*(scale-1f)/2f
        offset = Offset(pan.x.coerceIn(-limitX,limitX),pan.y.coerceIn(-limitY,limitY))
    }
    fun zoomToggle() = update(if (scale > 1f) 1f else 2.5f,Offset.Zero)
    CaptureDialog({close(active)},properties = DialogProperties(
        usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.Inherit,decorFitsSystemWindows = false,
    )) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton({close(active)}) { VaultIcon(Glyph.CLOSE,"关闭预览") }
                    Box(Modifier.weight(1f),contentAlignment = Alignment.Center) {
                        Text(if (mark.isEmpty()) label else "水印预览 · $label",fontWeight = FontWeight.Medium)
                    }
                    TextButton(::zoomToggle) { Text(if (scale > 1f) "还原" else "放大",color = Color.White) }
                }
                HorizontalPager(pager,Modifier.fillMaxWidth().weight(1f).onSizeChanged { viewport = it },
                    userScrollEnabled = scale <= 1f) { index ->
                    val current = index == active
                    val transform = rememberTransformableState { zoom,pan,_ ->
                        if (current) update(scale * zoom,offset * zoom + pan)
                    }
                    Box(Modifier.fillMaxSize().clipToBounds()
                        .transformable(state = transform,canPan = { scale > 1f })
                        .pointerInput(index) {
                            detectTapGestures(onDoubleTap = { zoomToggle() })
                        },contentAlignment = Alignment.Center) {
                        PageImage(model,doc.pages[index],2000,mark,doc.pages[index].caption(index,doc.twoSides),
                            Modifier.fillMaxSize().graphicsLayer {
                                if (current) {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                            })
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (doc.twoSides && total == 2) {
                        Row(Modifier.clip(CircleShape).background(Color(0xFF26262A)).padding(3.dp)) {
                            repeat(2) { index ->
                                Box(Modifier.clip(CircleShape)
                                    .background(if (index == active) Color(0xFF55555B) else Color.Transparent)
                                    .clickable { scope.launch { pager.animateScrollToPage(index) } }
                                    .heightIn(min = 44.dp).padding(horizontal = 30.dp),
                                    contentAlignment = Alignment.Center) {
                                    Text(doc.pages[index].caption(index,true))
                                }
                            }
                        }
                    } else {
                        TextButton({ scope.launch { pager.animateScrollToPage(active - 1) } },enabled = active > 0) {
                            Text("上一页",color = if (active > 0) Color.White else Color.Gray)
                        }
                        Text("${active+1} / $total",fontSize = 15.sp)
                        TextButton({ scope.launch { pager.animateScrollToPage(active + 1) } },enabled = active < total-1) {
                            Text("下一页",color = if (active < total-1) Color.White else Color.Gray)
                        }
                    }
                }
            }
        }
    }
}

