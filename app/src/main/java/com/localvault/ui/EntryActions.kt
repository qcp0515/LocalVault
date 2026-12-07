package com.localvault.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localvault.domain.model.EntrySummary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryActions(entry: EntrySummary, dismiss: () -> Unit, copyUser: () -> Unit,
    copyPassword: () -> Unit, favorite: () -> Unit, edit: () -> Unit, delete: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    fun choose(run: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch {
            try {
                sheet.hide()
                if (!sheet.isVisible) { dismiss(); run() }
            } finally { closing = false }
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = sheet,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Row(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryBadge(entry.category.glyph())
                Column {
                    Text(entry.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(entry.category.label(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            @Composable fun action(label: String, glyph: Glyph, destructive: Boolean = false, run: () -> Unit) {
                Row(Modifier.fillMaxWidth().clickable(enabled = !closing) { choose(run) }.heightIn(min = 52.dp).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CompositionLocalProvider(LocalContentColor provides if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) {
                        VaultIcon(glyph, modifier = Modifier.size(21.dp))
                        Text(label)
                    }
                }
            }
            if (entry.username.isNotBlank()) action("复制用户名", Glyph.COPY, run = copyUser)
            action("复制密码", Glyph.LOCK, run = copyPassword)
            action(if (entry.favorite) "取消收藏" else "收藏", Glyph.STAR, run = favorite)
            action("编辑条目", Glyph.EDIT, run = edit)
            HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            action("删除条目", Glyph.TRASH, destructive = true, run = delete)
        }
    }
}
