package net.minecraft.network;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.play.server.S3FPacketCustomPayload;
import net.minecraft.util.IThreadListener;

public class PacketThreadUtil
{
    public static <T extends INetHandler> void checkThreadAndEnqueue(final Packet<T> p_180031_0_, final T p_180031_1_, IThreadListener p_180031_2_) throws ThreadQuickExitException
    {
        if (!p_180031_2_.isCallingFromMinecraftThread())
        {
            if (p_180031_0_ instanceof S3FPacketCustomPayload payload)
            {
                enqueuePayload(p_180031_0_, p_180031_1_, p_180031_2_, payload);
            }
            else
            {
                p_180031_2_.addScheduledTask(new Runnable()
                {
                    public void run()
                    {
                        p_180031_0_.processPacket(p_180031_1_);
                    }
                });
            }
            throw ThreadQuickExitException.INSTANCE;
        }
    }

    private static <T extends INetHandler> void enqueuePayload(
            Packet<T> packet, T handler, IThreadListener threadListener, S3FPacketCustomPayload payload)
    {
        AtomicInteger ownership = new AtomicInteger(); // queued, running, or terminal
        Runnable scheduled = new Runnable()
        {
            public void run()
            {
                if (!ownership.compareAndSet(0, 1))
                {
                    return;
                }

                try
                {
                    packet.processPacket(handler);
                }
                finally
                {
                    ownership.set(2);
                    payload.releaseData();
                }
            }
        };
        com.google.common.util.concurrent.ListenableFuture<?> task;
        try
        {
            task = threadListener.addScheduledTask(scheduled);
        }
        catch (RuntimeException | Error failure)
        {
            if (ownership.compareAndSet(0, 2))
            {
                payload.releaseData();
            }
            throw failure;
        }
        task.addListener(() -> {
            if (task.isCancelled() && ownership.compareAndSet(0, 2))
            {
                payload.releaseData();
            }
        }, Runnable::run);
    }
}
