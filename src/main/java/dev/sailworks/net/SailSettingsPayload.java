package dev.sailworks.net;

import dev.sailworks.Sailworks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * "The player moved a slider on the rigging screen."
 *
 * <p>Client to server only, and deliberately thin: it carries the block the
 * screen was opened on and the two values the player ended on. Everything that
 * matters is decided by the server — the position is re-checked, the block
 * entity is re-looked-up and both numbers are clamped — because anything that
 * arrives over the network is untrusted input, even from our own client.
 *
 * @param pos       controller the screen belongs to
 * @param cloth     cloth carried, a multiple of the outline area
 * @param thickness half the sheet thickness, blocks
 */
public record SailSettingsPayload(BlockPos pos, float cloth, float thickness) implements CustomPacketPayload {

    public static final Type<SailSettingsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Sailworks.MOD_ID, "sail_settings"));

    /**
     * Three plain fields: a block position and two floats. No registry access
     * is needed to read them, which is why the registry-aware buffer type is
     * only the outer bound.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, SailSettingsPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, SailSettingsPayload::pos,
                    ByteBufCodecs.FLOAT, SailSettingsPayload::cloth,
                    ByteBufCodecs.FLOAT, SailSettingsPayload::thickness,
                    SailSettingsPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
