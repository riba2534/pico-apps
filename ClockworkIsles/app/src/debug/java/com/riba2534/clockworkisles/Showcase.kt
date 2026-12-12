package com.riba2534.clockworkisles

/** Independent rehearsal ledger and raw interval stream. Never use the real preference slots. */
class Showcase(private val designs: List<List<Part>>, private val log: (String)->Unit) {
    companion object {
        val modes = setOf("desk","wrong","retry","pause","half","turn","undo","restore","finish",
            "restart","bloom","coast","panel","hint","clearHint","reward","idle","play","solved","exit")
    }
    private val slots = arrayOfNulls<String>(2)
    private val save: (String)->Unit = { slots[game.book.generation.toInt() and 1]=it }
    lateinit var game: Assembly
        private set
    var phase = ""
        private set
    var view = V(0f,-.34f,-.585f)
        private set
    private var mode = ""
    private var ready = false
    private var time = 0f
    private var replay: Rehearsal? = null
    val pointer get() = replay?.pointer

    private fun fresh(level: Int) {
        slots.fill(null)
        game = Assembly(Ledger(designs).apply { this.level=level },save)
    }

    fun start(value: String) {
        require(value in modes)
        if (!::game.isInitialized) fresh(1)
        mode = value
        ready = false
        time = 0f
        phase = ""
        replay = null
        view = when (value) {
            "desk" -> V(0f,-.54f,-.74f)
            "turn","half","undo","restore","finish" -> V(-.115f,-.285f,-.397f)
            "coast" -> V(-.105f,-.35f,-.46f)
            "bloom" -> V(-.08f,-.25f,-.39f)
            else -> V(0f,-.34f,-.585f)
        }
        when (value) {
            "desk","idle","play","wrong","panel","reward" -> fresh(1)
            "hint" -> if (game.hint<0) game.primaryAction()
            "clearHint" -> if (game.hint>=0) game.primaryAction()
            "bloom" -> fresh(0)
            "coast" -> fresh(2)
            "pause" -> game.pause(true)
            "half" -> game.pause(false)
            "undo" -> game.undo()
            "restore" -> {
                game = Assembly(Ledger.restore(designs,*slots),save)
                game.redo()
            }
            "restart" -> game.restart()
        }
        replay = when (value) {
            "wrong" -> Rehearsal(game,1,true,true)
            "retry" -> Rehearsal(game,1,true)
            "half" -> Rehearsal(game,4,true)
            "finish","play","solved","bloom","coast","reward" -> Rehearsal(game,remote=true)
            else -> null
        }
        if (value=="idle" || value=="play") phase=value
    }

    fun advance(dt: Float) {
        if (dt<=0 || !dt.isFinite()) return
        time += dt.coerceAtMost(.1f)
        if (mode=="wrong" && ready) return
        if (mode=="play" && game.solved) game.undo()
        when {
            mode=="turn" && time<.53f -> game.tick(dt,null,Hand(Pose(FRONT*.45f),x=.72f))
            mode=="turn" && time<1.1f -> game.tick(dt,null,null)
            mode=="turn" -> Unit
            replay!=null -> replay!!.update(dt)
            else -> game.tick(dt,null,null)
        }
        if (ready) return
        val done = when (mode) {
            "wrong" -> game.returning==0 && game.page.mask==0 && game.status==Fit.TURN.feedback
            "retry" -> game.page.mask==1 && !game.busy
            "pause" -> game.paused && game.page.mask==1
            "half","restore" -> game.page.mask==15 && !game.busy
            "undo" -> game.page.mask==7 && game.page.future==listOf(3)
            "turn" -> game.baseYaw>.27f && time>=1.1f
            "finish","bloom","coast","solved","reward" -> game.solved && game.clock>.35f
            "hint" -> time>.2f && game.hint==0
            "clearHint" -> time>.2f && game.hint<0
            "restart" -> !game.solved && game.page.mask==0 && game.page.displayed
            else -> time>.2f
        }
        if (done) {
            if (mode=="finish") game.primaryAction()
            if (mode=="solved") phase="solved"
            ready=true
            log("mode=$mode ready level=${game.level} mask=${game.page.mask} solved=${game.solved} " +
                "shelf=${game.page.displayed} generation=${game.book.generation} view=$view synthetic=true")
        }
    }
}

/** Batch contiguous raw values. Pair N is wall nanoseconds and SDK delta seconds for one update. */
class Trace(private val emit: (String)->Unit) {
    private var phase = ""
    private var last = 0L
    private var seq = 0
    private var start = 0L
    private val wall = LongArray(16)
    private val sdk = FloatArray(16)
    private var count = 0

    fun sample(label: String, now: Long, delta: Float) {
        if (label!=phase) {
            end()
            phase=label
            last=now
            return
        }
        if (phase.isEmpty() || now<=last) return
        if (count==0) start=last
        wall[count]=now-last
        sdk[count++]=delta
        last=now
        if (count==wall.size) flush()
    }

    private fun flush() {
        if (count==0) return
        emit(buildString {
            append("phase=").append(phase).append(" seq=").append(seq).append(" startNs=").append(start)
            for (i in 0 until count) append(' ').append(wall[i]).append('/').append(sdk[i])
        })
        seq+=count
        count=0
    }

    fun end() {
        flush()
        phase=""
        seq=0
    }
}
