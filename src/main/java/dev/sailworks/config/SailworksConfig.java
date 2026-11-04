package dev.sailworks.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side tuning values.
 *
 * <p>Units are explicit on purpose:
 * <ul>
 *   <li>RPM: Create kinetic speed, signed; the sign selects unfurl/furl.</li>
 *   <li>unfurlPerSecond: fraction of full travel per second, at {@link #MAX_RPM}.</li>
 *   <li>thrustPerBlockArea: newtons per block of anchor-enclosed area at full
 *       unfurl. This is a game-feel number, not a physical constant; M4
 *       calibrates it against Sable's mass scale.</li>
 * </ul>
 */
public final class SailworksConfig {

    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.DoubleValue UNFURL_PER_SECOND;
    public static final ModConfigSpec.DoubleValue MAX_RPM;
    public static final ModConfigSpec.DoubleValue MIN_RPM;

    public static final ModConfigSpec.BooleanValue ENABLE_THRUST;
    public static final ModConfigSpec.DoubleValue THRUST_PER_BLOCK_AREA;
    public static final ModConfigSpec.DoubleValue MAX_THRUST;

    public static final ModConfigSpec.DoubleValue STRESS_IMPACT_PER_BLOCK_AREA;

    public static final ModConfigSpec.IntValue MAX_ANCHORS;
    public static final ModConfigSpec.IntValue MAX_SPAN;
    public static final ModConfigSpec.DoubleValue MAX_AREA;

    public static final ModConfigSpec.BooleanValue PROBE_LOG_PHYSICS;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Furling behaviour of the sail controller").push("furling");
        UNFURL_PER_SECOND = builder
                .comment("Fraction of the full travel per second at MAX_RPM.",
                        "0.25 means 4 seconds from fully furled to fully unfurled at 256 RPM.")
                .defineInRange("unfurlPerSecond", 0.25, 0.001, 4.0);
        MAX_RPM = builder
                .comment("RPM at which furling runs at unfurlPerSecond. Higher RPM is clamped to this rate.")
                .defineInRange("maxRpm", 256.0, 1.0, 1024.0);
        MIN_RPM = builder
                .comment("Below this absolute RPM the sail does not move at all.")
                .defineInRange("minRpm", 4.0, 0.0, 256.0);
        builder.pop();

        builder.comment("Thrust applied to the sub-level").push("thrust");
        ENABLE_THRUST = builder
                .comment("Whether a spread sail pushes its sub-level.",
                        "The impulse goes through Sable's PROPULSION force group at the",
                        "controller's block position, which is the same path Sable's own",
                        "propellers use, so the coordinate frame is Sable's own.")
                .define("enableThrust", true);
        THRUST_PER_BLOCK_AREA = builder
                .comment("Newtons per block of anchor-enclosed area at full unfurl.",
                        "Sable gives every solid block one unit of mass, so a 500-block",
                        "ship weighs 500. At 8, a 12-block sail (96 N) accelerates such",
                        "a ship at about 0.19 blocks/s^2; a 12-block sail on a 100-block",
                        "dinghy gets about 0.96. Raise this if sails feel weak, lower it if",
                        "they make propellers pointless. This is the one number to tune.")
                .defineInRange("thrustPerBlockArea", 8.0, 0.0, 1000.0);
        MAX_THRUST = builder
                .comment("Hard cap on the force one sail may exert, in newtons.",
                        "Keeps a very large or misconfigured anchor polygon from launching the sub-level.")
                .defineInRange("maxThrust", 2000.0, 0.0, 100000.0);
        builder.pop();

        builder.comment("Kinetic load").push("stress");
        STRESS_IMPACT_PER_BLOCK_AREA = builder
                .comment("Stress impact per block squared of anchor-enclosed area.",
                        "Create charges a consumer impact * |RPM|, so this is the value at",
                        "one block of sail at 1 RPM. A 12-block sail at 256 RPM costs",
                        "12 * impact * 256 stress units; keep the default low.",
                        "The controller always pays at least one block worth, even with",
                        "no sail bound, so an idle mast is not free.")
                .defineInRange("stressImpactPerBlockArea", 0.1, 0.0, 100.0);
        builder.pop();

        builder.comment("Anchor grouping limits").push("anchors");
        MAX_ANCHORS = builder
                .comment("Hard cap on anchors bound to one controller. Bounds hull and mesh cost.")
                .defineInRange("maxAnchors", 8, 3, 32);
        MAX_SPAN = builder
                .comment("Maximum distance in blocks between a controller and an anchor it may bind.",
                        "Also the reach of the sail link, so a sail cannot be built across a base.",
                        "24 lets a 16x16 sail hang from a controller in one corner (a diagonal",
                        "of 22.6); 16 only reached about 11x11 from a corner.")
                .defineInRange("maxSpan", 24, 2, 64);
        MAX_AREA = builder
                .comment("Largest sail area one controller may bind, in blocks squared.",
                        "0 disables the cap. Measured on the convex hull of the anchors and",
                        "mast heads, which is also the area that scales thrust and stress.",
                        "An anchor that would push the hull past this is refused at binding",
                        "time; sails already built stay as they are. 24x24 is 576.")
                .defineInRange("maxArea", 0.0, 0.0, 100000.0);
        builder.pop();

        PROBE_LOG_PHYSICS = builder
                .comment("Log one line per second from every sail's physics callback.",
                        "The line carries velocity, mass and whether thrust was applied or",
                        "skipped and why (thrust-disabled, no-sail, furled, ...). If no line",
                        "appears at all, the controller is not registered as a sub-level",
                        "actor and the problem is not thrust.")
                .define("probeLogPhysics", false);

        SPEC = builder.build();
    }

    private SailworksConfig() {
    }
}
