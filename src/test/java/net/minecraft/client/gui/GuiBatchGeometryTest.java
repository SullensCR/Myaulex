package net.minecraft.client.gui;

import java.nio.FloatBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.junit.Test;
import static org.junit.Assert.*;

public class GuiBatchGeometryTest
{
    @Test public void iconEmitterAppendsOrderedQuadsWithoutFinishingTheCallerBuffer()
    {
        Gui gui = new Gui();
        gui.zLevel = -3.25F;
        WorldRenderer vertices = new WorldRenderer(40);
        vertices.begin(7, DefaultVertexFormats.POSITION_TEX);
        gui.drawTexturedModalRect(vertices, -4, 17, 34, 9, 9, 9);
        gui.drawTexturedModalRect(vertices, 4, 17, 25, 18, 9, 9);
        vertices.finishDrawing();
        assertEquals(8, vertices.getVertexCount());
        FloatBuffer data = vertices.getByteBuffer().duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int[] icon : new int[][]{{-4,17,34,9},{4,17,25,18}})
        {
            for (int[] corner : new int[][]{{0,9},{9,9},{9,0},{0,0}})
            {
                assertEquals((float)(icon[0]+corner[0]), data.get(), 0F);
                assertEquals((float)(icon[1]+corner[1]), data.get(), 0F);
                assertEquals(-3.25F, data.get(), 0F);
                assertEquals((icon[2]+corner[0])/256F, data.get(), 0F);
                assertEquals((icon[3]+corner[1])/256F, data.get(), 0F);
            }
        }
    }
}
