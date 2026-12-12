package com.riba2534.clockworkisles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter

data class Hud(
    val title: String = "榫间奇境", val note: String = "", val helper: String = "",
    val complete: Boolean = false, val stopped: Boolean = false, val muted: Boolean = false,
    val hint: Boolean = false, val split: Boolean = false, val inspecting: Boolean = false,
    val displayed: Boolean = false, val assistNote: String? = null
) {
    companion object {
        fun snapshot(g: Assembly): Hud {
            val page = g.page
            val n = page.past.size
            val tutorial = when {
                g.paused -> "工作台已暂停 · 进度自动保留"
                g.held>=0 -> "按 A / X 每次转 45°，对准榫口后松开扳机"
                g.solved -> "装配完成 · 捏握把旋转欣赏，撤销可逐层拆卸"
                n==0 -> "按住扳机抓取底座，远处可瞄准取件 · B / Y 提示"
                n==1 -> "摇杆左右转台，上下缩放 · 按下摇杆重新校准"
                n==2 -> "双握把旋转或拉开缩放 · 空手按 A / X 拆回上一件"
                else -> "侧榫从正面插入，平榫从上方落下 · 松开扳机就位"
            }
            val result = when (page.record) {
                1 -> " · 手柄已通关"
                2 -> " · 辅助已通关"
                3 -> " · 两种方式已通关"
                else -> ""
            }
            val mode = if (page.assisted) "辅助" else "手柄"
            val chosen = when {
                g.held>=0 -> "手柄持件中"
                g.pick>=0 -> g.pieces[g.pick].name+" · 已转 "+g.turns*45+"°"
                g.busy -> "请稍候"
                g.solved -> "点「返回」查看成品"
                else -> "点「换件」选取托盘拼块"
            }
            val note = when {
                g.returning>=0 -> (if (g.status==Fit.TURN.feedback) "朝向不对" else "未装好")+"，正在退回托盘"
                g.busy && g.pick>=0 -> "正在试装，请稍候"
                g.busy && n<=2 -> "正在落榫，请稍候"
                g.status==Fit.TURN.feedback -> if (g.pick>=0) "朝向不对，在辅助里点「转 45°」再点「试装」"
                    else "朝向不对，重新抓起零件再转向"
                g.pick>=0 && g.status==g.pieces[g.pick].name -> "点「试装」检查朝向，或点「转 45°」调整"
                g.held<0 && g.status==Fit.FAR.feedback -> "重新抓起零件，靠近榫口再松开"
                page.displayed && g.status=="上弦完成 · 可收入展架" -> "已放上后方展架 · 重开仍保留"
                g.status.endsWith("已就位") && n<=2 -> tutorial
                else -> g.status.ifBlank { tutorial }
            }
            val assistNote = when {
                g.held>=0 || g.busy || g.pick>=0 -> null
                g.solved -> "装配完成"
                else -> "先选零件，再调整朝向"
            }
            return Hud(titles[g.level]+"    $n / ${g.pieces.size} · "+mode+result,
                note,chosen,g.solved,g.paused,g.book.muted,g.hint>=0,g.split,g.inspecting,page.displayed,assistNote)
        }
    }
}

/** Publish one complete frame. Each reader subscribes only to the fields it draws. */
@Stable
internal class FolioState {
    var frame by mutableStateOf(Hud())
    var primary by mutableStateOf<PrimaryCommand?>(null)
        private set
    private var owner: Assembly? = null
    private var wasDemo = false
    private var lastMark = -1L
    private var sceneMark = -1L

    fun sync(game: Assembly, demo: Boolean): Boolean {
        val same = owner===game && wasDemo==demo
        if (same && lastMark==game.mark) return false
        frame = if (same && sceneMark==game.sceneMark) {
            // Only the held part's verdict changed. Keep the title and controls.
            frame.copy(note=game.status)
        } else {
            val state = Hud.snapshot(game)
            primary = PrimaryCommand(game)
            if (demo) state.copy(title="演示 · "+state.title.substringBefore(" · 手柄")) else state
        }
        owner = game
        wasDemo = demo
        lastMark = game.mark
        sceneMark = game.sceneMark
        return true
    }

    private fun <T> field(read: (Hud)->T) =
        derivedStateOf(structuralEqualityPolicy()) { read(frame) }

    val title by field(Hud::title)
    val note by field(Hud::note)
    val assistNote by field(Hud::assistNote)
    val helper by field(Hud::helper)
    val complete by field(Hud::complete)
    val stopped by field(Hud::stopped)
    val muted by field(Hud::muted)
    val hint by field(Hud::hint)
    val split by field(Hud::split)
    val inspecting by field(Hud::inspecting)
    val displayed by field(Hud::displayed)
}

@Composable
fun Key(label: String, click: ()->Unit) {
    Button(onClick=click,size=ButtonDefaults.Small) { Text(label) }
}

@Composable
fun Bar(content: @Composable RowScope.()->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}

private val instructions = listOf(
    "对准底座，扣住扳机抓取。远取时上下推摇杆调远近。",
    "远取时先捏住握把，再按 A / X，每次转 45°。\n握把锁定零件在托盘上的朝向，之前转腕的角度不会保留。",
    "从开口靠近，轻震后松开。转错或顺序不对会自动退回。",
    "捏握把横移转台，双手拉开缩放。单手直接用摇杆。",
    "按下摇杆重定桌面。无手柄用「辅助」，两种记录分开。"
)

@Composable
private fun Heading(hud: FolioState, trim: Color) {
    Text(hud.title,style=PicoTheme.typography.headlineSmall,color=trim)
}

@Composable
private fun Message(hud: FolioState, page: Int, step: Int) {
    Text(when {
        hud.stopped -> "已暂停 · 松开手柄再继续"
        page==2 -> hud.assistNote ?: hud.note
        page==3 -> instructions[step]
        page==4 -> "重开本件会清空当前步骤，保留通关记录与展品。"
        else -> hud.note
    },style=PicoTheme.typography.titleMedium,color=Color.White,textAlign=TextAlign.Center)
}

@Composable
private fun InkSlot(mount: InkMount, index: Int, label: ()->String, placeholder: @Composable ()->Unit,
                    fallback: @Composable ()->Unit) {
    val converter = LocalPhysicalLengthConverter.current
    val width = if (index==2) Modifier else Modifier.fillMaxWidth()
    Box(width.onGloballyPositioned { coords ->
        val root = coords.findRootCoordinates().size
        val size = coords.size
        val p = coords.positionInRoot()
        val meter = with(converter) { dpToLength(1f.toDp(),LengthUnit.Meters) }
        mount.measure(index,InkBox((p.x+(size.width-root.width)*.5f)*meter,
            ((root.height-size.height)*.5f-p.y)*meter,size.width*meter,size.height*meter))
    }.clearAndSetSemantics { contentDescription=label() },contentAlignment=Alignment.Center) {
        placeholder()
        if (!mount.visible) fallback()
    }
}

@Composable
private fun PrimaryKey(session: Session, mount: InkMount?) {
    val hud = session.hud
    // Native text keeps the command it was composed with. The atlas publishes its own
    // command after a successful upload, without subscribing this button to text updates.
    val painted = mount?.withAction==true && mount.visible
    val native = if (painted) null else hud.primary
    val enabled = !hud.displayed || !hud.complete
    val label = { native?.label ?: primaryLabel(hud.complete,hud.hint,hud.displayed) }
    val click = {
        val shown = if (painted) mount?.primary else native
        if (enabled && shown?.enabled==true) session.commands.offer(shown)
        Unit
    }
    Button(onClick=click,enabled=enabled,size=ButtonDefaults.Small) {
        if (mount?.withAction==true) {
            InkSlot(mount,2,label,{ Text("放上展架",color=Color.Transparent) }) { Text(label()) }
        } else Text(label())
    }
}

@Composable
fun Folio(session: Session) {
    val hud = session.hud
    var page by remember { mutableIntStateOf(0) }
    var step by remember { mutableIntStateOf(0) }
    val trim = Color(0xFFEFC888)
    val shape = RoundedCornerShape(30.dp)
    val progress = session.progress
    val ink = session.ink
    val mount = if (progress==100 && page==0 && !hud.stopped && !hud.split && !hud.inspecting &&
        ink.available && ink.enabled) {
        val withAction = ink.withAction
        val slot = remember(withAction) { InkMount(withAction) }
        DisposableEffect(slot) {
            ink.mount=slot
            onDispose { if (ink.mount===slot) ink.mount=null }
        }
        slot
    } else null
    fun run(action: (Assembly)->Unit) { session.commands.offer(action) }
    Column(
        with(session.hooks) { Modifier.fillMaxSize().observePanel() }.background(Color(0xEA102D36),shape)
            .border(2.dp,Color(0xD0CA9A5A),shape).padding(horizontal=20.dp,vertical=12.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp,Alignment.CenterVertically),
        horizontalAlignment=Alignment.CenterHorizontally
    ) {
        if (mount==null) Heading(hud,trim)
        else InkSlot(mount,0,{ hud.title },{
            Text("榫间奇境",style=PicoTheme.typography.headlineSmall,color=Color.Transparent)
        }) { Heading(hud,trim) }
        if (progress<100) {
            Text(if (progress<0) "工坊资源加载失败，请重新进入" else "正在组装工作台   $progress%",color=Color.White)
            Box(Modifier.fillMaxWidth(.74f).height(8.dp).background(Color(0x5529797F))) {
                Box(Modifier.fillMaxWidth((progress/100f).coerceIn(.02f,1f)).height(8.dp).background(trim))
            }
            return@Column
        }
        if (mount==null) Message(hud,page,step)
        else InkSlot(mount,1,{ hud.note },{
            Text("榫口",style=PicoTheme.typography.titleMedium,color=Color.Transparent)
        }) { Message(hud,page,step) }
        when {
            hud.stopped -> Bar {
                Key("继续拼装") { run { it.pause(false) } }
                Key("校准桌面") { run { it.center(); it.recalibrate=true } }
            }
            hud.split || hud.inspecting -> Bar {
                Key(if (hud.split) "合拢" else "分层拆解") { run { it.explode() } }
                if (hud.inspecting) Key("回到本局") { run { it.review() } }
            }
            page==0 -> {
                Bar {
                    PrimaryKey(session,mount)
                    Key("撤销") { run { it.undo() } }
                    Key("重做") { run { it.redo() } }
                    Key("暂停") { run { it.pause(true) } }
                }
                Bar {
                    Key("切换机关") { page=1 }
                    Key("辅助") { page=2 }
                    Key("教学") { page=3; step=0 }
                    Key("工具") { page=5 }
                }
            }
            page==1 -> Bar {
                listOf("莲花匣","水磨坊","回光塔").forEachIndexed { i,name ->
                    Key(name) { run { it.change(i) }; page=0 }
                }
                Key("返回") { page=0 }
            }
            page==2 -> {
                Text("辅助拼装    "+hud.helper,style=PicoTheme.typography.titleMedium,color=trim)
                Bar {
                    Key("换件") { run { it.select() } }
                    Key("转 45°") { run { it.turnPiece() } }
                    Key("试装") { run { it.trySelected() } }
                    Key("返回") { page=0; run { if (!it.busy) it.cancel() } }
                }
            }
            page==3 -> Bar {
                Key("上一步") { step=maxOf(0,step-1) }
                Key(if (step==4) "开始拼装" else "下一步") { if (step==4) page=0 else step++ }
                Key("返回") { page=0 }
            }
            page==4 -> Bar {
                Key("确认重开") { run { it.restart() }; page=0 }
                Key("取消") { page=0 }
            }
            else -> {
                Bar {
                    Key("校准") { run { it.center(); it.recalibrate=true } }
                    Key(if (hud.muted) "恢复声震" else "静音静震") { run { it.mute() } }
                    Key("重开") { page=4 }
                    Key("返回") { page=0 }
                }
                Bar {
                    Key("分层拆解") { run { it.explode() }; page=0 }
                    if (hud.displayed) Key("重看展品") { run { it.review() }; page=0 }
                }
                session.hooks.Tools(session)
            }
        }
    }
}
