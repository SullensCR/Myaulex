package myau.argentum.ext;

import myau.argentum.render.blockentity.SlotSheet;

public interface SkullBlockEntityExtension {
    SlotSheet.Entry argentum$getBakedHead();
    void argentum$setBakedHead(SlotSheet.Entry entry);
}
