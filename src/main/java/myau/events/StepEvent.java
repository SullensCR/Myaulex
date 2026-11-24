package myau.events;

import myau.event.events.Event;

/** Post-step bounding-box rise, before the entity position is synchronized. */
public record StepEvent(double height) implements Event {}
