package myau.presence;

import java.util.Arrays;

/**
 * Immutable Rich Presence input captured on the client thread.
 *
 * <p>The presence worker never reads {@code Minecraft}. A capture is a plain snapshot, so a slow
 * Discord socket or a favicon upload cannot stall game ticks or settings changes.</p>
 */
public record PresenceView(boolean enabled, boolean advertise, boolean shareServer, boolean showIcon,
                           Screen screen, String serverAddress, byte[] faviconPng) {
    public enum Screen { MENU, SINGLEPLAYER, SERVER }

    /** The disabled snapshot; the worker clears the published activity when it sees this. */
    public static final PresenceView DISABLED =
            new PresenceView(false, false, false, false, Screen.MENU, "", null);

    public PresenceView {
        serverAddress = serverAddress == null ? "" : serverAddress;
        faviconPng = faviconPng == null ? null : faviconPng.clone();
    }

    @Override
    public byte[] faviconPng() {
        return this.faviconPng == null ? null : this.faviconPng.clone();
    }

    public boolean sameAs(PresenceView other) {
        return other != null
                && this.enabled == other.enabled
                && this.advertise == other.advertise
                && this.shareServer == other.shareServer
                && this.showIcon == other.showIcon
                && this.screen == other.screen
                && this.serverAddress.equals(other.serverAddress)
                && Arrays.equals(this.faviconPng, other.faviconPng);
    }
}
