package dev.sailworks.content.controller;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sailworks.Sailworks;
import dev.sailworks.config.SailworksConfig;
import dev.sailworks.index.SailworksBlocks;
import dev.sailworks.sail.SailGeometry;
import dev.sailworks.sail.SailMesh;
import net.createmod.catnip.animation.LerpedFloat;
import net.createmod.catnip.lang.Lang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
 * <p>The block entity also owns everything derived from the rig: the bound
 * anchor list and the two mast heads (all in the controller's own block space),
 * the sail frame fitted to them, the dye colour and the client-side render
 * state. Nothing here is per-anchor state; the anchor and mast blocks are
 * stateless.
 *
 * <p>Anchors are bound by hand, with the sail link item, and never discovered
 * by scanning. That is deliberate: a scan has to decide which blocks are "near"
 * a controller, which is wrong as soon as two sails share a yard, and it cannot
 * see blocks in a Sable sub-level without guessing how the level loads chunks.
 * A binding is just a position the player pointed at, validated against the
 * controller's own level.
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

    /** Physics failures between log lines; see {@link #reportPhysicsFailure}. */
    private static final int PHYSICS_FAILURE_COOLDOWN = 200;

    private float unfurl;
    private float lastSyncedUnfurl;

    private final LerpedFloat clientUnfurl = LerpedFloat.linear().startWithValue(0);

    /** M1 probe only; removed once thrust is enabled. */
    private double pendingProbeImpulse;
    private int probeLogTicks;

    /** Remaining physics failures to swallow before the next log line. */
    private int physicsFailureCooldown;

    /** Bound anchor blocks, in the controller's block space. At most MAX_ANCHORS. */
    private final List<BlockPos> anchors = new ArrayList<>();

    /**
     * How many mast heads one sail takes. Two, because two points define the
     * yard line and a line is all the geometry needs; more would only be more
     * blocks to break.
     */
    public static final int MAST_SLOTS = 2;

    /**
     * Bound mast heads, in the controller's block space, at most {@link
     * #MAST_SLOTS}.
     *
     * <p>The masts carry no state and no kinetic connection: they are the two
     * ends of the yard, the spar the cloth hangs from. That makes the geometry
     * purely local to the sail — the axis is the line through these two blocks,
     * so nothing has to be inferred from the controller's facing, and a rig
     * built at any angle works without the player having to think about which
     * way the shaft points.
     */
    private final List<BlockPos> masts = new ArrayList<>();

    /** Revalidation runs every second: bound anchors can be broken. */
    private int anchorCheckCountdown;

    /**
     * Why the last {@link #bindAnchors} call refused anchors.
     *
     * <p>Transient, server-only, and only read immediately after a binding by
     * the link item so it can say why fewer anchors were bound than selected.
     * Not saved: it describes an interaction, not the sail.
     */
    private BindReport lastBindReport = BindReport.EMPTY;

    /**
     * Cached {@link SailGeometry#fit} result. {@code null} with
     * {@code frameValid} set means "no sail" (fewer than three anchors, or a
     * degenerate layout), which is a normal state and must not be recomputed
     * every frame.
     */
    @Nullable
    private SailGeometry.SailFrame cachedFrame;
    private boolean frameValid;

    /**
     * Sub-level the bound anchors and masts belong to.
     *
     * <p>Block positions alone cannot tell "the chunk is unloaded" from "this
     * controller was moved to a different sub-level". Sable attaches a
     * controller to a new body when a physics bearing splits or cancels the
     * old one; the binding list then points into the previous plot, the sail
     * stops rendering, but the cached frame would still pay thrust. Remembering
     * the sub-level UUID lets the physics tick notice that and clear the stale
     * binding instead of pushing with it.
     *
     * <p>Saved with the controller (not sent to clients, which never consult
     * it). Null means "not known yet", e.g. a save from before this field.
     */
    @Nullable
    private UUID boundSubLevelId;

    /**
     * Sub-level the controller is in right now, refreshed by
     * {@link #sable$tick}. Server only; used to stamp a new binding with the
     * current body without waiting for the next physics step.
     */
    @Nullable
    private UUID currentSubLevelId;

    /** Counts up while the sheet is moving; drives the periodic cloth rustle. */
    private int rustleTicks;

    /**
     * Cloth carried, as a multiple of the outline's area. 1.0 is a taut flat
     * sheet; anything above that is slack and billows. This is the value the
     * settings screen edits, and the one that turns "how much cloth" into a
     * shape (see {@link SailGeometry}).
     */
    private float cloth = (float) SailGeometry.DEFAULT_CLOTH;

    /**
     * Half the sheet's thickness, blocks. The renderer draws two layers this
     * far apart and the routing keeps both of them out of blocks, so changing
     * this changes what the player sees *and* what the clearance test checks.
     */
    private float halfThickness = (float) SailMesh.HALF_THICKNESS;

    /**
     * Cloth colour, or {@code null} for the undyed canvas. The texture is a
     * light canvas and is multiplied by {@link DyeColor#getTextureDiffuseColor()},
     * so dyeing tints it rather than replacing it.
     */
    private DyeColor dye;

    /**
     * Banner pattern layers painted over the cloth, in application order.
     *
     * <p>Stored exactly as the banner item's {@code BANNER_PATTERNS} component,
     * so copying is a straight component copy and a future pattern added by
     * datapack works without this mod knowing its name. The banner's base
     * colour is not part of this component (it comes from the item), so the
     * block interaction sets the sail's dye separately; the two together make
     * the cloth look like the banner stretched over the rig.
     *
     * <p>Empty is the normal state (plain cloth). Capped on render, not here:
     * vanilla draws at most 16 layers, and keeping the extra data costs nothing
     * and would avoid losing a pattern if that cap ever changes.
     */
    private BannerPatternLayers bannerPatterns = BannerPatternLayers.EMPTY;

    public SailControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /**
     * True when this is the decorative controller, which has no kinetic input
     * and applies no force.
     *
     * <p>Decided from the block state rather than stored in NBT: the variant is
     * a property of the block, so a save, a schematic or a client packet cannot
     * make a powered controller quietly stop pushing (or the reverse).
     */
    public boolean isDecorative() {
        return getBlockState().is(SailworksBlocks.SAIL_CONTROLLER_DECOR.get());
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

        // The decorative variant has no shaft, so there is nothing to read and
        // nothing to furling. Its sheet is pinned at full spread by getUnfurl.
        if (isDecorative()) {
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
        ListTag mastTags = new ListTag();
        for (BlockPos mast : masts) {
            mastTags.add(LongTag.valueOf(mast.asLong()));
        }
        tag.put("Masts", mastTags);
        if (dye != null) {
            tag.putString("Dye", dye.getSerializedName());
        }
        // Encoded with the registry-aware provider rather than copied as raw
        // NBT: a pattern is a holder, and an id from a removed datapack must
        // fail to decode instead of being written back as garbage.
        if (!bannerPatterns.layers().isEmpty()) {
            tag.put("BannerPatterns", BannerPatternLayers.CODEC
                    .encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), bannerPatterns)
                    .getOrThrow());
        }
        tag.putFloat("Cloth", cloth);
        tag.putFloat("Thickness", halfThickness);
        // Server-only: the client never compares sub-levels, and a UUID in the
        // sync packet would only be noise.
        if (!clientPacket && boundSubLevelId != null) {
            tag.putString("BoundSubLevel", boundSubLevelId.toString());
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
        masts.clear();
        ListTag mastTags = tag.getList("Masts", Tag.TAG_LONG);
        for (int i = 0; i < mastTags.size() && masts.size() < MAST_SLOTS; i++) {
            masts.add(BlockPos.of(((LongTag) mastTags.get(i)).getAsLong()));
        }
        // Saves from before masts came in pairs stored a single "Mast". Reading
        // it as the first of two keeps the old yard line instead of silently
        // dropping the block the player placed.
        if (masts.isEmpty() && tag.contains("Mast")) {
            masts.add(BlockPos.of(tag.getLong("Mast")));
        }
        // byName returns the fallback (null) for an unknown name, which is what
        // an old save or a removed colour should degrade to.
        dye = tag.contains("Dye") ? DyeColor.byName(tag.getString("Dye"), null) : null;
        // Missing patterns are normal for every save from before banners; a
        // pattern from a removed datapack decodes to empty, which leaves plain
        // cloth rather than a half-broken render.
        bannerPatterns = tag.contains("BannerPatterns")
                ? BannerPatternLayers.CODEC
                        .parse(registries.createSerializationContext(NbtOps.INSTANCE), tag.get("BannerPatterns"))
                        .result()
                        .orElse(BannerPatternLayers.EMPTY)
                : BannerPatternLayers.EMPTY;
        // Saves from before the rigging screen have no cloth thickness: they get
        // the defaults, which is exactly what they were drawn with.
        cloth = clampCloth(tag.contains("Cloth") ? tag.getFloat("Cloth") : (float) SailGeometry.DEFAULT_CLOTH);
        halfThickness = clampThickness(tag.contains("Thickness")
                ? tag.getFloat("Thickness") : (float) SailMesh.HALF_THICKNESS);
        if (!clientPacket) {
            boundSubLevelId = null;
            if (tag.contains("BoundSubLevel")) {
                try {
                    boundSubLevelId = UUID.fromString(tag.getString("BoundSubLevel"));
                } catch (IllegalArgumentException ignored) {
                    // Malformed UUID: treat it like an old save and adopt the
                    // first physics tick's sub-level.
                }
            }
        }
        invalidateFrame();
        if (clientPacket) {
            clientUnfurl.chase(unfurl, CLIENT_CHASE_SPEED, LerpedFloat.Chaser.EXP);
        }
    }

    // ---------------------------------------------------------------------
    // Anchors
    // ---------------------------------------------------------------------

    /**
     * Binds anchors the player selected with the sail link, skipping anything
     * that is not a sail anchor in this controller's own block space, is
     * further away than {@link SailworksConfig#MAX_SPAN}, is already bound, or
     * would make the sail larger than {@link SailworksConfig#MAX_AREA}.
     *
     * <p>Server only. Validation deliberately reads
     * {@code this.level.getBlockState}: positions clicked in another level (a
     * different Sable sub-level, or a plot coordinate that leaked into the
     * overworld) then fail the anchor check instead of silently binding a
     * block that is not there.
     *
     * @return how many anchors are bound after the call
     */
    public int bindAnchors(List<BlockPos> candidates) {
        if (level == null || level.isClientSide) {
            return anchors.size();
        }

        int maxAnchors = SailworksConfig.MAX_ANCHORS.get();
        double maxSpan = SailworksConfig.MAX_SPAN.get();
        double maxSpanSq = maxSpan * maxSpan;
        boolean changed = false;
        int notAnchor = 0;
        int duplicate = 0;
        int far = 0;
        int area = 0;
        int full = 0;

        for (int index = 0; index < candidates.size(); index++) {
            if (anchors.size() >= maxAnchors) {
                // Everything left is unprocessable for the same reason.
                full += candidates.size() - index;
                break;
            }
            BlockPos pos = candidates.get(index).immutable();
            if (anchors.contains(pos)) {
                duplicate++;
                continue;
            }
            // A level that cannot see its chunks reports air everywhere; Sable
            // sub-levels may do exactly that. The click already proved the
            // block is an anchor in the level the player pointed at, so when
            // this level admits it has nothing loaded there, fall back to the
            // distance check alone instead of rejecting a good binding.
            if (!level.getBlockState(pos).is(SailworksBlocks.SAIL_ANCHOR.get()) && level.isLoaded(pos)) {
                notAnchor++;
                continue;
            }
            if (distSqr(worldPosition, pos) > maxSpanSq) {
                far++;
                continue;
            }
            // Test the hull with this anchor in place before committing it. The
            // convex hull only grows when points are added, so once one anchor
            // is over the cap, every later one is too; stop instead of fitting
            // the rest.
            if (exceedsMaxArea(pos)) {
                area += candidates.size() - index;
                break;
            }
            anchors.add(pos);
            changed = true;
        }
        lastBindReport = new BindReport(notAnchor, duplicate, far, area, full);

        if (changed) {
            invalidateFrame();
            anchorCheckCountdown = 20;
            // Stamp the binding with the sub-level it was made in, so a later
            // sub-level change can tell a stale binding from a merely unloaded
            // chunk.
            boundSubLevelId = currentSubLevelId;
            setChanged();
            sendData();
        }
        return anchors.size();
    }

    /**
     * Why the last {@link #bindAnchors} call kept fewer anchors than it was
     * given, one count per reason.
     *
     * <p>Server only and valid only immediately after the binding call: the
     * link item reads it to turn "3 skipped" into something the player can act
     * on. The counts always add up to the number of candidates that were not
     * bound, including the ones the loop never reached after hitting a cap.
     */
    public BindReport getLastBindReport() {
        return lastBindReport;
    }

    /** One count per binding-refusal reason; see {@link #getLastBindReport()}. */
    public record BindReport(int notAnchor, int duplicate, int far, int area, int full) {

        public static final BindReport EMPTY = new BindReport(0, 0, 0, 0, 0);

        /** Total anchors from the selection that were not bound. */
        public int skipped() {
            return notAnchor + duplicate + far + area + full;
        }
    }

    /**
     * Whether the sail would exceed {@code anchors.maxArea} with {@code extra}
     * bound as well.
     *
     * <p>Fits the frame directly instead of going through {@link #getSailFrame()}:
     * the tentative anchor is not in the list yet, and invalidating the cached
     * frame for a set that may be rejected would make the renderer rebuild for
     * nothing. A fit over at most ten points, only on a player interaction, is
     * cheaper than that churn.
     */
    private boolean exceedsMaxArea(BlockPos extra) {
        double maxArea = SailworksConfig.MAX_AREA.get();
        if (maxArea <= 0.0) {
            return false;
        }
        Vec3 origin = Vec3.atCenterOf(getFrameOrigin());
        List<Vec3> offsets = new ArrayList<>(masts.size() + anchors.size() + 1);
        for (BlockPos mast : masts) {
            offsets.add(Vec3.atCenterOf(mast).subtract(origin));
        }
        for (BlockPos anchor : anchors) {
            offsets.add(Vec3.atCenterOf(anchor).subtract(origin));
        }
        offsets.add(Vec3.atCenterOf(extra).subtract(origin));
        SailGeometry.SailFrame frame = SailGeometry.fit(axis(), offsets,
                new SailGeometry.SailOptions(masts.size(), facing(), cloth));
        return frame != null && frame.area() > maxArea;
    }

    /**
     * Binds mast heads as the two ends of the yard.
     *
     * <p>Server only, and validated the same way as an anchor: wrong block in
     * the controller's own space, or too far away, means the binding is refused
     * rather than stored and discovered later. Only the first {@link
     * #MAST_SLOTS} candidates are kept; the list is cleared first, because the
     * link always sends the whole selection.
     *
     * @return how many mast heads are bound after the call
     */
    public int bindMasts(List<BlockPos> candidates) {
        if (level == null || level.isClientSide) {
            return masts.size();
        }
        double maxSpan = SailworksConfig.MAX_SPAN.get();
        double maxSpanSq = maxSpan * maxSpan;

        List<BlockPos> valid = new ArrayList<>(MAST_SLOTS);
        for (BlockPos candidate : candidates) {
            if (valid.size() >= MAST_SLOTS) {
                break;
            }
            BlockPos pos = candidate.immutable();
            if (valid.contains(pos)) {
                continue;
            }
            // Same fallback as the anchors: a level that cannot see its chunks
            // reports air, and the click already proved the block is a mast.
            if (!level.getBlockState(pos).is(SailworksBlocks.SAIL_MAST.get()) && level.isLoaded(pos)) {
                continue;
            }
            if (distSqr(worldPosition, pos) > maxSpanSq) {
                continue;
            }
            valid.add(pos);
        }

        if (valid.equals(masts)) {
            return masts.size();
        }
        masts.clear();
        masts.addAll(valid);
        invalidateFrame();
        boundSubLevelId = currentSubLevelId;
        setChanged();
        sendData();
        return masts.size();
    }

    /** The bound mast heads, up to {@link #MAST_SLOTS}; empty means no yard. */
    public List<BlockPos> getMasts() {
        return List.copyOf(masts);
    }

    /**
     * The point the sail frame is measured from, and the line it furls towards.
     *
     * <p>With a yard bound this is the first mast head, which sits on the yard
     * line; without one it is the controller. The mesh, the renderer and every
     * (a, b) coordinate use this as their origin, so binding a mast moves the
     * whole sail without touching the anchors.
     */
    public BlockPos getFrameOrigin() {
        return masts.isEmpty() ? worldPosition : masts.get(0);
    }

    /** Drops every binding. The anchors themselves are untouched. */
    public void unbindAll() {
        if (anchors.isEmpty() && masts.isEmpty()) {
            return;
        }
        anchors.clear();
        masts.clear();
        invalidateFrame();
        boundSubLevelId = currentSubLevelId;
        setChanged();
        sendData();
    }

    /** Drops anchors and masts that no longer exist. Unloaded chunks are left alone. */
    private void revalidateAnchors() {
        if (anchors.isEmpty() && masts.isEmpty()) {
            return;
        }
        boolean changed = anchors.removeIf(pos -> level.isLoaded(pos)
                && !level.getBlockState(pos).is(SailworksBlocks.SAIL_ANCHOR.get()));
        if (masts.removeIf(pos -> level.isLoaded(pos)
                && !level.getBlockState(pos).is(SailworksBlocks.SAIL_MAST.get()))) {
            changed = true;
        }
        if (changed) {
            invalidateFrame();
            setChanged();
            sendData();
        }
    }

    private void invalidateFrame() {
        cachedFrame = null;
        frameValid = false;
    }

    public List<BlockPos> getAnchors() {
        return List.copyOf(anchors);
    }

    public int getAnchorCount() {
        return anchors.size();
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
        // A decorative controller never joins a kinetic network, but report 0
        // explicitly so no code path can make scenery cost stress.
        if (isDecorative()) {
            lastStressApplied = 0.0f;
            return 0.0f;
        }
        double area = getSailArea();
        lastStressApplied = (float) (SailworksConfig.STRESS_IMPACT_PER_BLOCK_AREA.get() * Math.max(1.0, area));
        return lastStressApplied;
    }

    /**
     * The fitted sail, in coordinates relative to {@link #getFrameOrigin()},
     * or {@code null} when the bound anchors do not enclose an area.
     *
     * <p>Cached: the renderer asks once per frame and the physics tick once per
     * step, while the anchors only change on player action or chunk reload.
     * The cache is invalidated by every mutation of the anchor list or the
     * mast, so the two entry points always see the same frame.
     */
    @Nullable
    public SailGeometry.SailFrame getSailFrame() {
        if (frameValid) {
            return cachedFrame;
        }
        frameValid = true;
        Vec3 origin = Vec3.atCenterOf(getFrameOrigin());
        // Masts first, because SailGeometry.fit reads the leading entries as
        // the yard. They are also part of the outline: the cloth has to reach
        // up to the spar even when every anchor sits below it.
        List<Vec3> offsets = new ArrayList<>(masts.size() + anchors.size());
        for (BlockPos mast : masts) {
            offsets.add(Vec3.atCenterOf(mast).subtract(origin));
        }
        for (BlockPos anchor : anchors) {
            offsets.add(Vec3.atCenterOf(anchor).subtract(origin));
        }
        // The facing is passed in, not used as the axis: it decides which side
        // of the cloth is the front (and therefore where the thrust points),
        // while the yard still decides the plane and the furling axis.
        cachedFrame = SailGeometry.fit(axis(), offsets,
                new SailGeometry.SailOptions(masts.size(), facing(), cloth));
        return cachedFrame;
    }

    /** The controller's facing as a unit vector. */
    private Vec3 facing() {
        return Vec3.atLowerCornerOf(getBlockState().getValue(SailControllerBlock.FACING).getNormal());
    }

    /** Area of the sail in blocks squared; 0 without a valid frame. */
    public double getSailArea() {
        SailGeometry.SailFrame frame = getSailFrame();
        return frame == null ? 0.0 : frame.area();
    }

    /** Unit normal of the sail plane; also the thrust direction. */
    public Vec3 getSailNormal() {
        SailGeometry.SailFrame frame = getSailFrame();
        return frame == null ? SailGeometry.perpendicular(axis()) : frame.normal();
    }

    /**
     * The furling axis: the line through the two mast heads, or the controller's
     * shaft when fewer than two are bound.
     *
     * <p>Deriving it from the masts rather than the shaft is what makes the rig
     * intuitive: the yard is a thing the player built, and a sail hung under it
     * should not tilt because someone rotated the controller.
     */
    private Vec3 axis() {
        Vec3 fallback = facing();
        if (masts.size() < 2) {
            return fallback;
        }
        return SailGeometry.yardAxis(Vec3.atCenterOf(masts.get(0)), Vec3.atCenterOf(masts.get(1)), fallback);
    }

    private static double distSqr(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dy = a.getY() - b.getY();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * 0 = furled, 1 = fully spread.
     *
     * <p>The decorative variant is always fully spread: it has no kinetic input,
     * so there is no way to furl it, and a decoration that sits rolled up would
     * be a worse default than a sheet on display.
     */
    public float getUnfurl() {
        return isDecorative() ? 1.0f : unfurl;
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

    /** Banner pattern layers painted over the cloth; empty is plain cloth. */
    public BannerPatternLayers getBannerPatterns() {
        return bannerPatterns;
    }

    /**
     * Server only, like {@link #setDyeColor}: copying a banner is a block
     * interaction, so the sync packet is sent from here.
     *
     * <p>Passing {@link BannerPatternLayers#EMPTY} clears the pattern, which is
     * what a plain (unpatterned) banner does.
     */
    public void setBannerPatterns(BannerPatternLayers patterns) {
        BannerPatternLayers next = patterns == null ? BannerPatternLayers.EMPTY : patterns;
        if (bannerPatterns.equals(next)) {
            return;
        }
        bannerPatterns = next;
        setChanged();
        sendData();
    }

    // ---------------------------------------------------------------------
    // Rigging (cloth and thickness)
    // ---------------------------------------------------------------------

    /** Cloth carried, as a multiple of the outline's area; see {@link SailGeometry#DEFAULT_CLOTH}. */
    public float getCloth() {
        return cloth;
    }

    /** Half the sheet's thickness, blocks. */
    public float getHalfThickness() {
        return halfThickness;
    }

    /**
     * Applies a new cloth/thickness pair from the rigging screen.
     *
     * <p>Server only, and clamped here rather than in the packet handler: the
     * packet is untrusted input, and this method is also what an old save or a
     * future command would go through. A no-op change is dropped so a client
     * that scrolls past a value does not cause a packet storm of updates.
     */
    public void applyRigging(float newCloth, float newThickness) {
        float clampedCloth = clampCloth(newCloth);
        float clampedThickness = clampThickness(newThickness);
        boolean frameChanged = Math.abs(clampedCloth - cloth) > 1e-4f;
        boolean thicknessChanged = Math.abs(clampedThickness - halfThickness) > 1e-6f;
        if (!frameChanged && !thicknessChanged) {
            return;
        }
        cloth = clampedCloth;
        halfThickness = clampedThickness;
        if (frameChanged) {
            // The belly is part of the fitted frame, not of the mesh.
            invalidateFrame();
        }
        setChanged();
        sendData();
    }

    private static float clampCloth(float value) {
        return Mth.clamp(Float.isFinite(value) ? value : (float) SailGeometry.DEFAULT_CLOTH,
                (float) SailGeometry.MIN_CLOTH, (float) SailGeometry.MAX_CLOTH);
    }

    private static float clampThickness(float value) {
        return Mth.clamp(Float.isFinite(value) ? value : (float) SailMesh.HALF_THICKNESS,
                (float) SailMesh.MIN_HALF_THICKNESS, (float) SailMesh.MAX_HALF_THICKNESS);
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
        if (isDecorative()) {
            // No speed line: there is no kinetic network behind this block, and
            // "0 RPM" reads like a stalled machine rather than like scenery.
            Lang.builder(Sailworks.MOD_ID)
                    .translate("goggles.decorative")
                    .style(ChatFormatting.GRAY)
                    .forGoggles(tooltip);
        } else {
            // Kinetic speed and stress lines first, the same as any Create machine.
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        }

        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.sail")
                .style(ChatFormatting.GOLD)
                .forGoggles(tooltip);

        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.unfurl", Math.round(getUnfurl() * 100.0f) + "%")
                .forGoggles(tooltip, 1);

        int anchorCount = anchors.size();
        // The outline is the anchors *plus* the mast heads: two mast heads and
        // one anchor are already a triangular sail. Colouring this line by the
        // anchor count alone used to redden a rig that was perfectly usable.
        int outlinePoints = anchorCount + masts.size();
        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.anchors", anchorCount)
                .style(outlinePoints < SailGeometry.MIN_OUTLINE_POINTS
                        ? ChatFormatting.RED : ChatFormatting.GRAY)
                .forGoggles(tooltip, 1);

        // The yard is what decides the sail's plane, so the goggles report how
        // many of its two ends are bound rather than just "yes/no". The
        // decorative controller can never furl, so it needs no yard: saying
        // "0/2" in red there would send the player building two blocks that
        // change nothing. A complete pair still gets the normal reading, since
        // two mast heads do decide the plane for either variant.
        if (!isDecorative() || masts.size() >= MAST_SLOTS) {
            Lang.builder(Sailworks.MOD_ID)
                    .translate("goggles.masts", masts.size(), MAST_SLOTS)
                    .style(masts.size() >= MAST_SLOTS ? ChatFormatting.GRAY : ChatFormatting.RED)
                    .forGoggles(tooltip, 1);
        } else {
            Lang.builder(Sailworks.MOD_ID)
                    .translate("goggles.masts_optional")
                    .style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        }

        if (outlinePoints < SailGeometry.MIN_OUTLINE_POINTS) {
            // No polygon, no sail: say how to fix it instead of printing 0.0.
            Lang.builder(Sailworks.MOD_ID)
                    .translate("goggles.bind_hint", SailGeometry.MIN_OUTLINE_POINTS)
                    .style(ChatFormatting.DARK_GRAY)
                    .forGoggles(tooltip, 1);
            return true;
        }

        SailGeometry.SailFrame frame = getSailFrame();
        if (frame == null) {
            // Enough points, but they sit on one line: not a sail.
            Lang.builder(Sailworks.MOD_ID)
                    .translate("goggles.degenerate")
                    .style(ChatFormatting.RED)
                    .forGoggles(tooltip, 1);
            return true;
        }

        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.area", String.format("%.1f", frame.area()))
                .forGoggles(tooltip, 1);
        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.size", String.format("%.1f", frame.width()),
                        String.format("%.1f", frame.height()))
                .forGoggles(tooltip, 1);
        // Both are editable in the rigging screen, so the goggles are where you
        // read them back without opening it.
        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.cloth", Math.round(cloth * 100.0f) + "%")
                .forGoggles(tooltip, 1);
        Lang.builder(Sailworks.MOD_ID)
                .translate("goggles.thickness", String.format("%.3f", halfThickness))
                .forGoggles(tooltip, 1);
        return true;
    }

    /** Interpolated client value, safe to call from the render thread. */
    public float getClientUnfurl(float partialTick) {
        // Decorative: always spread, and no interpolation to set up (the value
        // starts at 0 and would otherwise leave the sheet rolled up for a
        // second after the client loads the block).
        return isDecorative() ? 1.0f : clientUnfurl.getValue(partialTick);
    }

    /**
     * Ponder preview helper: pin the client's furl position without a server.
     *
     * <p>Only {@link #clientUnfurl} is read by the renderer, and normally it is
     * moved by a server packet. A Ponder scene loads block data on the client
     * and never runs the server tick, so without this the sheet would stay
     * rolled up in every scene even though the structure says unfurl 1.0.
     * Lives on the block entity so the field stays private; it is harmless
     * outside Ponder because the next server sync overwrites it.
     */
    public void setPreviewUnfurl(float value) {
        unfurl = Mth.clamp(value, 0.0f, 1.0f);
        clientUnfurl.startWithValue(unfurl);
    }

    /**
     * Client preview only: changes the cloth amount for a Ponder scene.
     *
     * <p>The belly lives in the fitted frame, so the cache has to be
     * invalidated just like {@link #applyRigging} does; no sync packet is sent
     * because a Ponder scene runs entirely on the client.
     */
    public void setPreviewCloth(float value) {
        cloth = clampCloth(value);
        invalidateFrame();
    }

    /**
     * Client preview only: changes half the sheet thickness for a Ponder scene.
     *
     * <p>Only the renderer's two layers and the rim use this, so no frame
     * invalidation is needed; see {@link #setPreviewCloth}.
     */
    public void setPreviewThickness(float value) {
        halfThickness = clampThickness(value);
    }

    /**
     * Client preview only: recolours the cloth for a Ponder scene.
     *
     * <p>{@link #setDyeColor} is server-only because it sends a sync packet;
     * a Ponder scene runs on the client and has no server to send to. The
     * renderer reads the field directly, so this is enough for the preview.
     */
    public void setPreviewDyeColor(@Nullable DyeColor color) {
        dye = color;
    }

    /**
     * Client preview only: stamps pattern layers for a Ponder scene.
     *
     * <p>Same reason as {@link #setPreviewDyeColor}: no sync packet, just the
     * field the renderer reads.
     */
    public void setPreviewBannerPatterns(BannerPatternLayers patterns) {
        bannerPatterns = patterns == null ? BannerPatternLayers.EMPTY : patterns;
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

    /**
     * Sable ticks every actor in its sub-level; cache the current body's UUID
     * so a binding made between two physics steps is stamped with the right
     * sub-level.
     */
    @Override
    public void sable$tick(ServerSubLevel subLevel) {
        if (level == null || level.isClientSide) {
            return;
        }
        currentSubLevelId = subLevel.getUniqueId();
    }

    /**
     * Sable's per-sub-level physics callback.
     *
     * <p>Everything this method does is wrapped: it runs inside Sable's physics
     * step, where an exception does not just lose this sail, it can take the
     * whole sub-level with it. A sail that fails to push is a bug report; a
     * sail that fails to push and takes the ship is a lost world.
     */
    @Override
    public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle body, double dt) {
        if (level == null || level.isClientSide) {
            return;
        }
        // Scenery must not move the ship. Skipping the whole callback (rather
        // than only the thrust call) also keeps the probe log quiet for it.
        if (isDecorative()) {
            return;
        }
        try {
            if (!body.isValid()) {
                return;
            }
            currentSubLevelId = subLevel.getUniqueId();
            if (subLevel.isRemoved() || !bindingsMatchSubLevel(currentSubLevelId)) {
                clearBindingsForSubLevelChange(currentSubLevelId);
                return;
            }

            String skipped = applySailThrust(subLevel, body, dt);
            applyPendingProbe(subLevel);

            // The probe line doubles as the answer to "is this controller even
            // being called?". If it never appears while the player watches a
            // ship with a sail on it, the block entity is not registered as a
            // sub-level actor, and no amount of thrust tuning will help.
            if (SailworksConfig.PROBE_LOG_PHYSICS.get() && --probeLogTicks <= 0) {
                probeLogTicks = 20;
                // The no-arg accessor is deprecated in Sable 2.0.4; the
                // dest-form overload reuses one vector instead of allocating
                // per log line.
                Vector3d velocity = body.getLinearVelocity(new Vector3d());
                LOGGER.info("[sailworks/probe] blockPos={} subLevel={} velocity={} unfurl={} rpm={} mass={} thrust={}",
                        worldPosition, subLevel.getName(), velocity, unfurl, getSpeed(),
                        subLevel.getMassTracker().getMass(),
                        skipped == null ? "applied" : skipped);
            }
        } catch (RuntimeException failure) {
            reportPhysicsFailure(failure);
        }
    }

    /**
     * Logs a physics failure without flooding the log.
     *
     * <p>The cooldown counts failures, not ticks, so a persistent bug is
     * reported once every {@link #PHYSICS_FAILURE_COOLDOWN} occurrences while a
     * one-off is still visible.
     */
    private void reportPhysicsFailure(RuntimeException failure) {
        if (physicsFailureCooldown > 0) {
            physicsFailureCooldown--;
            return;
        }
        physicsFailureCooldown = PHYSICS_FAILURE_COOLDOWN;
        LOGGER.error("Sail physics tick failed at {}; thrust suppressed until it recovers",
                worldPosition, failure);
    }

    /**
     * Whether the bound positions still belong to the body the controller is
     * on.
     *
     * <p>A null stamp means "unknown" (a save from before this field, or the
     * first tick after loading) and is adopted rather than treated as a change.
     */
    private boolean bindingsMatchSubLevel(UUID current) {
        if (current == null) {
            // A body without an id yet is not evidence of a change; compare
            // again on a later tick.
            return true;
        }
        if (boundSubLevelId == null) {
            boundSubLevelId = current;
            return true;
        }
        return boundSubLevelId.equals(current);
    }

    /**
     * Drops a binding that points into a sub-level the controller has left.
     *
     * <p>Sable gives the controller a new body when a physics bearing creates,
     * splits or cancels a sub-level. The stored block positions still decode,
     * so the cached frame survives, the renderer has nothing to draw, and the
     * old code kept paying thrust with it. Clearing the binding here is what
     * makes the sail data follow the body: the player re-binds on the new rig.
     */
    private void clearBindingsForSubLevelChange(UUID current) {
        UUID previous = boundSubLevelId;
        boundSubLevelId = current;
        if (anchors.isEmpty() && masts.isEmpty()) {
            return;
        }
        LOGGER.info("[sailworks] clearing sail at {}: sub-level changed from {} to {}",
                worldPosition, previous, current);
        anchors.clear();
        masts.clear();
        invalidateFrame();
        setChanged();
        sendData();
    }

    /**
     * The M1 probe, kept out of the real thrust path.
     *
     * <p>Deliberately a pure impulse at the controller: the probe exists to
     * prove that a force reaching the sub-level moves it in the expected
     * direction, not to prove that a point of application is right. It goes
     * through the same force group as real thrust so the two cannot diverge.
     */
    private void applyPendingProbe(ServerSubLevel subLevel) {
        if (pendingProbeImpulse == 0.0) {
            return;
        }
        if (isDecorative()) {
            // The block refuses to queue a probe (see SailDecorControllerBlock),
            // but a save written by another variant still must not move scenery.
            pendingProbeImpulse = 0.0;
            return;
        }
        Vector3d impulse = normalVector().mul(pendingProbeImpulse);
        pendingProbeImpulse = 0.0;
        if (!isFinite(impulse)) {
            return;
        }
        queueImpulse(subLevel, controllerPoint(), impulse);
        LOGGER.info("[sailworks/probe] linear impulse={} blockPos={}", impulse, worldPosition);
    }

    /**
     * Pushes the sub-level along the sail normal.
     *
     * <p>Units: {@code thrustPerBlockArea} is newtons per block of enclosed
     * area, so the force is in {@code N}; Sable's force group takes an impulse,
     * which is {@code force * dt} in {@code N*s}.
     *
     * <p>The impulse is submitted through {@link ForceGroups#PROPULSION}, the
     * same way Sable's own propeller blocks do it, and at the sail's own block
     * position. That is not a stylistic choice: a sub-level's physics bodies
     * live in the plot's block frame, so a point (or a direction) taken from
     * anywhere else silently becomes a lever arm hundreds of blocks long. Sable
     * publishes the frame through this API by using it, so following the
     * propeller is the only reading of the frame that is known to be right.
     *
     * @return {@code null} when thrust was applied, or a short reason it was
     *         not — the probe log prints it, which is how a "no thrust" report
     *         gets narrowed down without a debugger
     */
    @Nullable
    private String applySailThrust(ServerSubLevel subLevel, RigidBodyHandle body, double dt) {
        if (isDecorative()) {
            return "decorative";
        }
        if (!SailworksConfig.ENABLE_THRUST.get()) {
            return "thrust-disabled";
        }
        if (!body.isValid()) {
            return "body-invalid";
        }
        if (!(dt > 0.0)) {
            return "dt-zero";
        }

        SailGeometry.SailFrame frame = getSailFrame();
        if (frame == null || !(frame.area() > 0.0)) {
            return "no-sail";
        }
        if (!(unfurl > 0.0f)) {
            return "furled";
        }

        double force = Math.min(SailworksConfig.THRUST_PER_BLOCK_AREA.get() * frame.area() * unfurl,
                SailworksConfig.MAX_THRUST.get());
        if (!(force > 1.0e-6) || !Double.isFinite(force)) {
            return "force-zero";
        }

        Vector3d impulse = new Vector3d(frame.normal().x, frame.normal().y, frame.normal().z)
                .mul(force * dt);
        if (!isFinite(impulse)) {
            return "impulse-invalid";
        }
        queueImpulse(subLevel, controllerPoint(), impulse);
        return null;
    }

    /**
     * Adds one impulse at one point to Sable's propulsion force group.
     *
     * <p>The group is drained by the physics system in the same step, after
     * every {@code sable$physicsTick} has run, so nothing here needs to know
     * when the step is.
     */
    private static void queueImpulse(ServerSubLevel subLevel, Vector3dc point, Vector3dc impulse) {
        QueuedForceGroup group = subLevel.getOrCreateQueuedForceGroup(ForceGroups.PROPULSION.get());
        group.applyAndRecordPointForce(point, impulse);
    }

    /**
     * The controller's centre in the sub-level's block frame.
     *
     * <p>{@code worldPosition} is already in that frame: a sub-level's block
     * entities live in the plot's own level, whose coordinates are the ones the
     * physics body uses.
     */
    private Vector3d controllerPoint() {
        return new Vector3d(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5);
    }

    /** The controller's facing as a unit vector: the direction the shaft points. */
    private Vector3d normalVector() {
        Vec3 normal = facing();
        return new Vector3d(normal.x, normal.y, normal.z);
    }

    /** Rejects NaN and infinity before they reach the physics engine. */
    private static boolean isFinite(Vector3d vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
