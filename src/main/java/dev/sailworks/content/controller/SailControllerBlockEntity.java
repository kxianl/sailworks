package dev.sailworks.content.controller;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sailworks.config.SailworksConfig;
import net.createmod.catnip.animation.LerpedFloat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.slf4j.Logger;

/**
 * Sail state owner.
 *
 * <p>Unfurl is a server-authoritative value in [0, 1]:
 * <ul>
 *   <li>0 = furled (rolled up next to the controller),</li>
 *   <li>1 = fully spread across the anchor polygon.</li>
 * </ul>
 *
 * <p>While airborne the server changes it from the kinetic speed:
 * {@code d(unfurl)/dt = sign(rpm) * min(|rpm|, maxRpm)/maxRpm * unfurlPerSecond}.
 * At 20 ticks/s the per-tick step therefore uses 0.05 s. Zero RPM (including an
 * overstressed network, because Create returns 0 in that case) leaves the value
 * untouched.
 */
public class SailControllerBlockEntity extends KineticBlockEntity implements BlockEntitySubLevelActor {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Full travel per tick assumes 20 server ticks per second. */
    private static final float SECONDS_PER_TICK = 0.05f;

    /** Client-side interpolation speed; 0.35 is Create's usual "snappy but smooth". */
    private static final float CLIENT_CHASE_SPEED = 0.35f;

    /** Only send a packet after this much change, to avoid spamming clients. */
    private static final float SYNC_EPSILON = 0.02f;

    private float unfurl;
    private float lastSyncedUnfurl;

    private final LerpedFloat clientUnfurl = LerpedFloat.linear().startWithValue(0);

    /** M1 probe only; removed once thrust is enabled. */
    private double pendingProbeImpulse;
    private int probeLogTicks;

    public SailControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void tick() {
        super.tick();

        if (level == null) {
            return;
        }

        if (level.isClientSide) {
            clientUnfurl.tickChaser();
            return;
        }

        float rpm = getSpeed();
        if (rpm == 0.0f) {
            return;
        }

        double absoluteRpm = Math.abs(rpm);
        if (absoluteRpm < SailworksConfig.MIN_RPM.get()) {
            return;
        }

        double maxRpm = SailworksConfig.MAX_RPM.get();
        float rate = (float) Math.min(absoluteRpm / maxRpm, 1.0);
        float step = (float) (Math.signum(rpm) * rate * SailworksConfig.UNFURL_PER_SECOND.get()
                * SECONDS_PER_TICK);

        float before = unfurl;
        unfurl = Mth.clamp(unfurl + step, 0.0f, 1.0f);

        if (Math.abs(unfurl - before) <= 0.0f) {
            return;
        }

        setChanged();
        if (Math.abs(unfurl - lastSyncedUnfurl) >= SYNC_EPSILON || unfurl == 0.0f || unfurl == 1.0f) {
            lastSyncedUnfurl = unfurl;
            sendData();
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        tag.putFloat("Unfurl", unfurl);
        super.write(tag, registries, clientPacket);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        unfurl = Mth.clamp(tag.getFloat("Unfurl"), 0.0f, 1.0f);
        if (clientPacket) {
            clientUnfurl.chase(unfurl, CLIENT_CHASE_SPEED, LerpedFloat.Chaser.EXP);
        }
    }

    /** 0 = furled, 1 = fully spread. */
    public float getUnfurl() {
        return unfurl;
    }

    /** Interpolated client value, safe to call from the render thread. */
    public float getClientUnfurl(float partialTick) {
        return clientUnfurl.getValue(partialTick);
    }

    /**
     * M1 probe: queue one impulse to verify the sub-level coordinate frame.
     * The impulse is applied on the next Sable physics tick, so it goes through
     * exactly the same path the real thrust will use.
     */
    public void queueProbeImpulse(double strength) {
        pendingProbeImpulse = strength;
        setChanged();
    }

    @Override
    public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle body, double dt) {
        if (level == null || level.isClientSide) {
            return;
        }

        if (SailworksConfig.PROBE_LOG_PHYSICS.get() && --probeLogTicks <= 0) {
            probeLogTicks = 20;
            LOGGER.info("[sailworks/probe] blockPos={} subLevel={} velocity={} unfurl={} rpm={}",
                    worldPosition, subLevel.getName(), body.getLinearVelocity(), unfurl, getSpeed());
        }

        if (pendingProbeImpulse == 0.0) {
            return;
        }

        Direction facing = getBlockState().getValue(SailControllerBlock.FACING);
        Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
        Vector3d impulse = new Vector3d(normal.x, normal.y, normal.z).mul(pendingProbeImpulse);
        // Assumption under test: the point is in sub-level (plot) coordinates,
        // which is what BlockEntity#getBlockPos reports for a sub-level block.
        Vector3d point = new Vector3d(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5);

        body.applyImpulseAtPoint(impulse, point);
        LOGGER.info("[sailworks/probe] impulse={} point={} blockPos={}", impulse, point, worldPosition);
        pendingProbeImpulse = 0.0;
    }
}
