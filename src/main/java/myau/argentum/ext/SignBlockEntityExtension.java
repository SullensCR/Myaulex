package myau.argentum.ext;

import myau.argentum.render.blockentity.SignText;

public interface SignBlockEntityExtension {
    SignText argentum$getBakedText();
    void argentum$setBakedText(SignText text);
}
