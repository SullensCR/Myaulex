package myau.events;

import myau.event.events.Event;

/** Local displacement immediately before collision resolution. */
public final class MoveEvent implements Event {
    public double x, y, z;
    public MoveEvent(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }
}
