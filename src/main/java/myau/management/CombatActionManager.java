package myau.management;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;

/** Client-thread attack/use arbitration shared by vanilla controls and functional modules. */
public final class CombatActionManager {
    private static final Object VANILLA = new Object();
    private Object attackOwner;
    private Object useOwner;
    private Object executingAttack;
    private Object executingUse;
    private java.util.function.BooleanSupplier attackValidity, useValidity;
    private EntityPlayerSP player;
    private WorldClient world;

    private boolean updateSession() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null || minecraft.theWorld == null
                || minecraft.thePlayer.isDead) {
            reset();
            return false;
        }
        if (player != minecraft.thePlayer || world != minecraft.theWorld) {
            player = minecraft.thePlayer;
            world = minecraft.theWorld;
            attackOwner = useOwner = null;
        }
        return true;
    }

    /** Physical input and walking callbacks belong to the same Minecraft.runTick window. */
    public void beginTick() {
        attackOwner = useOwner = null;
    }

    public boolean claimAttack(Object claimant) {
        if (claimant == null || !updateSession() || attackOwner != null && attackOwner != claimant)
            return false;
        attackOwner = claimant;
        return true;
    }

    public boolean claimUse(Object claimant) {
        if (claimant == null || !updateSession() || useOwner != null && useOwner != claimant)
            return false;
        useOwner = claimant;
        return true;
    }

    public boolean ownsAttack(Object claimant) {
        return claimant != null && updateSession() && attackOwner == claimant;
    }

    public boolean ownsUse(Object claimant) {
        return claimant != null && updateSession() && useOwner == claimant;
    }

    /** Executes the vanilla controller under the claimant's context, including its packet path. */
    public boolean attack(Object claimant, Entity target) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (target == null || target.isDead || minecraft == null || minecraft.playerController == null
                || target.worldObj != minecraft.theWorld || !claimAttack(claimant))
            return false;
        Object previous = executingAttack;
        var previousValidity = attackValidity;
        executingAttack = claimant;
        attackValidity = null;
        try {
            minecraft.playerController.attackEntity(player, target);
            return true;
        } finally {
            executingAttack = previous;
            attackValidity = previousValidity;
        }
    }

    public boolean allowVanillaAttack() {
        if (attackValidity != null && !attackValidity.getAsBoolean()) return false;
        return claimAttack(executingAttack != null ? executingAttack : VANILLA);
    }

    public void sendUsePacket(net.minecraft.network.Packet<?> packet,
                              java.util.function.Consumer<net.minecraft.network.Packet<?>> sender) {
        if (executingUse == null) sender.accept(packet);
        else myau.Myau.packets().playerState.sendOwned(executingUse, packet, sender);
    }

    public boolean allowVanillaUse() {
        if (useValidity != null && !useValidity.getAsBoolean()) return false;
        return claimUse(executingUse != null ? executingUse : VANILLA);
    }

    public Object actionOwner(boolean attack) { return attack ? executingAttack : executingUse; }

    /** Normal Minecraft clicks keep the module identity through all controller entry points. */
    public void runInput(Object owner, boolean attack, java.util.function.BooleanSupplier valid, Runnable action) {
        Object previous = attack ? executingAttack : executingUse;
        var previousValidity = attack ? attackValidity : useValidity;
        if (attack) { executingAttack = owner; attackValidity = valid; }
        else { executingUse = owner; useValidity = valid; }
        try {
            action.run();
        } finally {
            if (attack) { executingAttack = previous; attackValidity = previousValidity; }
            else { executingUse = previous; useValidity = previousValidity; }
        }
    }

    public void releaseOwner(Object claimant) {
        if (attackOwner == claimant)
            attackOwner = null;
        if (useOwner == claimant)
            useOwner = null;
    }

    public void reset() {
        attackOwner = useOwner = null;
        player = null;
        world = null;
    }
}
