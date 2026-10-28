package dev.sailworks.content.controller;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sailworks.Sailworks;
import dev.sailworks.config.SailworksConfig;
import dev.sailworks.index.SailworksBlocks;
import dev.sailworks.sail.SailGeometry;
import net.createmod.catnip.animation.LerpedFloat;
import net.createmod.catnip.lang.Lang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Sail state owner.
 *
 * <p>Unfurl is a server-authoritative value in [0, 1]:
 * <ul>
 *   <li>0 = furled (rolled up next to the controller),</li>
 *   <li>1 = fully spread across the anchor polygon.</li>
 * </ul>
 *
 * <p>While the network turns, the server changes it from the kinetic speed:
 * {@code d(unfurl)/dt = sign(rpm) * min(|rpm|, maxRpm)/maxRpm * unfurlPerSecond}.
 * At 20 ticks/s the per-tick step therefore uses 0.05 s. Zero RPM (including an
 * overstressed network, because Create returns 0 in that case) leaves the value
 * untouched.
 *
 * <p>The block entity also owns everything derived from the anchors: the bound
 * anchor list (plot coordinates), the enclosed area, the sail plane normal used
 * for thrust, the dye colour and the client-side render state. Nothing here is
 * per-anchor state; the anchor block itself is stateless.
 */
public class SailControllerBlockEntity extends KineticBlockEntity implements BlockEntitySubLevelActor {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Full travel per tick assumes 20 server ticks per second. */
    private static final float SECONDS_PER_TICK = 0.05f;

    /** Client-side interpolation speed; 0.35 is Create's usual "snappy but smooth". */
    private static final float CLIENT_CHASE_SPEED = 0.35f;

    /** Only send a packet after this much change, to avoid spamming clients. */
    private static final float SYNC_EPSILON = 0.02f;

    /** Ticks between cloth rustles while the sheet is moving (~0.6 s). */
    private static final int RUSTLE_INTERVAL = 12;

    private float unfurl;
    private float lastSyncedUnfurl;

    private final LerpedFloat clientUnfurl = LerpedFloat.linear().startWithValue(0);

    /** M1 probe only; removed once thrust is enabled. */
    private double pendingProbeImpulse;
    private int probeLogTicks;

    /** Confirmed anchor blocks, in plot coordinates. At most MAX_ANCHORS. */
    private final List<BlockPos> anchors = new ArrayList<>();

    /** Revalidation runs every second: anchors can be broken or unloaded away. */
    private int anchorCheckCountdown;

    /** Cached enclosed area in blocks squared; invalidated whenever anchors change. */
    private double cachedArea;

    /** Counts up while the sheet is moving; drives the periodic cloth rustle. */
    private int rustleTicks;

    /**
     * Cloth colour, or {@code null} for the undyed canvas. The texture is a
     * light canvas and is multiplied by {@link DyeColor#getTextureDiffuseColor()},
     * so dyeing tints it rather than replacing it.
     */
    private DyeColor dye;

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

        if (--anchorCheckCountdown <= 0) {
            anchorCheckCountdown = 20;
            revalidateAnchors();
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
            // Fully furled or fully spread: the sheet has stopped moving.
            rustleTicks = 0;
            return;
        }

        playRustle();

        setChanged();
        if (Math.abs(unfurl - lastSyncedUnfurl) >= SYNC_EPSILON || unfurl == 0.0f || unfurl == 1.0f) {
            lastSyncedUnfurl = unfurl;
            sendData();
        }
    }

    /**
     * Canvas rustle while the sheet is in motion. Vanilla's wool sounds are the
     * closest fit and cost no assets; the volume is low enough to sit under
     * Create's machine noise, and the pitch jitter keeps a long unfurl from
     * sounding like a metronome.
     */
    private void playRustle() {
        if (++rustleTicks < RUSTLE_INTERVAL) {
            return;
        }
        rustleTicks = 0;
        level.playSound(null, worldPosition, SoundEvents.WOOL_HIT, SoundSource.BLOCKS,
                0.35f, 0.85f + level.random.nextFloat() * 0.3f);
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        tag.putFloat("Unfurl", unfurl);
        ListTag anchorTags = new ListTag();
        for (BlockPos anchor : anchors) {
            anchorTags.add(LongTag.valueOf(anchor.asLong()));
        }
        tag.put("Anchors", anchorTags);
        if (dye != null) {
            tag.putString("Dye", dye.getSerializedName());
        }
        super.write(tag, registries, clientPacket);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        unfurl = Mth.clamp(tag.getFloat("Unfurl"), 0.0f, 1.0f);
        anchors.clear();
        ListTag anchorTags = tag.getList("Anchors", Tag.TAG_LONG);
        for (int i = 0; i < anchorTags.size(); i++) {
            anchors.add(BlockPos.of(((LongTag) anchorTags.get(i)).getAsLong()));
        }
        // byName returns the fallback (null) for an unknown name, which is what
        // an old save or a removed colour should degrade to.
        dye = tag.contains("Dye") ? DyeColor.byName(tag.getString("Dye"), null) : null;
        invalidateArea();
        if (clientPacket) {
            clientUnfurl.chase(unfurl, CLIENT_CHASE_SPEED, LerpedFloat.Chaser.EXP);
        }
    }

    // ---------------------------------------------------------------------
    // Anchors
    // ---------------------------------------------------------------------

    /**
     * Claims every unclaimed {@link SailworksBlocks#SAIL_ANCHOR} within
     * {@link SailworksConfig#MAX_SPAN}, nearest first, up to
     * {@link SailworksConfig#MAX_ANCHORS}. Existing anchors are kept.
     *
     * <p>Server only. The scan is a cube of {@code (2*span+1)^3} blocks, so it
     * runs on a player action, never per tick.
     *
     * @return the number of anchors held after the scan
     */
    public int bindAnchors() {
        if (level == null || level.isClientSide) {
            return anchors.size();
        }

        int span = SailworksConfig.MAX_SPAN.get();
        int maxAnchors = SailworksConfig.MAX_ANCHORS.get();
        BlockPos origin = worldPosition;

        List<BlockPos> candidates = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-span, -span, -span), origin.offset(span, span, span))) {
            if (!level.isLoaded(pos) || pos.equals(origin)) {
                continue;
            }
            if (!level.getBlockState(pos).is(SailworksBlocks.SAIL_ANCHOR.get())) {
                continue;
            }
            if (distSqr(origin, pos) > (double) span * span) {
                continue;
            }
            if (anchors.contains(pos) || isClaimedByOther(pos)) {
                continue;
            }
            candidates.add(pos.immutable());
        }

        candidates.sort(Comparator.comparingDouble(pos -> distSqr(origin, pos)));
        for (BlockPos candidate : candidates) {
            if (anchors.size() >= maxAnchors) {
                break;
            }
            anchors.add(candidate);
        }

        invalidateArea();
        setChanged();
        sendData();
        return anchors.size();
    }

    /** Drops anchors that no longer exist. Unloaded chunks are left alone. */
    private void revalidateAnchors() {
        if (anchors.isEmpty()) {
            return;
        }
        boolean changed = anchors.removeIf(pos -> level.isLoaded(pos)
                && !level.getBlockState(pos).is(SailworksBlocks.SAIL_ANCHOR.get()));
        if (changed) {
            invalidateArea();
            setChanged();
            sendData();
        }
    }

    /** True when another controller already owns this anchor. */
    private boolean isClaimedByOther(BlockPos anchorPos) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return false;
        }
        int chunkRadius = (SailworksConfig.MAX_SPAN.get() + 15) / 16;
        ChunkPos center = new ChunkPos(anchorPos);
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(center.x + dx, center.z + dz);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                    if (blockEntity instanceof SailControllerBlockEntity other && other != this
                            && other.anchors.contains(anchorPos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void invalidateArea() {
        cachedArea = -1.0;
    }

    public List<BlockPos> getAnchors() {
        return List.copyOf(anchors);
    }

    /**
     * Stress impact reported to Create. Create charges {@code impact * |RPM|},
     * so the rotation that furls the sail also decides what it costs, and a
     * larger sail costs proportionally more.
     *
     * <p>A controller with no sail bound still pays for one block worth:
     * otherwise an unbound mast would be a free kinetic sink and could be used
     * to park a network at zero load.
     *
     * <p>Called from the server network tick and, for the goggles overlay, from
     * the client, where the SERVER config is not synced and the default applies.
     */
    @Override
    public float calculateStressApplied() {
        double area = getSailArea();
        lastStressApplied = (float) (SailworksConfig.STRESS_IMPACT_PER_BLOCK_AREA.get() * Math.max(1.0, area));
        return lastStressApplied;
    }

    /** Area of the anchor polygon in blocks squared, or 0 with fewer than 3 anchors. */
    public double getSailArea() {
        if (cachedArea >= 0.0) {
            return cachedArea;
        }
        cachedArea = SailGeometry.enclosedArea(anchorCenters(), Vec3.atCenterOf(worldPosition), getSailNormal());
        return cachedArea;
    }

    /** Unit normal of the sail plane; also the thrust direction. */
    public Vec3 getSailNormal() {
        Vec3 origin = Vec3.atCenterOf(worldPosition);
        Vec3 axis = Vec3.atLowerCornerOf(getBlockState().getValue(SailControllerBlock.FACING).getNormal());
        return SailGeometry.planeNormal(axis, origin, anchorCentroid());
    }

    private List<Vec3> anchorCenters() {
        List<Vec3> centers = new ArrayList<>(anchors.size());
        for (BlockPos anchor : anchors) {
            centers.add(Vec3.atCenterOf(anchor));
        }
        return centers;
    }

    private Vec3 anchorCentroid() {
        if (anchors.isEmpty()) {
            // No direction information: treat the facing itself as the sail plane
            // normal so the frame stays well-defined before binding.
            return Vec3.atCenterOf(worldPosition).add(Vec3.atLowerCornerOf(
                    getBlockState().getValue(SailControllerBlock.FACING).getNormal()));
        }
        Vec3 sum = Vec3.ZERO;
        for (BlockPos anchor : anchors) {
            sum = sum.add(Vec3.atCenterOf(anchor));
        }
        return sum.scale(1.0 / anchors.size());
    }

    private static double distSqr(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dy = a.getY() - b.getY();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    /** 0 = furled, 1 = fully spread. */
    public float getUnfurl() {
        return unfurl;
    }

    /** Cloth colour, or {@code null} for undyed canvas. */
    @Nullable
    public DyeColor getDyeColor() {
        return dye;
    }

    /**
     * Server only. Callers are block interactions, so the client packet is sent
     * from here rather than left to them.
     */
    public void setDyeColor(@Nullable DyeColor color) {
        if (dye == color) {
            return;
        }
        dye = color;
        setChanged();
        sendData();
    }

    // ---------------------------------------------------------------------
    // Goggles
    // ---------------------------------------------------------------------

    /**
     * Engineer's goggles readout.
     *
     * <p>Only synced state is shown: unfurl and the anchor list both travel to
     * the client in {@link #write}, so the numbers match what the server
     * simulates. Thrust is deliberately absent — it depends on a SERVER config
     * value the client never receives, and a tooltip that silently reports the
     * default would be worse than a shorter one.
     */
    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        // Kinetic speed and stress lines first, the same as any Create machine.
        super.addToGoggleTooltip(tooltip, isPlayerSneaking);

        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.sail")
                .style(ChatFormatting.GOLD)
                .forGoggles(tooltip);

        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.unfurl", Math.round(unfurl * 100.0f) + "%")
                .forGoggles(tooltip, 1);

        int anchorCount = anchors.size();
        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.anchors", anchorCount)
                .style(anchorCount < SailGeometry.MIN_ANCHORS ? ChatFormatting.RED : ChatFormatting.GRAY)
                .forGoggles(tooltip, 1);

        if (anchorCount < SailGeometry.MIN_ANCHORS) {
            // No polygon, no sail: say how to fix it instead of printing 0.0.
            Lang.builder(Sailworks.MOD_ID)
                    .translate("goggles.bind_hint", SailGeometry.MIN_ANCHORS)
                    .style(ChatFormatting.DARK_GRAY)
                    .forGoggles(tooltip, 1);
            return true;
        }

        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.area", String.format("%.1f", getSailArea()))
                .forGoggles(tooltip, 1);
        return true;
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
            // The no-arg accessor is deprecated in Sable 2.0.4; the dest-form
            // overload reuses one vector instead of allocating per log line.
            Vector3d velocity = body.getLinearVelocity(new Vector3d());
            LOGGER.info("[sailworks/probe] blockPos={} subLevel={} velocity={} unfurl={} rpm={}",
                    worldPosition, subLevel.getName(), velocity, unfurl, getSpeed());
        }

        applySailThrust(body, dt);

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

    /**
     * Pushes the sub-level along the sail normal.
     *
     * <p>Units: {@code thrustPerBlockArea} is newtons per block of enclosed area,
     * so the force is {@code N} and the impulse handed to Sable is {@code N*s}
     * ({@code force * dt}). The point of application is the controller, i.e. the
     * sail pulls on its own mast, which keeps the torque sensible instead of
     * pretending the whole hull is pushed at one spot.
     *
     * <p>Both the point and the direction are expressed in sub-level (plot)
     * coordinates, the same frame {@link #worldPosition} lives in. The M1 probe
     * exists to confirm that assumption in game; until it is confirmed, thrust
     * stays behind {@link SailworksConfig#ENABLE_THRUST}.
     */
    private void applySailThrust(RigidBodyHandle body, double dt) {
        if (!SailworksConfig.ENABLE_THRUST.get() || dt <= 0.0) {
            return;
        }

        double area = getSailArea();
        if (area <= 0.0) {
            return;
        }

        double force = Math.min(SailworksConfig.THRUST_PER_BLOCK_AREA.get() * area * unfurl,
                SailworksConfig.MAX_THRUST.get());
        if (force <= 1.0e-6) {
            return;
        }

        Vec3 normal = getSailNormal();
        Vector3d impulse = new Vector3d(normal.x, normal.y, normal.z).mul(force * dt);
        Vector3d point = new Vector3d(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5);
        body.applyImpulseAtPoint(impulse, point);
    }
}
