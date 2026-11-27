package myau.events;

import myau.event.events.Event;
import net.minecraft.client.gui.GuiScreen;

/** Fired when a screen becomes current, after vanilla releases the key bindings and before the player updates. */
public record ScreenOpenedEvent(GuiScreen screen) implements Event {}
