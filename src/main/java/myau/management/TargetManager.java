package myau.management;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import myau.Myau;
import myau.chat.ChatFormatting;
import myau.config.ClientSettings;
import myau.config.EntityTargets;
import myau.module.modules.combat.AimAssist;
import myau.util.math.RotationMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition.MovingObjectType;
import net.minecraft.util.Vec3;

/**
 * Shared client-thread eligibility. Target selection, teammate and NPC rules come from
 * the Client settings (or the requesting module's overrides); each module keeps its own
 * range, FOV, capability and action checks.
 */
public final class TargetManager {
    /** What the requesting consumer does with the target. */
    public enum Use { ACTION, VISUAL, INTERACT }

    /** Tablist and motion checks tolerate late tablist entries and spawn settling. */
    private static final int TABLIST_GRACE_TICKS = 40;
    private static final int MOTION_GRACE_TICKS = 40;
    private static final int CLOSE_SPAWN_TICKS = 100;
    private static final double MOTION_THRESHOLD_SQUARED = 0.03 * 0.03;
    private static final double CLOSE_SPAWN_DISTANCE_SQUARED = 9.0;
    private static final double ATTACKER_REACH = 6.0;

    private record Observation(int firstTick, double spawnDistanceSquared, double x, double y, double z,
                               boolean moved, int lastTick) {}

    private record Association(int ticks, String text, boolean matches) {}

    private final Set<UUID> attackers = new HashSet<>();
    private final Map<UUID, Observation> observations = new HashMap<>();
    private final Map<Entity, Association> associations = new IdentityHashMap<>();

    /** Slinky combat selection: crosshair, current aim target, then nearest player within its angle gate. */
    public EntityPlayer combatTarget() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return null;
        if (mc.objectMouseOver != null && mc.objectMouseOver.typeOfHit == MovingObjectType.ENTITY
                && mc.objectMouseOver.entityHit instanceof EntityPlayer hit && combatEligible(hit))
            return hit;
        var aim = Myau.modules().getModule(AimAssist.class);
        if (aim != null && combatEligible(aim.currentTarget())) return aim.currentTarget();
        EntityPlayer chosen = null;
        double best = 225;
        var eye = new Vec3(mc.thePlayer.posX, mc.thePlayer.posY + 1.62, mc.thePlayer.posZ);
        for (EntityPlayer player : mc.theWorld.playerEntities) {
            if (!combatEligible(player)) continue;
            double distance = combatDistanceSquared(player);
            if (distance > best) continue;
            float[] angles = RotationMath.angles(eye,
                    new Vec3(player.posX, player.posY, player.posZ));
            float yaw = RotationMath.wrap(angles[0] - mc.thePlayer.rotationYaw);
            float pitch = angles[1] - mc.thePlayer.rotationPitch;
            // Preserve the recovered angle expression, including its linear pitch term.
            if (yaw * yaw + pitch + pitch > 4900) continue;
            best = distance;
            chosen = player;
        }
        return chosen;
    }

    private boolean combatEligible(EntityPlayer player) {
        return player != null && !player.isPlayerSleeping()
                && isAllowedTarget(player, null, Use.ACTION);
    }

    public double combatDistanceSquared(EntityPlayer target) {
        Minecraft mc = Minecraft.getMinecraft();
        var box = target.getEntityBoundingBox().expand(0.1, 0.1, 0.1);
        double x = RotationMath.clamp(box.minX, box.maxX, mc.thePlayer.posX) - mc.thePlayer.posX;
        double y = RotationMath.clamp(box.minY, box.maxY, mc.thePlayer.posY + 1.62) - (mc.thePlayer.posY + 1.62);
        double z = RotationMath.clamp(box.minZ, box.maxZ, mc.thePlayer.posZ) - mc.thePlayer.posZ;
        return z * z + (x * x + y * y);
    }

    /** Lifecycle and session validity only; health-based liveness belongs to the health source. */
    public boolean isValidEntity(EntityLivingBase entity) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null || minecraft.theWorld == null || entity == null)
            return false;
        var player = minecraft.thePlayer;
        var camera = minecraft.getRenderViewEntity();
        return entity != player && entity != player.ridingEntity && entity != camera
                && (camera == null || entity != camera.ridingEntity) && entity.worldObj == minecraft.theWorld
                && !entity.isDead && entity.deathTime == 0 && Double.isFinite(entity.posX)
                && Double.isFinite(entity.posY) && Double.isFinite(entity.posZ)
                && !entity.getEntityBoundingBox().hasNaN()
                && minecraft.theWorld.loadedEntityList.contains(entity);
    }

    /** Shared target selection, teammate rule and NPC rule for one consumer. */
    public boolean isAllowedTarget(EntityLivingBase entity, Object owner, Use use) {
        if (!isValidEntity(entity) || isFriend(entity)) return false;
        if (entity instanceof EntityPlayer player) {
            if (excludedAsTeammate(player, owner, use)) return false;
            if (!InteractionManager.effective(ClientSettings.TARGET_PLAYERS, owner)) return false;
            return !isBot(player, owner);
        }
        if (!InteractionManager.effective(ClientSettings.TARGET_ENTITIES, owner)) return false;
        return typeConditionsPass(entity);
    }

    public boolean isTarget(EntityLivingBase entity, Object owner, Use use) {
        return isAllowedTarget(entity, owner, use);
    }

    public boolean isFriend(EntityLivingBase entity) {
        return entity != null && Myau.friends().contains(entity.getName());
    }

    /** Friends and explicit player target lists stay separate from the entity-type whitelist. */
    public boolean isExplicitTarget(EntityLivingBase entity) {
        return isValidEntity(entity) && Myau.targets().contains(entity.getName());
    }

    /** True when a teammate rule excludes this consumer; visual use has its own exception. */
    public boolean excludedAsTeammate(EntityLivingBase entity, Object owner, Use use) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null || entity == null
                || !(entity instanceof EntityPlayer other) || other == minecraft.thePlayer)
            return false;
        if (!InteractionManager.effective(ClientSettings.TEAMMATES, owner)) return false;
        if (!matchesTeammateCheck(minecraft.thePlayer, other, owner)) return false;
        if (use == Use.VISUAL)
            return !InteractionManager.effective(ClientSettings.TEAMMATE_VISUALS, owner);
        if (!InteractionManager.effective(ClientSettings.RAYCAST, owner)) {
            if (use == Use.INTERACT)
                return !InteractionManager.effective(ClientSettings.TEAMMATE_INTERACT_THROUGH, owner);
            return !InteractionManager.effective(ClientSettings.TEAMMATE_ATTACK_THROUGH, owner);
        }
        return true;
    }

    /** The three named checks are independent and combine with OR. */
    private boolean matchesTeammateCheck(EntityPlayer first, EntityPlayer second, Object owner) {
        boolean vanillaTeam = InteractionManager.effective(ClientSettings.TEAMMATE_VANILLA_TEAM, owner);
        boolean nameColor = InteractionManager.effective(ClientSettings.TEAMMATE_NAME_COLOR, owner);
        boolean armorColor = InteractionManager.effective(ClientSettings.TEAMMATE_ARMOR_COLOR, owner);
        if (!vanillaTeam && !nameColor && !armorColor) return false;
        if (vanillaTeam && sameVanillaTeam(first, second)) return true;
        if (nameColor && sameNameColor(first, second)) return true;
        return armorColor && sharedArmorColor(first, second);
    }

    private static NetworkPlayerInfo playerInfo(EntityPlayer player) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft == null || minecraft.getNetHandler() == null
                ? null : minecraft.getNetHandler().getPlayerInfo(player.getUniqueID());
    }

    private static ScorePlayerTeam teamOf(EntityPlayer player) {
        NetworkPlayerInfo info = playerInfo(player);
        if (info != null && info.getPlayerTeam() != null) return info.getPlayerTeam();
        Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft == null || minecraft.theWorld == null
                ? null : minecraft.theWorld.getScoreboard().getPlayersTeam(player.getName());
    }

    private static boolean sameVanillaTeam(EntityPlayer first, EntityPlayer second) {
        ScorePlayerTeam firstTeam = teamOf(first);
        ScorePlayerTeam secondTeam = teamOf(second);
        return firstTeam != null && secondTeam != null
                && firstTeam.getRegisteredName().equals(secondTeam.getRegisteredName());
    }

    /** A meaningful formatted-name color; default white/reset never matches everyone. */
    private static boolean sameNameColor(EntityPlayer first, EntityPlayer second) {
        char own = colorCode(first), other = colorCode(second);
        return own != 0 && own == other;
    }

    private static char colorCode(EntityPlayer player) {
        ScorePlayerTeam team = teamOf(player);
        if (team != null && team.getColorPrefix() != null)
            return firstColor(team.getColorPrefix());
        return firstColor(player.getDisplayName() == null ? null
                : player.getDisplayName().getFormattedText());
    }

    private static char firstColor(String text) {
        if (text == null) return 0;
        for (int index = 0; index + 1 < text.length(); index++) {
            if (text.charAt(index) != '§') continue;
            char code = Character.toLowerCase(text.charAt(index + 1));
            if (code >= 'a' && code <= 'f' && code != 'f') return code;
            if (code >= '0' && code <= '9') return code;
        }
        return 0;
    }

    /** At least one matching dyed leather piece; default or undyed armor never matches. */
    private static boolean sharedArmorColor(EntityPlayer first, EntityPlayer second) {
        for (int slot = 0; slot < 4; slot++) {
            ItemStack own = first.inventory.armorInventory[slot];
            ItemStack other = second.inventory.armorInventory[slot];
            if (own == null || other == null || !(own.getItem() instanceof ItemArmor ownArmor)
                    || !(other.getItem() instanceof ItemArmor otherArmor)) continue;
            if (ownArmor.getArmorMaterial() != ItemArmor.ArmorMaterial.LEATHER
                    || otherArmor.getArmorMaterial() != ItemArmor.ArmorMaterial.LEATHER) continue;
            int ownColor = ownArmor.getColor(own), otherColor = otherArmor.getColor(other);
            if (ownColor == -1 || otherColor == -1) continue;
            if (ownColor == otherColor) return true;
        }
        return false;
    }

    /** Player entity rejected when any enabled NPC check matches. */
    public boolean isBot(EntityPlayer entity, Object owner) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (entity == null || minecraft == null || minecraft.thePlayer == null
                || entity == minecraft.thePlayer)
            return false;
        if (!InteractionManager.effective(ClientSettings.NPC_DETECTION, owner)) return false;
        boolean tablist = InteractionManager.effective(ClientSettings.NPC_TABLIST, owner);
        boolean motion = InteractionManager.effective(ClientSettings.NPC_MOTION, owner);
        boolean closeSpawn = InteractionManager.effective(ClientSettings.NPC_CLOSE_SPAWN, owner);
        if (!tablist && !motion && !closeSpawn) return false;
        Observation observation = observe(entity);
        int age = entity.ticksExisted - observation.firstTick();
        if (tablist && age >= TABLIST_GRACE_TICKS && playerInfo(entity) == null) return true;
        if (motion && age >= MOTION_GRACE_TICKS && !observation.moved()) return true;
        return closeSpawn && age <= CLOSE_SPAWN_TICKS
                && observation.spawnDistanceSquared() <= CLOSE_SPAWN_DISTANCE_SQUARED;
    }

    private Observation observe(EntityPlayer player) {
        Observation known = observations.get(player.getUniqueID());
        if (known == null) {
            Observation created = new Observation(player.ticksExisted, spawnDistanceSquared(player),
                    player.posX, player.posY, player.posZ, false, player.ticksExisted);
            observations.put(player.getUniqueID(), created);
            return created;
        }
        boolean moved = known.moved() || squared(player.posX - known.x())
                + squared(player.posY - known.y()) + squared(player.posZ - known.z())
                > MOTION_THRESHOLD_SQUARED;
        if (moved == known.moved() && player.ticksExisted == known.lastTick()) return known;
        Observation next = new Observation(known.firstTick(), known.spawnDistanceSquared(),
                player.posX, player.posY, player.posZ, moved, player.ticksExisted);
        observations.put(player.getUniqueID(), next);
        return next;
    }

    private static double spawnDistanceSquared(EntityPlayer player) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return Double.MAX_VALUE;
        return minecraft.thePlayer.getDistanceSqToEntity(player);
    }

    private static double squared(double value) {
        return value * value;
    }

    /** Selected type plus all enabled conditions for that type (AND). */
    private boolean typeConditionsPass(EntityLivingBase entity) {
        EntityTargets targets = entityTargets();
        if (targets == null) return false;
        String type = EntityTargets.typeOf(entity);
        if (type.isEmpty() || !targets.selected(type)) return false;
        EntityTargets.Condition condition = targets.condition(type);
        if (!condition.enabled()) return true;
        String text = plain(condition.name());
        if (!text.isEmpty()) {
            boolean direct = nameContains(entity, text);
            boolean associated = condition.outside() && associatedNameContains(entity, text);
            if (!direct && !associated) return false;
        }
        return !condition.attacked() || hasAttackedYou(entity);
    }

    private static EntityTargets entityTargets() {
        ClientSettings client = Myau.settings();
        return client == null ? null : client.entityTargets;
    }

    private static String plain(String text) {
        String stripped = ChatFormatting.strip(text);
        return stripped == null ? "" : stripped.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean nameContains(EntityLivingBase entity, String text) {
        if (plain(entity.getName()).contains(text)) return true;
        return entity.getDisplayName() != null
                && plain(entity.getDisplayName().getUnformattedText()).contains(text);
    }

    /**
     * Checks a label associated with the entity, such as an armor stand riding it or one
     * whose box sits inside the entity's own. A nearby unrelated stand does not qualify.
     * Results are cached per entity and update.
     */
    private boolean associatedNameContains(EntityLivingBase entity, String text) {
        Association cached = associations.get(entity);
        if (cached != null && cached.ticks() == entity.ticksExisted && cached.text().equals(text))
            return cached.matches();
        boolean matches = false;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft != null && minecraft.theWorld != null) {
            AxisAlignedBB box = entity.getEntityBoundingBox().expand(0.25, 0.25, 0.25);
            for (Object object : minecraft.theWorld.loadedEntityList) {
                if (!(object instanceof EntityArmorStand stand) || stand == entity) continue;
                boolean associated = stand.ridingEntity == entity
                        || box.intersectsWith(stand.getEntityBoundingBox());
                if (!associated) continue;
                if (nameContains(stand, text)) {
                    matches = true;
                    break;
                }
            }
        }
        associations.put(entity, new Association(entity.ticksExisted, text, matches));
        return matches;
    }

    public boolean hasAttackedYou(Entity entity) {
        return entity != null && attackers.contains(entity.getUniqueID());
    }

    /** Records the attacker when the damage event names one, otherwise infers from aim. */
    public void playerDamaged(Entity attacker) {
        if (attacker != null) {
            attackers.add(attacker.getUniqueID());
            return;
        }
        Entity inferred = inferAttacker();
        if (inferred != null) attackers.add(inferred.getUniqueID());
    }

    private Entity inferAttacker() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null || minecraft.theWorld == null) return null;
        EntityPlayer player = minecraft.thePlayer;
        AxisAlignedBB box = player.getEntityBoundingBox().expand(0.1, 0.1, 0.1);
        Entity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Object object : minecraft.theWorld.loadedEntityList) {
            if (!(object instanceof EntityLivingBase candidate) || candidate == player
                    || candidate == player.ridingEntity) continue;
            Vec3 eye = candidate.getPositionEyes(1.0F);
            Vec3 look = candidate.getLook(1.0F);
            Vec3 end = eye.addVector(look.xCoord * ATTACKER_REACH, look.yCoord * ATTACKER_REACH,
                    look.zCoord * ATTACKER_REACH);
            if (box.calculateIntercept(eye, end) == null) continue;
            double distance = player.getDistanceSqToEntity(candidate);
            if (distance < bestDistance || distance == bestDistance && best != null
                    && candidate.getEntityId() < best.getEntityId()) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Per-tick upkeep: drop unloaded observation and association records. */
    public void tick() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.theWorld == null) return;
        Set<UUID> live = new HashSet<>();
        for (Object object : minecraft.theWorld.loadedEntityList)
            if (object instanceof EntityPlayer player && player != minecraft.thePlayer)
                live.add(player.getUniqueID());
        observations.keySet().retainAll(live);
        associations.keySet().removeIf(entity -> entity.isDead || !minecraft.theWorld.loadedEntityList.contains(entity));
    }

    public void resetSession() {
        attackers.clear();
        observations.clear();
        associations.clear();
    }
}
