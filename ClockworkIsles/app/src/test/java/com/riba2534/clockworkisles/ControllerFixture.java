package com.riba2534.clockworkisles;

import com.pico.spatial.core.math.Quat;
import com.pico.spatial.core.math.Vector3;
import com.pico.spatial.tracking.controller.ControllerAction;
import com.pico.spatial.tracking.controller.ControllerActionData;
import com.pico.spatial.tracking.controller.ControllerPose;
import com.pico.spatial.tracking.controller.ControllerTrackingData;
import com.pico.spatial.tracking.controller.ThumbstickValue;

/** Java constructors for the same SDK packets delivered by ControllerTrackingProvider. */
final class ControllerFixture {
    static Hand feed(Input input, int side, Pose pose, float trigger, boolean rotate) {
        return send(input,side,pose,trigger,rotate,InputKt.getPanelPose());
    }

    static Hand send(Input input, int side, Pose pose, float trigger, boolean rotate, Pose panel) {
        return send(input,side,pose,trigger,rotate,panel,true);
    }

    static Hand send(Input input, int side, Pose pose, float trigger, boolean rotate, Pose panel, boolean lock) {
        V p = pose.getP();
        Q q = pose.getQ();
        ControllerPose tracked = new ControllerPose(
            new Vector3(p.getX(),p.getY(),p.getZ()), new Quat(q.getX(),q.getY(),q.getZ(),q.getW()));
        ControllerAction action = new ControllerAction(
            rotate && side==0,false,false,false,rotate && side==1,false,false,false,
            false,false,trigger,false,lock ? .8f : 0f,false,false,new ThumbstickValue(0f,0f));
        input.update(new ControllerTrackingData(tracked,tracked,System.nanoTime()));
        input.update(new ControllerActionData(action,action));
        return input.hand(side,System.nanoTime(),new Pose(new V(),new Q(),1f),panel);
    }
}
