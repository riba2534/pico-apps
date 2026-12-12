package com.riba2534.pulsefoundry;

import com.pico.spatial.core.math.Quat;
import com.pico.spatial.core.math.Vector3;
import com.pico.spatial.tracking.controller.ControllerPose;
import com.pico.spatial.tracking.controller.ControllerTrackingData;

/** Construct the SDK's immutable callback payload on the host without starting tracking. */
final class TrackingPacket {
    private static ControllerPose pose(P p, Quat rotation) {
        return p == null ? null : new ControllerPose(new Vector3(p.getX(), p.getY(), p.getZ()), rotation);
    }

    static ControllerTrackingData data(P left, P right, float yaw, long ns) {
        Quat q = new Quat(0, (float)Math.sin(yaw/2), 0, (float)Math.cos(yaw/2));
        return new ControllerTrackingData(pose(left, q), pose(right, q), ns);
    }
}
