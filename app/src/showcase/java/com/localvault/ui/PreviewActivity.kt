package com.localvault.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localvault.data.local.WalletRow
import com.localvault.ui.theme.ContinuousCorners
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.core.view.WindowCompat
import com.localvault.data.settings.*
import com.localvault.ui.theme.VaultTheme
import com.localvault.domain.model.*
import com.localvault.domain.subscription.*
import com.localvault.data.security.VaultSession
import com.localvault.domain.security.VaultState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import java.time.LocalDate

/** Synthetic-only surface. The internal flavor has its own package, no import or autofill. */
@AndroidEntryPoint
class PreviewActivity : FragmentActivity() {
    private val model: VaultContentViewModel by viewModels()
    @Inject lateinit var session:VaultSession
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val light=intent.getBooleanExtra("light",false)
        val tiled=intent.getBooleanExtra("tiled",false)
        val start=intent.getIntExtra("tab",2).coerceIn(0,3)
        val names=listOf("微信","Apple","GitHub","谷歌邮箱","Steam","ORCID","Ubisoft","OpenAI","ScienceDirect","Epic")
        val accounts=names.mapIndexed{i,name->EntrySummary(UUID.randomUUID().toString(),name,"demo"+i+"@example.org",EntryCategory.WEBSITE,1000L+i,i<4)}
        val today=LocalDate.now()
        val rows=buildList {
            listOf("Spotify","Disney+","SakuraCat","ChatGPT","Google Antigravity","Netflix","iCloud+","哔哩哔哩","百度网盘","腾讯视频").forEachIndexed{i,name->
                val whenDue=today.plusDays(listOf(14,18,0,6,8,27,2,4,13,20)[i].toLong())
                add(Sub(title=name,pin=i<6,order=i,price=listOf("28","45","88","139","68","59","6","25","10","16")[i],
                    unit=if(i==2) BillingUnit.QUOTA else BillingUnit.MONTH,interval=if(i<2)"6" else "1",due=whenDue,total="500",used="84.5").saved(UUID.randomUUID().toString()))
            }
            listOf("身份证","护照","驾驶证","银行卡","租房合同","学生证").forEachIndexed{i,name->
                add(DocumentInfo(title=listOf("居民身份证","普通护照","机动车驾驶证","储蓄卡","房屋租赁合同","学生证")[i],type=name,order=i,
                    pin=i<3,number="TEST-0000-001X",due=if(i==3)null else today.plusDays(if(i==1)21L else 700L+i)).saved(UUID.randomUUID().toString()))
            }
            accounts.forEachIndexed{i,a->add(WalletRow("pass:"+a.id,"pass",JSONObject().put("purpose",if(i==2)"工作账号" else "个人账号").put("order",i).toString()))}
        }
        setContent {
            var tab by remember{mutableIntStateOf(start)}
            val settings by model.settings.collectAsStateWithLifecycle()
            val data by model.page.collectAsStateWithLifecycle()
            val saved by model.wallet.collectAsStateWithLifecycle()
            val gate by session.state.collectAsStateWithLifecycle()
            var seeded by remember{mutableStateOf(false)}
            LaunchedEffect(Unit){
                if(!session.isInitialized()){
                    val random=java.security.SecureRandom()
                    session.unlock(CharArray(18){'0'+random.nextInt(10)},true)
                    accounts.forEach{a->
                        model.save(VaultEntry(a.id,a.title,a.username,ByteArray(18){'a'.code.toByte()}, "", "",a.category,1000,a.updatedAt,a.favorite),false,rows.first{it.id=="pass:"+a.id})
                    }
                    model.putRows(rows.filter{it.kind!="pass"})
                }
                if(session.state.value is VaultState.Unlocked)model.putRow(WalletRow("prefs","prefs",JSONObject().put("tiled",tiled).toString()))
                model.theme(if(light)ThemeMode.LIGHT else ThemeMode.DARK)
                seeded=true
            }
            val live=seeded && gate is VaultState.Unlocked
            val preview=if(live)saved?.rows?:rows else rows+WalletRow("prefs","prefs",JSONObject().put("tiled",tiled).toString())
            val transfer=rememberTransfer(model)
            VaultTheme(settings.theme,settings.accent) {
                SideEffect {
                    val bars=WindowCompat.getInsetsController(window,window.decorView)
                    bars.isAppearanceLightStatusBars=settings.theme==ThemeMode.LIGHT
                    bars.isAppearanceLightNavigationBars=bars.isAppearanceLightStatusBars
                }
                HapticHost(model.feedback)
                CompositionLocalProvider(LocalTransfer provides transfer){
                    WithServices(preview,model){
                        Scaffold{padding->
                            Box(Modifier.padding(padding).consumeWindowInsets(padding)){
                                VaultHome(model,if(live)data?.entries?:accounts else accounts,tab,{tab=it},{finish()},{},{},{},{})
                            }
                        }
                    }
                }
            }
        }
    }
}

