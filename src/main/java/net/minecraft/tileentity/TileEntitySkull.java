package net.minecraft.tileentity;

import com.google.common.collect.Iterables;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.util.UUID;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.StringUtils;

public class TileEntitySkull extends TileEntity implements myau.argentum.ext.SkullBlockEntityExtension
{
    private int skullType;
    private int skullRotation;
    private GameProfile playerProfile = null;
    private volatile myau.argentum.render.blockentity.SlotSheet.Entry argentum$bakedHead;

    @Override public myau.argentum.render.blockentity.SlotSheet.Entry argentum$getBakedHead() { return this.argentum$bakedHead; }
    @Override public void argentum$setBakedHead(myau.argentum.render.blockentity.SlotSheet.Entry entry) { this.argentum$bakedHead = entry; }

    public void writeToNBT(NBTTagCompound compound)
    {
        super.writeToNBT(compound);
        compound.setByte("SkullType", (byte)(this.skullType & 255));
        compound.setByte("Rot", (byte)(this.skullRotation & 255));

        if (this.playerProfile != null)
        {
            NBTTagCompound nbttagcompound = new NBTTagCompound();
            NBTUtil.writeGameProfile(nbttagcompound, this.playerProfile);
            compound.setTag("Owner", nbttagcompound);
        }
    }

    public void readFromNBT(NBTTagCompound compound)
    {
        int oldType = this.skullType;
        int oldRotation = this.skullRotation;
        GameProfile oldProfile = this.playerProfile;
        myau.argentum.render.blockentity.SlotSheet.Entry oldEntry = this.argentum$bakedHead;
        this.argentum$bakedHead = null;
        super.readFromNBT(compound);
        this.skullType = compound.getByte("SkullType");
        this.skullRotation = compound.getByte("Rot");

        if (this.skullType == 3)
        {
            if (compound.hasKey("Owner", 10))
            {
                this.playerProfile = NBTUtil.readGameProfileFromNBT(compound.getCompoundTag("Owner"));
            }
            else if (compound.hasKey("ExtraType", 8))
            {
                String s = compound.getString("ExtraType");

                if (!StringUtils.isNullOrEmpty(s))
                {
                    this.playerProfile = new GameProfile((UUID)null, s);
                    this.updatePlayerProfile();
                }
            }
        }
        if (oldType != this.skullType || oldRotation != this.skullRotation || !sameProfile(oldProfile, this.playerProfile))
        {
            myau.argentum.render.blockentity.BakedBlockEntities.rebuild(this.worldObj, this.pos);
        }
        else this.argentum$bakedHead = oldEntry;
    }

    public GameProfile getPlayerProfile()
    {
        return this.playerProfile;
    }

    /**
     * Allows for a specialized description packet to be created. This is often used to sync tile entity data from the
     * server to the client easily. For example this is used by signs to synchronise the text to be displayed.
     */
    public Packet getDescriptionPacket()
    {
        NBTTagCompound nbttagcompound = new NBTTagCompound();
        this.writeToNBT(nbttagcompound);
        return new S35PacketUpdateTileEntity(this.pos, 4, nbttagcompound);
    }

    public void setType(int type)
    {
        boolean changed = this.skullType != type || this.playerProfile != null;
        this.argentum$bakedHead = null;
        this.skullType = type;
        this.playerProfile = null;
        if (changed) myau.argentum.render.blockentity.BakedBlockEntities.rebuild(this.worldObj, this.pos);
    }

    public void setPlayerProfile(GameProfile playerProfile)
    {
        boolean changed = this.skullType != 3 || !sameProfile(this.playerProfile, playerProfile);
        this.argentum$bakedHead = null;
        this.skullType = 3;
        this.playerProfile = playerProfile;
        this.updatePlayerProfile();
        if (changed) myau.argentum.render.blockentity.BakedBlockEntities.rebuild(this.worldObj, this.pos);
    }

    private void updatePlayerProfile()
    {
        this.argentum$bakedHead = null;
        this.playerProfile = updateGameprofile(this.playerProfile);
        this.markDirty();
    }

    private static boolean sameProfile(GameProfile first, GameProfile second)
    {
        return java.util.Objects.equals(first, second) && (first == null
                || NBTUtil.writeGameProfile(new NBTTagCompound(), first).equals(NBTUtil.writeGameProfile(new NBTTagCompound(), second)));
    }

    public static GameProfile updateGameprofile(GameProfile input)
    {
        if (input != null && !StringUtils.isNullOrEmpty(input.getName()))
        {
            if (input.isComplete() && input.getProperties().containsKey("textures"))
            {
                return input;
            }
            else if (MinecraftServer.getServer() == null)
            {
                return input;
            }
            else
            {
                GameProfile gameprofile = MinecraftServer.getServer().getPlayerProfileCache().getGameProfileForUsername(input.getName());

                if (gameprofile == null)
                {
                    return input;
                }
                else
                {
                    Property property = (Property)Iterables.getFirst(gameprofile.getProperties().get("textures"), null);

                    if (property == null)
                    {
                        gameprofile = MinecraftServer.getServer().getMinecraftSessionService().fillProfileProperties(gameprofile, true);
                    }

                    return gameprofile;
                }
            }
        }
        else
        {
            return input;
        }
    }

    public int getSkullType()
    {
        return this.skullType;
    }

    public int getSkullRotation()
    {
        return this.skullRotation;
    }

    public void setSkullRotation(int rotation)
    {
        boolean changed = this.skullRotation != rotation;
        this.skullRotation = rotation;
        if (changed) myau.argentum.render.blockentity.BakedBlockEntities.rebuild(this.worldObj, this.pos);
    }
}
