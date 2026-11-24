package myau.render.serverlist;

import java.util.List;
import myau.render.ui.UiMotion;
import myau.render.ui.UiTransition;

/** Presentation-only tracks; newer status replies replace the pending MOTD during fade-out. */
public final class ServerCardMotion {
    public record Frame(float width,float saturation,float opacity,List<String> lines) {}
    private final UiTransition width=new UiTransition(140_000_000L,250),saturation=new UiTransition(160_000_000L,0),opacity=new UiTransition(70_000_000L,1);
    private List<String> shown=List.of();
    private UiMotion.Mode mode;
    public Frame update(List<String> lines,float targetWidth,boolean online,UiMotion.Mode nextMode,long now) {
        if(mode==null) {
            shown=List.copyOf(lines);width.snap(targetWidth);saturation.snap(online?1:0);
        } else if(mode!=nextMode) { width.finish();saturation.finish();opacity.finish(); }
        mode=nextMode;
        width.set(targetWidth,UiMotion.duration(mode,140,true)*1_000_000L,now);
        saturation.set(online?1:0,UiMotion.duration(mode,160,false)*1_000_000L,now);
        if(mode==UiMotion.Mode.OFF) { shown=List.copyOf(lines);opacity.snap(1); }
        else if(shown.equals(lines))opacity.set(1,UiMotion.duration(mode,100,false)*1_000_000L,now);
        else {
            opacity.set(0,UiMotion.duration(mode,70,false)*1_000_000L,now);
            if(opacity.isSettled(now)) { shown=List.copyOf(lines);opacity.set(1,UiMotion.duration(mode,100,false)*1_000_000L,now); }
        }
        return new Frame(width.value(now),saturation.value(now),opacity.value(now),shown);
    }
}
