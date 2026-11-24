package myau.render.character;

/** Process-local animation controls; these values are never written to profiles. */
public final class CharacterConfig {
    private volatile boolean base = true, actions = true, additive = true, springs = true;
    private volatile String clip = "auto";
    private volatile float actionCycleSeconds = .5f, springStrength = 1f;
    private volatile float blendSeconds = .16f, maxSpringStepSeconds = 1f/30f, maxSpringCatchupSeconds = .15f;
    private volatile float relocationDistance = 4f, stopDistance = .002f, scaleMultiplier = 1f;
    private volatile float springStiffness = 42f, springDamping = 11f, maxLookYaw = 80f, maxLookPitch = 70f;
    private volatile float springMovementGain=.0125f,springParentMotionGain=.01f,springPerDepth=.0125f;
    private volatile float springGoalLimit=.08f,springAngleLimit=.12f,springStallDecay=.35f;
    private volatile float actionEntryFraction=.08f,actionRecoveryFraction=.1f,breathFrequency=1.8f,breathAmplitude=.35f;
    private volatile float neckYawWeight=.4f,neckPitchWeight=.45f,headYawWeight=.6f,headPitchWeight=.55f;

    public boolean baseEnabled() { return base; }
    public void baseEnabled(boolean enabled) { base = enabled; }
    public boolean actionsEnabled() { return actions; }
    public void actionsEnabled(boolean enabled) { actions = enabled; }
    public boolean additiveEnabled() { return additive; }
    public void additiveEnabled(boolean enabled) { additive = enabled; }
    public boolean springsEnabled() { return springs; }
    public void springsEnabled(boolean enabled) { springs = enabled; }
    public String baseClip() { return clip; }
    public void baseClip(String clip) {
        if (clip == null || clip.isBlank()) throw new IllegalArgumentException("Clip must not be blank");
        this.clip = clip;
    }
    public float actionCycleSeconds() { return actionCycleSeconds; }
    public void actionCycleSeconds(float value) {
        if (!Float.isFinite(value) || value < .1f || value > 2f) throw new IllegalArgumentException("Action cycle must be .1..2 seconds");
        actionCycleSeconds = value;
    }
    public float springStrength() { return springStrength; }
    public void springStrength(float value) {
        if (!Float.isFinite(value) || value < 0 || value > 2) throw new IllegalArgumentException("Spring strength must be 0..2");
        springStrength = value;
    }
    public float blendSeconds() { return blendSeconds; }
    public void blendSeconds(float value) { blendSeconds = range(value,.01f,1f,"blend time"); }
    public float maxSpringStepSeconds() { return maxSpringStepSeconds; }
    public void maxSpringStepSeconds(float value) { maxSpringStepSeconds = range(value,.001f,1f/30f,"spring step"); }
    public float maxSpringCatchupSeconds() { return maxSpringCatchupSeconds; }
    public void maxSpringCatchupSeconds(float value) { maxSpringCatchupSeconds = range(value,.01f,1f,"spring catchup"); }
    public float relocationDistance() { return relocationDistance; }
    public void relocationDistance(float value) { relocationDistance = range(value,.1f,32f,"relocation distance"); }
    public float stopDistance() { return stopDistance; }
    public void stopDistance(float value) { stopDistance = range(value,0,.25f,"stop distance"); }
    public float scaleMultiplier() { return scaleMultiplier; }
    public void scaleMultiplier(float value) { scaleMultiplier = range(value,.1f,4f,"scale multiplier"); }
    public float springStiffness() { return springStiffness; }
    public void springStiffness(float value) { springStiffness = range(value,0,200,"spring stiffness"); }
    public float springDamping() { return springDamping; }
    public void springDamping(float value) { springDamping = range(value,0,100,"spring damping"); }
    public float maxLookYaw() { return maxLookYaw; }
    public void maxLookYaw(float value) { maxLookYaw = range(value,0,180,"look yaw"); }
    public float maxLookPitch() { return maxLookPitch; }
    public void maxLookPitch(float value) { maxLookPitch = range(value,0,90,"look pitch"); }
    public float springMovementGain() { return springMovementGain; }
    public void springMovementGain(float value) { springMovementGain=range(value,0,.1f,"spring movement gain"); }
    public float springParentMotionGain() { return springParentMotionGain; }
    public void springParentMotionGain(float value) { springParentMotionGain=range(value,0,.1f,"spring parent gain"); }
    public float springPerDepth() { return springPerDepth; }
    public void springPerDepth(float value) { springPerDepth=range(value,0,.05f,"spring depth gain"); }
    public float springGoalLimit() { return springGoalLimit; }
    public void springGoalLimit(float value) { springGoalLimit=range(value,0,.5f,"spring target limit"); }
    public float springAngleLimit() { return springAngleLimit; }
    public void springAngleLimit(float value) { springAngleLimit=range(value,0,.75f,"spring angle limit"); }
    public float springStallDecay() { return springStallDecay; }
    public void springStallDecay(float value) { springStallDecay=range(value,0,1,"spring stall decay"); }
    public float actionEntryFraction() { return actionEntryFraction; }
    public void actionEntryFraction(float value) { actionEntryFraction=range(value,.001f,.5f,"action entry fraction"); }
    public float actionRecoveryFraction() { return actionRecoveryFraction; }
    public void actionRecoveryFraction(float value) { actionRecoveryFraction=range(value,.001f,.5f,"action recovery fraction"); }
    public float breathFrequency() { return breathFrequency; }
    public void breathFrequency(float value) { breathFrequency=range(value,0,5,"breath frequency"); }
    public float breathAmplitude() { return breathAmplitude; }
    public void breathAmplitude(float value) { breathAmplitude=range(value,0,2,"breath amplitude"); }
    public float neckYawWeight() { return neckYawWeight; }
    public void neckYawWeight(float value) { neckYawWeight=range(value,0,1,"neck yaw weight"); }
    public float neckPitchWeight() { return neckPitchWeight; }
    public void neckPitchWeight(float value) { neckPitchWeight=range(value,0,1,"neck pitch weight"); }
    public float headYawWeight() { return headYawWeight; }
    public void headYawWeight(float value) { headYawWeight=range(value,0,1,"head yaw weight"); }
    public float headPitchWeight() { return headPitchWeight; }
    public void headPitchWeight(float value) { headPitchWeight=range(value,0,1,"head pitch weight"); }
    private static float range(float value,float min,float max,String name) {
        if(!Float.isFinite(value)||value<min||value>max) throw new IllegalArgumentException("Invalid "+name);
        return value;
    }
}
