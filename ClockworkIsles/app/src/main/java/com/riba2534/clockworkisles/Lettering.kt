package com.riba2534.clockworkisles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** The ink follows the actual measured text boxes, not an assumed SDK pixel density. */
internal data class InkBox(val x: Float, val y: Float, val width: Float, val height: Float) {
    fun valid() = width>0f && height>0f && abs(x)+width*.5f<2f && abs(y)+height*.5f<1f
}
internal data class InkLayout(val title: InkBox, val note: InkBox, val action: InkBox?)
internal class InkMount(val withAction: Boolean) {
    private val boxes = arrayOfNulls<InkBox>(3)
    @Volatile var primary: PrimaryCommand? = null
    @Volatile var layout: InkLayout? = null
        private set
    var visible by mutableStateOf(false)
    fun measure(i: Int, box: InkBox) {
        if (boxes[i]==box) return
        boxes[i] = box
        val count = if (withAction) 3 else 2
        layout = if ((0 until count).all { boxes[it]?.valid()==true })
            InkLayout(boxes[0]!!,boxes[1]!!,boxes[2]) else null
    }
}

internal class InkState {
    var available by mutableStateOf(false)
    var enabled by mutableStateOf(false)
    var withAction by mutableStateOf(false)
    @Volatile var mount: InkMount? = null

    // The game can switch layers before Compose disposes the measured home page.
    fun forFrame(frame: Hud): InkMount? {
        if (!available || !enabled || frame.stopped || frame.split || frame.inspecting) return null
        return mount?.takeIf { it.withAction==withAction }
    }
}

private enum class Primary(val label: String) {
    SHOW("提示"), HIDE("收起提示"), DISPLAY("放上展架"), SHELVED("已上架")
}

private fun primary(complete: Boolean, hint: Boolean, displayed: Boolean) = when {
    complete && displayed -> Primary.SHELVED
    complete -> Primary.DISPLAY
    hint -> Primary.HIDE
    else -> Primary.SHOW
}

internal fun primaryLabel(complete: Boolean, hint: Boolean, displayed: Boolean) =
    primary(complete,hint,displayed).label

/** Keep the action that was presented, even if another command runs before this one. */
internal class PrimaryCommand(private val owner: Assembly) : (Assembly)->Unit {
    private val level = owner.level
    private val scene = owner.sceneMark
    private val action = primary(owner.solved,owner.hint>=0,owner.page.displayed)
    val label get() = action.label
    val enabled get() = action!=Primary.SHELVED

    override fun invoke(game: Assembly) {
        if (game!==owner || game.level!=level || game.sceneMark!=scene ||
            game.paused || game.busy || game.split || game.inspecting) return
        if (primary(game.solved,game.hint>=0,game.page.displayed)!=action) return
        when (action) {
            Primary.SHELVED -> Unit
            Primary.DISPLAY -> if (game.page.done && !game.page.displayed) game.display()
            Primary.SHOW, Primary.HIDE -> game.suggest()
        }
    }
}

internal fun Assembly.primaryAction() {
    PrimaryCommand(this).invoke(this)
}

internal class GlyphBook(layouts: List<List<Part>>) {
    // Only in-game labels use the atlas. Other pages retain live Compose text.
    private val heading = (Hud().title+titles.joinToString("")+"演示 · 0123456789/手柄辅助已通关两种方式").toSet().joinToString("")
    private val body = (layouts.flatten().joinToString("") { it.name } +
        Fit.entries.joinToString("") { it.feedback } +
        " · 0123456789/ABXY°「」，。" +
        "按住扳机抓取底座远处可瞄准件提示摇杆左右转台上下缩放下重新校双握把旋转或拉开空手拆回一" +
        "侧榫从正面插入平从方落松开就位装配完成捏欣赏撤销逐层卸" +
        "先捏住握把锁定托盘上的朝向再按每次度想用腕转先开轻震感到" +
        "上弦完成可收入展架已放后方重仍保留先找从正面沿轴插入" +
        "装好至少两件后即可查看分层提示收起正在退回托盘未朝向不对重新抓零件再转向" +
        "辅助里点转试装请稍候检查或调整靠近榫口再松开" +
        "展品重看不影响本局进度可以转台合拢继续拼装工作台已暂停自动保留提示" +
        "手柄持件中点「返回」查看成品选取托盘拼块先选零件再调整朝向").toSet().joinToString("")
    val glyphs = heading+body
    val width = COLS*CELL
    val height = ((glyphs.length+COLS-1)/COLS)*CELL*2
    fun gold(i: Int) = i<heading.length
    fun index(c: Char, title: Boolean): Int {
        if (title) return heading.indexOf(c)
        val i = body.indexOf(c)
        return if (i<0) -1 else i+heading.length
    }
    fun centerX(i: Int) = (i%COLS+.5f)*CELL
    fun centerY(i: Int) = (i/COLS+.5f)*CELL
    companion object {
        const val CELL = 56
        const val COLS = 24
        const val SIZE = 40f
        const val HEIGHT = 50f
        fun advance(c: Char) = when {
            c==' ' -> 12f
            c in '0'..'9' -> 28f
            c in 'A'..'Z' -> 34f
            c=='/' || c=='·' || c=='°' -> 24f
            else -> 44f
        }
    }
}

/** One persistent, indexed stream, using the same POSITION/NORMAL/UV0/COLOR layout as the workshop. */
internal class InkMesh(private val book: GlyphBook) {
    private val buffer = ByteBuffer.allocate(80*4*48).order(ByteOrder.LITTLE_ENDIAN)
    private val indices = ByteBuffer.allocate(80*6*4).order(ByteOrder.LITTLE_ENDIAN).apply {
        repeat(80) { i -> for (j in intArrayOf(0,1,2,0,2,3)) putInt(i*4+j) }
    }
    val mesh = Mesh(Bounds(V(-2f,-1f,0f),V(2f,1f,0f)),buffer.array(),indices.array())
    // Separate the transparent entities' origins, keeping the same glyph plane.
    fun origin(panel: Pose) = panel.at(FRONT*.004f)
    private var previous: InkLayout? = null
    private var title = ""
    private var note = ""
    private var action = ""
    var quads = 0
        private set

    init {
        repeat(80*4) {
            buffer.position(it*48+20)
            buffer.putFloat(1f) // normal +Z
            buffer.position(it*48+32)
            repeat(4) { buffer.putFloat(1f) } // opaque white, including inactive vertices
        }
    }

    private fun vertex(x: Float,y: Float,u: Float,v: Float) {
        val k = buffer.position()
        buffer.putFloat(x).putFloat(y).putFloat(0f)
        buffer.position(k+24)
        buffer.putFloat(u).putFloat(v)
        buffer.position(k+48)
    }

    private fun line(text: String, box: InkBox, heading: Boolean) {
        var total = 0f
        for (c in text) total += GlyphBook.advance(c)
        val unit = min(box.width/total,box.height/GlyphBook.HEIGHT)
        val h = GlyphBook.HEIGHT*.5f
        var x = box.x-total*unit*.5f
        for (c in text) {
            val w = GlyphBook.advance(c)*.5f
            val end = x+2*w*unit
            if (c!=' ') {
                val id = book.index(c,heading)
                require(id>=0)
                val left = (book.centerX(id)-w)/book.width
                val right = (book.centerX(id)+w)/book.width
                val top = (book.centerY(id)-h)/book.height
                val bottom = (book.centerY(id)+h)/book.height
                vertex(x,box.y-h*unit,left,bottom)
                vertex(end,box.y-h*unit,right,bottom)
                vertex(end,box.y+h*unit,right,top)
                vertex(x,box.y+h*unit,left,top)
            }
            x = end
        }
    }

    fun update(frame: Hud, layout: InkLayout): Boolean {
        val key = if (layout.action==null) "" else primaryLabel(frame.complete,frame.hint,frame.displayed)
        if (previous==layout && title==frame.title && note==frame.note && action==key) return false
        buffer.clear()
        line(frame.title,layout.title,true)
        line(frame.note,layout.note,false)
        if (layout.action!=null) line(key,layout.action,false)
        val count = buffer.position()/(4*48)
        if (count<quads) repeat(4*(quads-count)) { vertex(0f,0f,0f,0f) }
        quads = count
        title = frame.title
        note = frame.note
        action = key
        previous = layout
        return true
    }
}
