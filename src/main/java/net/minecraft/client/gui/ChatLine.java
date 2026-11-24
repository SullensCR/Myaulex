package net.minecraft.client.gui;

import net.minecraft.util.IChatComponent;

public class ChatLine
{
    /** GUI Update Counter value this Line was created at */
    private final int updateCounterCreated;
    private final IChatComponent lineString;

    /**
     * int value to refer to existing Chat Lines, can be 0 which means unreferrable
     */
    private final int chatLineID;
    private final long messageId;

    public ChatLine(int p_i45000_1_, IChatComponent p_i45000_2_, int p_i45000_3_)
    {
        this(p_i45000_1_, p_i45000_2_, p_i45000_3_, 0L);
    }

    public ChatLine(int updateCounter, IChatComponent component, int chatLineId, long messageId)
    {
        this.lineString = component;
        this.updateCounterCreated = updateCounter;
        this.chatLineID = chatLineId;
        this.messageId = messageId;
    }

    public IChatComponent getChatComponent()
    {
        return this.lineString;
    }

    public int getUpdatedCounter()
    {
        return this.updateCounterCreated;
    }

    public int getChatLineID()
    {
        return this.chatLineID;
    }

    public long getMessageId()
    {
        return this.messageId;
    }
}
