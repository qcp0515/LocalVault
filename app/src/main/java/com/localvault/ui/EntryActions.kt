package com.localvault.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.domain.model.EntrySummary

/** Long-press actions for the compact list. Wallet cards reserve long press for reordering. */
@Composable
internal fun EntryActions(entry: EntrySummary, dismiss: () -> Unit, copyUser: () -> Unit,
    copyPassword: () -> Unit, favorite: () -> Unit, edit: () -> Unit, delete: () -> Unit) {
    val meta = LocalRows.current.find { it.id == "pass:${entry.id}" }?.fields()
    val icon = meta?.optString("icon").orEmpty().ifEmpty {
        if (meta?.optString("purpose") == "设备解锁") "computer" else entry.appPackage?.let { "pkg:$it" }.orEmpty()
    }
    SubSheet("账号操作",dismiss) {
        Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SubGroup {
                Row(Modifier.padding(16.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ServiceLogo(entry.title,icon,Modifier.size(40.dp))
                    Column(Modifier.weight(1f)) {
                        Text(entry.title,fontWeight = FontWeight.SemiBold,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        Text(meta?.optString("alias").orEmpty().ifBlank { meta.accountCategories(entry.category).categoryNames() },
                            color = subDim,fontSize = 14.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
                    }
                }
                if (entry.username.isNotBlank()) {
                    SubLine()
                    QuickAction("复制账号", Glyph.COPY,dismiss,copyUser)
                }
                SubLine()
                QuickAction("复制密码",Glyph.LOCK,dismiss,copyPassword)
            }
            SubGroup {
                QuickAction(if(entry.favorite)"移出常用" else "设为常用",Glyph.STAR,dismiss,favorite)
                SubLine()
                QuickAction("编辑密码",Glyph.EDIT,dismiss,edit)
            }
            SubGroup { QuickAction("删除密码",Glyph.TRASH,dismiss,delete) }
        }
    }
}

@Composable
internal fun QuickAction(label:String,glyph:Glyph,dismiss:()->Unit,run:()->Unit) {
    val tint = if(glyph==Glyph.TRASH)MaterialTheme.colorScheme.error else subBlue
    val finish = LocalSheetFinish.current
    Row(Modifier.fillMaxWidth().clickable { finish { dismiss();run() } }.heightIn(min=52.dp).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            VaultIcon(glyph,modifier=Modifier.size(21.dp))
        }
        Text(label,fontSize=16.sp,color=if(glyph==Glyph.TRASH)tint else MaterialTheme.colorScheme.onSurface)
    }
}

