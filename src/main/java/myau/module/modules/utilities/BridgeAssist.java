package myau.module.modules.utilities;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.LivingUpdateEvent;
import myau.events.RightClickMouseEvent;
import myau.events.TickEvent;
import myau.management.PlacementManager;
import myau.module.Module;
import myau.module.modules.utilities.bridge.BridgeAssistState;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.ModeProperty;
import myau.util.KeyBindUtil;
import myau.util.math.RotationRandom;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/** Owner-aware adapter for Slinky's Bridge Assist decisions. */
public final class BridgeAssist extends Module {
    public final FloatProperty edgeOffset = new FloatProperty("edge_offset", 0.2F, 0F, 0.2999F);
    public final FloatProperty unsneakDelay = new FloatProperty("unsneak_delay", 3F, 1F, 6F);
    public final ModeProperty selectBlocks = new ModeProperty("select_blocks", 1, new String[] {"NO", "ON_DEPLETION", "ALWAYS"});
    public final BooleanProperty randomize = new BooleanProperty("randomize", true);
    public final BooleanProperty sneakOnJump = new BooleanProperty("sneak_on_jump", false);
    public final BooleanProperty avoidDoubleSneak = new BooleanProperty("avoid_double_sneak", false);
    public final BooleanProperty requireSneak = new BooleanProperty("require_sneak", false);
    public final BooleanProperty requireHoldingBlocks = new BooleanProperty("require_holding_blocks", false);
    public final BooleanProperty requireLookingDown = new BooleanProperty("require_looking_down", false);
    public final BooleanProperty requireNotForward = new BooleanProperty("require_not_forward", false);

    private final BridgeAssistState.State state = new BridgeAssistState.State();
    private boolean inputDenied;
    private static Minecraft mc() { return Minecraft.getMinecraft(); }
    private final BridgeAssistState.Input input = new BridgeAssistState.Input() {
        @Override public boolean ready() { return usable(); }
        @Override public boolean physicalSneak() { return KeyBindUtil.isKeyDown(mc().gameSettings.keyBindSneak.getKeyCode()); }
        @Override public boolean sneak() { return mc().gameSettings.keyBindSneak.isKeyDown(); }
        @Override public boolean ground() { return mc().thePlayer.onGround; }
        @Override public boolean block() { return PlacementManager.isBlock(mc().thePlayer.getHeldItem()); }
        @Override public float pitch() { return mc().thePlayer.rotationPitch; }
        @Override public float yaw() { return mc().thePlayer.rotationYaw; }
        @Override public float forward() { return mc().thePlayer.moveForward; }
        @Override public double vertical() { return mc().thePlayer.motionY; }
        @Override public AxisAlignedBB box() { return mc().thePlayer.getEntityBoundingBox(); }
        @Override public double[] velocity() { return new double[] {mc().thePlayer.motionX, mc().thePlayer.motionY, mc().thePlayer.motionZ}; }
        @Override public boolean backward() { return mc().gameSettings.keyBindBack.isKeyDown(); }
        @Override public boolean forwardKey() { return mc().gameSettings.keyBindForward.isKeyDown(); }
        @Override public boolean left() { return mc().gameSettings.keyBindLeft.isKeyDown(); }
        @Override public boolean right() { return mc().gameSettings.keyBindRight.isKeyDown(); }
        @Override public float speed() { return mc().thePlayer.getAIMoveSpeed(); }
        @Override public boolean air(int x, int y, int z) { return Block.getIdFromBlock(mc().theWorld.getBlockState(new BlockPos(x, y, z)).getBlock()) == 0; }
        @Override public void sneak(boolean value) { inputDenied |= !Myau.inputs().request(BridgeAssist.this, mc().gameSettings.keyBindSneak, value); }
        @Override public void restore() { Myau.inputs().releaseOwner(BridgeAssist.this); }
        @Override public MovingObjectPosition hit() { return mc().objectMouseOver; }
        @Override public Vec3 position() { return new Vec3(mc().thePlayer.posX, mc().thePlayer.posY, mc().thePlayer.posZ); }
    };

    public BridgeAssist() { super("Bridge Assist", false); }

    private boolean usable() {
        return mc() != null && mc().thePlayer != null && !mc().thePlayer.isDead && mc().theWorld != null
                && mc().gameSettings != null && Myau.gameplayAllowed(this);
    }

    private BridgeAssistState.Settings settings() {
        var settings = new BridgeAssistState.Settings();
        settings.edge = edgeOffset.getValue(); settings.unsneak = unsneakDelay.getValue();
        settings.select = selectBlocks.getValue(); settings.randomize = randomize.getValue();
        settings.jump = sneakOnJump.getValue(); settings.avoidDouble = avoidDoubleSneak.getValue();
        settings.requireSneak = requireSneak.getValue(); settings.holding = requireHoldingBlocks.getValue();
        settings.down = requireLookingDown.getValue(); settings.notForward = requireNotForward.getValue();
        return settings;
    }

    @EventTarget public void onLivingUpdate(LivingUpdateEvent event) {
        if (!isOperational()) return;
        if (!usable() || !Myau.inputs().available(this, mc().gameSettings.keyBindSneak)) { onDisabled(); return; }
        inputDenied = false;
        state.update(input, settings(), RotationRandom.SHARED, RotationRandom.now());
        if (inputDenied) { onDisabled(); return; }
        if (!state.actionGate) Myau.placements().releaseOwner(this);
    }

    @EventTarget public void onTick(TickEvent event) {
        if (!isOperational()) return;
        if (!usable()) { onDisabled(); return; }
        if (event.getType() == EventType.POST && state.actionGate)
            Myau.placements().select(this, selectBlocks.getValue() == 2);
    }

    @EventTarget(Priority.HIGH) public void onRightClick(RightClickMouseEvent event) {
        if (!isOperational() || event.isCancelled()) return;
        if (!usable() || !Myau.inputs().available(this, mc().gameSettings.keyBindSneak)) { onDisabled(); return; }
        if (state.filter(input)) event.setCancelled(true);
    }

    @Override public void onEnabled() { onDisabled(); }
    @Override public void onDisabled() {
        state.clear(input);
        inputDenied = false;
        Myau.placements().releaseOwner(this);
    }
}
