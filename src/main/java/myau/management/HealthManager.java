package myau.management;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import myau.config.ClientSettings;
import myau.util.RotationUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.MathHelper;

/**
 * One shared health-reading path for ranking and display. Entity metadata is never
 * overwritten; missing objective data is not zero health.
 */
public final class HealthManager {
    public static final String METADATA = "ENTITY_METADATA";
    public static final String TABLIST = "TABLIST";
    public static final String BELOW_NAME = "BELOW_NAME";
    public static final String PREDICT = "PREDICT";

    /** Vanilla golden apple use duration in 1.8.9. */
    private static final int GOLDEN_APPLE_TICKS = 32;
    private static final float ABSORPTION_GRANT = 4.0F;
    private static final long PENDING_ATTACK_TICKS = 20L;
    private static final int MAX_PENDING_ATTACKS = 8;
    public static final float ATTACK_REACH = 3.0F;

    private static final class Pending {
        final long tick;
        final float yaw, pitch;

        Pending(long tick, float yaw, float pitch) {
            this.tick = tick;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    private static final class Estimate {
        float base;
        float absorption;
        int holdTicks;
        long lastHoldTick = Long.MIN_VALUE;
        boolean grantedThisHold;
        final ArrayDeque<Pending> pending = new ArrayDeque<>();

        float effective() {
            return Math.max(0.0F, base) + Math.max(0.0F, absorption);
        }
    }

    private final Map<UUID, Estimate> estimates = new HashMap<>();
    private long tick;

    public void reset() {
        estimates.clear();
        tick = 0L;
    }

    /** Lifecycle evidence only: a spoofed health value must not invalidate a live target. */
    public static boolean alive(EntityLivingBase entity) {
        return entity != null && !entity.isDead && entity.deathTime == 0;
    }

    public String mode(Object owner) {
        String mode = InteractionManager.effective(ClientSettings.HEALTH_SOURCE, owner);
        return mode == null ? METADATA : mode;
    }

    public float health(EntityLivingBase entity, Object owner) {
        if (entity == null) return 0.0F;
        String mode = mode(owner);
        if (TABLIST.equals(mode)) {
            Float score = score(entity, 0);
            return score != null ? score : entity.getHealth();
        }
        if (BELOW_NAME.equals(mode)) {
            Float score = score(entity, 2);
            return score != null ? score : entity.getHealth();
        }
        if (PREDICT.equals(mode)) return estimate(entity).effective();
        return entity.getHealth();
    }

    /** Advances observation for tracked Predict targets and drops stale ones. */
    public void tick() {
        tick++;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (estimates.isEmpty() || minecraft == null || minecraft.theWorld == null) return;
        for (var iterator = estimates.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            EntityLivingBase entity = find(minecraft, entry.getKey());
            if (entity == null || !alive(entity) || entity.worldObj != minecraft.theWorld) {
                iterator.remove();
                continue;
            }
            observe(entry.getValue(), entity);
        }
    }

    /** Associates a local attack with its target and the aim actually sent to the server. */
    public void recordAttack(EntityLivingBase target, float yaw, float pitch) {
        if (target == null || !Float.isFinite(yaw) || !Float.isFinite(pitch)) return;
        Estimate estimate = estimate(target);
        estimate.pending.addLast(new Pending(tick, yaw, pitch));
        while (estimate.pending.size() > MAX_PENDING_ATTACKS) estimate.pending.pollFirst();
    }

    /**
     * A fresh hurt event matched against a pending local attack deducts the estimated
     * damage, absorption first. Hurt events without a match leave the estimate alone.
     */
    public void entityHurt(EntityLivingBase target) {
        if (target == null || estimates.isEmpty()) return;
        Estimate estimate = estimates.get(target.getUniqueID());
        if (estimate == null) return;
        while (!estimate.pending.isEmpty() && tick - estimate.pending.peekFirst().tick > PENDING_ATTACK_TICKS)
            estimate.pending.pollFirst();
        Pending attack = estimate.pending.pollLast();
        if (attack == null) return;
        if (!aimHits(target, attack.yaw, attack.pitch)) return;
        float damage = estimatedDamage(target);
        float absorbed = Math.min(estimate.absorption, damage);
        estimate.absorption -= absorbed;
        estimate.base = Math.max(0.0F, estimate.base - (damage - absorbed));
    }

    /** Predict seeds from the local player's maximum HP when tracking begins. */
    private Estimate estimate(EntityLivingBase entity) {
        return estimates.computeIfAbsent(entity.getUniqueID(), id -> {
            Estimate created = new Estimate();
            Minecraft minecraft = Minecraft.getMinecraft();
            created.base = minecraft != null && minecraft.thePlayer != null
                    ? minecraft.thePlayer.getMaxHealth() : 20.0F;
            return created;
        });
    }

    private void observe(Estimate estimate, EntityLivingBase entity) {
        ItemStack use = entity instanceof EntityPlayer player ? player.getItemInUse() : null;
        boolean holding = use != null && use.getItem() == Items.golden_apple;
        if (!holding) {
            estimate.holdTicks = 0;
            estimate.lastHoldTick = Long.MIN_VALUE;
            estimate.grantedThisHold = false;
            return;
        }
        if (estimate.lastHoldTick != tick - 1) {
            estimate.holdTicks = 0;
            estimate.grantedThisHold = false;
        }
        estimate.holdTicks++;
        estimate.lastHoldTick = tick;
        if (!estimate.grantedThisHold && estimate.holdTicks >= GOLDEN_APPLE_TICKS) {
            estimate.absorption = ABSORPTION_GRANT;
            estimate.grantedThisHold = true;
        }
    }

    /** Read-only objective lookup: an absent score is not created and is not zero health. */
    private static Float score(EntityLivingBase entity, int slot) {
        if (!(entity instanceof EntityPlayer player)) return null;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.theWorld == null) return null;
        Scoreboard board = minecraft.theWorld.getScoreboard();
        ScoreObjective objective = board.getObjectiveInDisplaySlot(slot);
        if (objective == null) return null;
        for (Score value : board.getSortedScores(objective))
            if (value.getPlayerName().equals(player.getName())) return (float) value.getScorePoints();
        return null;
    }

    private static EntityLivingBase find(Minecraft minecraft, UUID id) {
        for (Object object : minecraft.theWorld.loadedEntityList)
            if (object instanceof EntityLivingBase living && id.equals(living.getUniqueID())) return living;
        return null;
    }

    private static boolean aimHits(EntityLivingBase target, float yaw, float pitch) {
        float border = target.getCollisionBorderSize();
        return RotationUtil.rayTrace(target.getEntityBoundingBox().expand(border, border, border),
                yaw, pitch, ATTACK_REACH) != null;
    }

    /** Observable combat inputs only; the target's reported health never participates. */
    private static float estimatedDamage(EntityLivingBase target) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return 0.0F;
        EntityPlayer player = minecraft.thePlayer;
        float damage = (float) player.getEntityAttribute(SharedMonsterAttributes.attackDamage)
                .getAttributeValue();
        ItemStack weapon = player.getHeldItem();
        if (weapon != null)
            damage += net.minecraft.enchantment.EnchantmentHelper.getModifierForCreature(
                    weapon, target.getCreatureAttribute());
        if (player.isPotionActive(Potion.damageBoost))
            damage += 3.0F * (player.getActivePotionEffect(Potion.damageBoost).getAmplifier() + 1);
        if (player.isPotionActive(Potion.weakness))
            damage -= 4.0F * (player.getActivePotionEffect(Potion.weakness).getAmplifier() + 1);
        if (critical(player)) damage *= 1.5F;
        int armor = target.getTotalArmorValue();
        if (armor > 0) damage *= 1.0F - MathHelper.clamp_float(armor / 25.0F, 0.0F, 0.8F);
        return Math.max(0.0F, damage);
    }

    private static boolean critical(EntityPlayer player) {
        return player.fallDistance > 0.0F && !player.onGround && !player.isOnLadder()
                && !player.isInWater() && !player.isPotionActive(Potion.blindness)
                && player.ridingEntity == null;
    }
}
