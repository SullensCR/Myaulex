package myau.events;

import myau.event.events.Event;

/** Client-thread input frame, after physical mouse movement and before camera/world drawing. */
public record FrameEvent(float partialTicks, double elapsedSeconds,
                         float manualYaw, float manualPitch) implements Event {}
