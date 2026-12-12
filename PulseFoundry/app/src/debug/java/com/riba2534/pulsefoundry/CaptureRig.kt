package com.riba2534.pulsefoundry

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import java.util.concurrent.atomic.AtomicBoolean

/** Created only by the explicit, debug-only frame command, on the main thread. */
internal class CaptureRig {
    private val main=Handler(Looper.getMainLooper())
    private val provider=HMDTrackingProvider()
    private val received=AtomicBoolean()
    private var listening=false
    private var initial: CapturePose?=null
    val ready get()=initial!=null
    private val timeout=Runnable { stop(); Log.w("PulseReview","camera=unavailable") }
    private val sample=DataProvider.DataListener<HMDTrackingData> { data ->
        val anchor=data.anchor() ?: return@DataListener
        val q=data.hmdPose.rotation
        val pose=CapturePose.initial(anchor.eye,Orientation(q.x,q.y,q.z,q.w)) ?: return@DataListener
        if(received.compareAndSet(false,true)) main.post { fix(pose) }
    }

    fun request() {
        listening=true
        provider.addListener(sample)
        main.postDelayed(timeout,2500)
        provider.start()
    }

    fun stop() {
        if(!listening) return
        listening=false
        main.removeCallbacks(timeout)
        provider.removeListener(sample)
        provider.stop()
    }

    private fun fix(pose: CapturePose) {
        if(!listening) return
        stop()
        if(Studio.page!=Page.HOME) return
        initial=pose
        if(!place("seat")) initial=null
    }

    // Only read our own unminified app's scene handles. Keeping this adapter
    // here avoids any capture hooks in the production stage or input path.
    private fun handle(name: String): Any? =
        Studio::class.java.getDeclaredField(name).apply { isAccessible=true }.get(Studio)

    private fun apply(entity: Entity, pose: CapturePose) {
        val q=pose.rotation
        entity.transform().apply {
            setQuaternion(Quat(q.x,q.y,q.z,q.w))
            setPosition(pose.at.vector())
        }
    }

    fun place(view: String): Boolean {
        val eye=initial ?: return false
        val camera=CapturePose.views[view] ?: return false
        return try {
            val room=handle("room") as? Room ?: return false
            val desk=handle("control") as? Entity ?: return false
            val clock=handle("meter") as? Entity ?: return false
            apply(room.root,eye.room(camera))
            apply(desk,eye.panel(CapturePose.desk))
            apply(clock,eye.panel(CapturePose.meter))
            Log.i("PulseReview","camera=ready view=$view fixed=true")
            true
        } catch (_: Exception) {
            Studio.place()
            Log.w("PulseReview","camera=unavailable")
            false
        }
    }
}
