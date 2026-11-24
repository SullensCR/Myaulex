package myau.render.ui;

import myau.Myau;
import myau.config.ClientSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.PositionedSound;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.util.ResourceLocation;

/** Small, client-local sound cues for explicit UI actions. */
public final class UiSounds {
    public enum Cue { TAP, ON, OFF, OPEN, CLOSE }

    public record SoundSpec(String event, float volume, float pitch) {}

    private UiSounds() {}

    /** Stored pack token; Default is the only pack, and any other token keeps the Default cues. */
    public static SoundSpec definition(String pack, Cue cue, int volumePercent) {
        return definition(cue, volumePercent);
    }

    public static SoundSpec definition(Cue cue, int volumePercent) {
        int clampedVolume = Math.max(0, Math.min(100, volumePercent));
        String event;
        float pitch;
        switch (cue) {
            case TAP -> { event = "ui.tap"; pitch = 1.0F; }
            case ON -> { event = "ui.toggle"; pitch = 1.04F; }
            case OFF -> { event = "ui.toggle"; pitch = 0.96F; }
            case OPEN -> { event = "ui.panel"; pitch = 1.03F; }
            case CLOSE -> { event = "ui.panel"; pitch = 0.97F; }
            default -> throw new IllegalArgumentException("Unknown UI sound cue: " + cue);
        }
        return new SoundSpec(event, clampedVolume / 100.0F, pitch);
    }

    public static void play(Cue cue) {
        try { playAvailable(cue); }
        catch (RuntimeException | LinkageError unavailable) {
            // Audio is optional feedback; a failed device must not reject the UI action.
        }
    }

    private static void playAvailable(Cue cue) {
        if (cue == null || !Myau.ready()) return;
        ClientSettings settings = Myau.settings();
        if (!settings.uiSounds.getValue()) return;
        int volumePercent = settings.uiSoundVolume.getValue();
        if (volumePercent <= 0) return;

        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null) return;
        SoundHandler handler = minecraft.getSoundHandler();
        if (handler == null) return;

        SoundSpec spec = definition(settings.uiSoundPack.getModeString(), cue, volumePercent);
        ResourceLocation location = new ResourceLocation("myau", spec.event());
        if (handler.getSound(location) == null) return;
        handler.playSound(new UiSound(location, spec.volume(), spec.pitch()));
    }

    private static final class UiSound extends PositionedSound {
        private UiSound(ResourceLocation location, float volume, float pitch) {
            super(location);
            this.volume = volume;
            this.pitch = pitch;
            this.attenuationType = ISound.AttenuationType.NONE;
        }
    }
}
