package myau.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;
import org.apache.logging.log4j.LogManager;

public final class ChatUtil {
    public static void sendFormatted(String text) {
        var mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && mc.ingameGUI != null)
            mc.thePlayer.addChatMessage(new ChatComponentText("§b[Myaulex] §r" + text.replace('&', '§')));
        else
            LogManager.getLogger("Myaulex").info(text);
    }
}
