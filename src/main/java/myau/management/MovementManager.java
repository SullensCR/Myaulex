package myau.management;

/** Exclusive local physics policy for one player update; no persistent player mutations. */
public final class MovementManager {
    private Object owner;
    private boolean safeWalk, blockSprint, phase, phaseFlight, abilityFlight;
    private double walkingYOffset;
    private Boolean walkingOnGround;
    private boolean attackPositionReports;

    public boolean claim(Object claimant) {
        if (claimant == null || owner != null && owner != claimant)
            return false;
        owner = claimant;
        return true;
    }
    public Object owner() { return owner; }
    public boolean owns(Object claimant) {
        return claimant != null && owner == claimant;
    }
    public void policy(Object claimant, boolean safeWalk, boolean blockSprint) {
        if (owns(claimant)) {
            this.safeWalk = safeWalk;
            this.blockSprint = blockSprint;
        }
    }
    public void phase(Object claimant, boolean flight) {
        if (owns(claimant)) {
            phase = true;
            phaseFlight = flight;
        }
    }
    public boolean phase() { return owner != null && phase; }
    public boolean phaseFlight() { return phase() && phaseFlight; }
    public void abilityFlight(Object claimant) {
        if (owns(claimant)) abilityFlight = true;
    }
    public boolean abilityFlight() { return owner != null && abilityFlight; }
    public void walkingYOffset(Object claimant, double offset) {
        if (owns(claimant) && Double.isFinite(offset)) walkingYOffset = offset;
    }
    public double walkingYOffset() { return owner == null ? 0 : walkingYOffset; }
    public void walkingOnGround(Object claimant, boolean onGround) {
        if (owns(claimant)) walkingOnGround = onGround;
    }
    public boolean walkingOnGround(boolean vanilla) {
        return owner != null && walkingOnGround != null ? walkingOnGround : vanilla;
    }
    public void allowAttackPositionReports(Object claimant) {
        if (owns(claimant)) attackPositionReports = true;
    }
    public boolean allowsAttackPositionReports() {
        return owner == null || attackPositionReports;
    }
    public boolean safeWalk() {
        return owner != null && safeWalk;
    }
    public boolean blocksSprint() {
        return owner != null && blockSprint;
    }
    public void releaseOwner(Object claimant) {
        if (owns(claimant))
            reset();
    }
    public void reset() {
        owner = null;
        safeWalk = blockSprint = phase = phaseFlight = abilityFlight = false;
        walkingYOffset = 0;
        walkingOnGround = null;
        attackPositionReports = false;
    }
}
