package myau.events;

import myau.event.events.Event;

/** Client-thread server correction, with relative angles already resolved. */
public final class PlayerCorrectionEvent implements Event {
    public float yaw, pitch;
    public PlayerCorrectionEvent(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }
}
