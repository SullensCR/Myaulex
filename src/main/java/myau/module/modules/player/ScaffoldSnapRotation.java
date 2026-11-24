package myau.module.modules.player;

import java.util.function.BiFunction;
import myau.util.RotationUtil;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/** Tracks the ordinary movement/placement packet boundaries used by SNAP. */
final class ScaffoldSnapRotation {
    enum Phase { IDLE, AIM, READY, HOLD, RETURN }

    private Phase phase = Phase.IDLE;
    private float yaw, pitch;
    private float serverYaw, serverPitch;
    private float deltaYaw, lastPlacedDeltaYaw;
    private boolean initialized, confirmedLook, rotated, queuedPlacement;

    void initialize(float reportedYaw, float reportedPitch) {
        if (!initialized) {
            serverYaw = reportedYaw;
            serverPitch = reportedPitch;
            initialized = true;
        }
    }

    boolean accepts(float targetYaw, float targetPitch) {
        if (!Float.isFinite(targetYaw) || !Float.isFinite(targetPitch))
            return false;
        boolean changesLook = targetYaw != serverYaw || targetPitch != serverPitch;
        // lastReported angles may include a cancelled look; require a fresh transport observation.
        if (!confirmedLook && !changesLook)
            return false;
        float delta = changesLook ? Math.abs(targetYaw - serverYaw) : deltaYaw;
        return !(changesLook || rotated) || !duplicates(delta);
    }

    float[] findAim(BlockPos support, EnumFacing face, AxisAlignedBB bounds, Vec3 eyes, float reportedYaw,
            BiFunction<Float, Float, MovingObjectPosition> trace) {
        return findAim(support, face, bounds, eyes, reportedYaw, false, trace);
    }

    float[] findPitch(BlockPos support, EnumFacing face, AxisAlignedBB bounds, Vec3 eyes,
            BiFunction<Float, Float, MovingObjectPosition> trace) {
        return findAim(support, face, bounds, eyes, yaw, true, trace);
    }

    private float[] findAim(BlockPos support, EnumFacing face, AxisAlignedBB bounds, Vec3 eyes,
            float reportedYaw, boolean fixedYaw, BiFunction<Float, Float, MovingObjectPosition> trace) {
        double cx = (bounds.minX + bounds.maxX) * 0.5D;
        double cy = (bounds.minY + bounds.maxY) * 0.5D;
        double cz = (bounds.minZ + bounds.maxZ) * 0.5D;
        if (face == EnumFacing.WEST)
            cx = bounds.minX;
        if (face == EnumFacing.EAST)
            cx = bounds.maxX;
        if (face == EnumFacing.DOWN)
            cy = bounds.minY;
        if (face == EnumFacing.UP)
            cy = bounds.maxY;
        if (face == EnumFacing.NORTH)
            cz = bounds.minZ;
        if (face == EnumFacing.SOUTH)
            cz = bounds.maxZ;
        Vec3 center = new Vec3(cx, cy, cz);
        float[] best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                double a = (i + 0.5D) / 16.0D, b = (j + 0.5D) / 16.0D;
                double x = cx, y = cy, z = cz;
                switch (face.getAxis()) {
                    case X:
                        y = bounds.minY + a * (bounds.maxY - bounds.minY);
                        z = bounds.minZ + b * (bounds.maxZ - bounds.minZ);
                        break;
                    case Y:
                        x = bounds.minX + a * (bounds.maxX - bounds.minX);
                        z = bounds.minZ + b * (bounds.maxZ - bounds.minZ);
                        break;
                    case Z:
                        x = bounds.minX + a * (bounds.maxX - bounds.minX);
                        y = bounds.minY + b * (bounds.maxY - bounds.minY);
                        break;
                }
                double dx = x - eyes.xCoord, dy = y - eyes.yCoord, dz = z - eyes.zCoord;
                float targetYaw = fixedYaw
                        ? reportedYaw
                        : RotationUtil.quantizeAngle(RotationUtil.wrapAngleDiff(
                                  (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F, reportedYaw));
                float targetPitch = RotationUtil.quantizeAngle(
                        (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
                if (!accepts(targetYaw, targetPitch))
                    continue;
                MovingObjectPosition hit = trace.apply(targetYaw, targetPitch);
                if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
                        || !support.equals(hit.getBlockPos()) || hit.sideHit != face)
                    continue;
                double score = hit.hitVec.squareDistanceTo(center);
                if (score < bestScore) {
                    bestScore = score;
                    best = new float[] {targetYaw, targetPitch};
                }
            }
        }
        return best;
    }

    private boolean duplicates(float delta) {
        // DuplicateRotPlace compares the raw packet yaw delta, without wrapping.
        return delta > 2.0F && Math.abs(delta - lastPlacedDeltaYaw) < 0.0001D;
    }

    void aim(float targetYaw, float targetPitch) {
        if (phase != Phase.IDLE || !accepts(targetYaw, targetPitch))
            return;
        yaw = targetYaw;
        pitch = targetPitch;
        phase = Phase.AIM;
    }

    void retargetPitch(float targetPitch) {
        // Movement and sprint-jump acceleration have already used yaw this tick.
        // Changing it here would make the packet describe different physics.
        if (phase == Phase.AIM && accepts(yaw, targetPitch)) {
            pitch = targetPitch;
        }
    }

    boolean canPlace() {
        return confirmedLook && phase == Phase.READY && matches(serverYaw, serverPitch)
                && (!rotated || !duplicates(deltaYaw));
    }

    void placementAttempt() {
        // Even a locally unsuccessful right-click can emit a placement packet.
        phase = Phase.HOLD;
    }

    void onPlacementPacket() {
        queuedPlacement = true;
    }

    void onMovement(boolean hasLook, float packetYaw, float packetPitch) {
        if (!initialized)
            return;
        // Grim drains queued 1.8 placements BEFORE processing this look's delta.
        if (queuedPlacement) {
            if (rotated)
                lastPlacedDeltaYaw = deltaYaw;
            rotated = false;
            queuedPlacement = false;
        }
        if (hasLook) {
            deltaYaw = Math.abs(packetYaw - serverYaw);
            serverYaw = packetYaw;
            serverPitch = packetPitch;
            rotated = confirmedLook = true;
        }
        if (phase == Phase.AIM || phase == Phase.READY) {
            phase = matches(serverYaw, serverPitch) ? Phase.READY : Phase.RETURN;
        } else if (phase == Phase.HOLD) {
            phase = Phase.RETURN;
        } else if (phase == Phase.RETURN) {
            phase = Phase.IDLE;
        }
    }

    boolean matches(float otherYaw, float otherPitch) {
        return Math.abs(net.minecraft.util.MathHelper.wrapAngleTo180_float(yaw - otherYaw)) < 0.0001F
                && Math.abs(pitch - otherPitch) < 0.0001F;
    }

    void cancelAim() {
        if (phase == Phase.AIM || phase == Phase.READY)
            phase = Phase.RETURN;
    }

    boolean holdsRotation() {
        return phase == Phase.AIM || phase == Phase.READY || phase == Phase.HOLD;
    }

    Phase phase() {
        return phase;
    }
    float yaw() {
        return yaw;
    }
    float pitch() {
        return pitch;
    }

    void reset() {
        phase = Phase.IDLE;
        yaw = pitch = serverYaw = serverPitch = deltaYaw = lastPlacedDeltaYaw = 0.0F;
        initialized = confirmedLook = rotated = queuedPlacement = false;
    }
}
