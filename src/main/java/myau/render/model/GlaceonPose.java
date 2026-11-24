package myau.render.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal static pose rig for Milestone A: neutral idle vs basic held grip.
 *
 * <p>Poses are local glTF TRS overrides (translation + rotation) for the arm
 * chain only. All other joints keep the prepared export's authored values, so
 * feet, scale and silhouette stay as before. The two poses share the same
 * shoulder/elbow/wrist chain; they differ only in the right-hand fingers
 * (grip curl vs relaxed). The left arm is relaxed in both.
 *
 * <p>Values were derived offline with Blender 4.5.15 by clearing the authored
 * peace-sign pose to rest and posing the arm chain (see
 * scripts/derive-glaceon-pose.py for the exact reproducible steps). The script
 * prints the same numbers; the copies below are the runtime source of truth.
 * The locals are precomputed at load; {@link GlaceonMesh} skins the
 * selected pose per frame from those precomputed locals.
 */
public final class GlaceonPose {
    public enum Kind {
        NEUTRAL,
        GRIP
    }

    public record NodePose(float[] translation, float[] rotation) {
        public NodePose {
            if (translation.length != 3 || rotation.length != 4) {
                throw new IllegalArgumentException("Bad pose TRS");
            }
            float n = 0;
            for (float v : translation) {
                if (!Float.isFinite(v)) throw new IllegalArgumentException("Nonfinite pose translation");
            }
            for (float v : rotation) {
                if (!Float.isFinite(v)) throw new IllegalArgumentException("Nonfinite pose rotation");
                n += v * v;
            }
            if (Math.abs(n - 1f) > 0.01f) throw new IllegalArgumentException("Pose rotation must be unit");
        }
    }

    public static Kind forHolding(boolean holding) {
        return holding ? Kind.GRIP : Kind.NEUTRAL;
    }

    public static Map<String, NodePose> map(Kind kind) {
        return kind == Kind.GRIP ? GRIP : NEUTRAL;
    }

    private static NodePose pose(float[] t, float[] r) {
        return new NodePose(t, r);
    }

    private static final Map<String, NodePose> NEUTRAL;
    private static final Map<String, NodePose> GRIP;

    static {
        Map<String, NodePose> neutral = new LinkedHashMap<>();
        // Arms hang slightly abducted (upper -82deg), elbows bent slightly forward (lower Z 18deg).
        neutral.put("bip_upperArm_R", pose(
                new float[]{1.1175871e-06f, 0.74974902f, 9.9837780e-07f},
                new float[]{-0.42256066f, -0.22276747f, -0.11858936f, 0.87049049f}));
        neutral.put("bip_upperArm_L", pose(
                new float[]{-1.4156103e-06f, 0.74974776f, -6.1094761e-07f},
                new float[]{-0.42256048f, 0.22276732f, 0.11858907f, 0.87049073f}));
        neutral.put("bip_lowerArm_R", pose(
                new float[]{-7.5623393e-07f, 2.45819473f, 5.1688403e-07f},
                new float[]{0.03528813f, -0.01575274f, 0.13374306f, 0.99026233f}));
        neutral.put("bip_lowerArm_L", pose(
                new float[]{4.2468309e-07f, 2.45819545f, 1.7360e-06f},
                new float[]{0.03528810f, 0.01575288f, -0.13374300f, 0.99026233f}));
        neutral.put("bip_hand_R", pose(
                new float[]{5.9604645e-08f, 2.96684384f, -2.0116568e-07f},
                new float[]{0.02494097f, 0.70620930f, 0.05118476f, 0.70570999f}));
        neutral.put("bip_hand_L", pose(
                new float[]{-2.9802322e-08f, 2.96684456f, -3.4645200e-07f},
                new float[]{0.05118473f, 0.70570999f, 0.02494088f, 0.70620930f}));
        // Relaxed fingers: slight natural curl, thumb at rest.
        neutral.put("bip_thumb_0_R", pose(
                new float[]{-0.24881792f, 0.41165847f, -0.11830421f},
                new float[]{-0.58117783f, 0.43734443f, 0.11148081f, 0.67715156f}));
        neutral.put("bip_thumb_0_L", pose(
                new float[]{0.24881755f, 0.41166112f, -0.11830483f},
                new float[]{-0.58117777f, -0.43734404f, -0.11148056f, 0.67715192f}));
        neutral.put("bip_thumb_1_R", pose(
                new float[]{1.7881393e-07f, 0.38260835f, -5.0663948e-07f},
                new float[]{0.12338378f, -0.15789682f, -0.12444872f, 0.97178060f}));
        neutral.put("bip_thumb_1_L", pose(
                new float[]{-1.0132790e-06f, 0.38260686f, -8.7916851e-07f},
                new float[]{0.12338346f, 0.15789685f, 0.12444858f, 0.97178066f}));
        neutral.put("bip_index_0_R", pose(
                new float[]{-0.27088723f, 1.09563839f, 0.02357708f},
                new float[]{-0.13266429f, 0.02428814f, 0.02181652f, 0.99062318f}));
        neutral.put("bip_index_0_L", pose(
                new float[]{0.27088678f, 1.09564042f, 0.02357781f},
                new float[]{0.04137132f, -0.02770749f, -0.01726740f, 0.99861032f}));
        neutral.put("bip_index_1_R", pose(
                new float[]{1.1920929e-07f, 0.35343802f, 1.4901161e-08f},
                new float[]{-0.24277942f, 0.09409832f, -0.04488987f, 0.96446282f}));
        neutral.put("bip_index_1_L", pose(
                new float[]{-2.3841858e-07f, 0.35343534f, 4.9918890e-07f},
                new float[]{-0.03695378f, -0.08271176f, 0.06347417f, 0.99386328f}));
        neutral.put("bip_middle_0_R", pose(
                new float[]{-0.01161955f, 1.10166097f, 0.02211826f},
                new float[]{-0.21073759f, 0.08322479f, -0.00696764f, 0.97396856f}));
        neutral.put("bip_middle_0_L", pose(
                new float[]{0.01161878f, 1.10166419f, 0.02211992f},
                new float[]{-0.00363315f, -0.07995787f, 0.02411891f, 0.99649984f}));
        neutral.put("bip_middle_1_R", pose(
                new float[]{1.4156103e-07f, 0.38663080f, 1.6996637e-07f},
                new float[]{-0.11876275f, 0.08851889f, 0.02914398f, 0.98853958f}));
        neutral.put("bip_middle_1_L", pose(
                new float[]{-1.8626451e-07f, 0.38662788f, 8.9406967e-08f},
                new float[]{0.08935876f, -0.09264652f, -0.01010190f, 0.99162978f}));
        neutral.put("bip_ring_0_R", pose(
                new float[]{0.26970610f, 1.09240305f, -0.00501366f},
                new float[]{-0.23999214f, 0.09433611f, 0.01811070f, 0.96601063f}));
        neutral.put("bip_ring_0_L", pose(
                new float[]{-0.26970664f, 1.09240520f, -0.00501157f},
                new float[]{0.00083571f, -0.09591557f, 0.00524938f, 0.99537534f}));
        neutral.put("bip_ring_1_R", pose(
                new float[]{-5.9604645e-08f, 0.34281081f, 9.9651515e-08f},
                new float[]{-0.14662804f, 0.08080693f, 0.02459477f, 0.98557884f}));
        neutral.put("bip_ring_1_L", pose(
                new float[]{-4.0233135e-07f, 0.34280825f, 4.7683716e-07f},
                new float[]{0.09616169f, -0.08435533f, -0.00431590f, 0.99177545f}));
        NEUTRAL = neutral;

        Map<String, NodePose> grip = new LinkedHashMap<>(neutral);
        // Right fingers curled for a basic grip; arms, wrist, thumb opposition and left arm unchanged or opposed.
        grip.put("bip_thumb_0_R", pose(
                new float[]{-0.24881792f, 0.41165847f, -0.11830421f},
                new float[]{-0.29990682f, 0.44824734f, -0.05265393f, 0.84045094f}));
        grip.put("bip_thumb_1_R", pose(
                new float[]{-2.9802322e-07f, 0.38260838f, -4.1723251e-07f},
                new float[]{0.43304250f, -0.18981087f, -0.06626239f, 0.87866682f}));
        grip.put("bip_index_0_R", pose(
                new float[]{-0.27088723f, 1.09563839f, 0.02357708f},
                new float[]{-0.44795197f, 0.01586214f, 0.02853537f, 0.89346135f}));
        grip.put("bip_index_1_R", pose(
                new float[]{3.1292439e-07f, 0.35343793f, 2.9802322e-07f},
                new float[]{-0.60032529f, 0.10415783f, -0.00455424f, 0.79293126f}));
        grip.put("bip_middle_0_R", pose(
                new float[]{-0.01161955f, 1.10166097f, 0.02211826f},
                new float[]{-0.53114539f, 0.08058879f, 0.02191711f, 0.84315461f}));
        grip.put("bip_middle_1_R", pose(
                new float[]{1.6391277e-07f, 0.38662937f, 4.4703484e-08f},
                new float[]{-0.52541047f, 0.06790858f, 0.06382312f, 0.84572983f}));
        grip.put("bip_ring_0_R", pose(
                new float[]{0.26970610f, 1.09240305f, -0.00501366f},
                new float[]{-0.58439082f, 0.08068253f, 0.05213087f, 0.80576682f}));
        grip.put("bip_ring_1_R", pose(
                new float[]{-4.6193600e-07f, 0.34280998f, -7.4505806e-07f},
                new float[]{-0.57808995f, 0.06083368f, 0.05859967f, 0.81158942f}));
        GRIP = grip;
    }

    private GlaceonPose() {
    }
}
