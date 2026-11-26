package dev.sailworks.client.ponder;

import dev.sailworks.Sailworks;
import dev.sailworks.index.SailworksItems;
import net.createmod.ponder.api.registration.MultiTagBuilder;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.minecraft.resources.ResourceLocation;

/**
 * Registers Sailworks' Ponder scenes and index tag.
 *
 * <p>Client only: Ponder is a client-side library, so this class is loaded from
 * {@link dev.sailworks.client.ClientSetup}, which the mod constructor calls only
 * when the physical side is a client.
 *
 * <p>The two scene components are the items a player actually holds: the
 * controller block item and the Sail Link. Each storyboard uses the same
 * schematic; see {@link SailworksPonderScenes} for why.
 */
public final class SailworksPonderPlugin implements PonderPlugin {

    private static final ResourceLocation CONTROLLER =
            ResourceLocation.fromNamespaceAndPath(Sailworks.MOD_ID, "sail_controller");
    private static final ResourceLocation LINK =
            ResourceLocation.fromNamespaceAndPath(Sailworks.MOD_ID, "sail_link");
    private static final ResourceLocation SAILS_TAG =
            ResourceLocation.fromNamespaceAndPath(Sailworks.MOD_ID, "sails");

    @Override
    public String getModId() {
        return Sailworks.MOD_ID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        // Four pages on the controller: how the rig is built, how it furls and
        // produces thrust, how cloth and thickness are set, and how dye and
        // banners are applied. The link gets its own page because its flow is
        // three steps long and would not fit at the end of the first scene.
        helper.addStoryBoard(CONTROLLER, SailworksPonderScenes.SCHEMATIC, SailworksPonderScenes::rig);
        helper.addStoryBoard(CONTROLLER, SailworksPonderScenes.SCHEMATIC, SailworksPonderScenes::furl);
        helper.addStoryBoard(CONTROLLER, SailworksPonderScenes.SCHEMATIC, SailworksPonderScenes::cloth);
        helper.addStoryBoard(CONTROLLER, SailworksPonderScenes.SCHEMATIC, SailworksPonderScenes::dye);
        helper.addStoryBoard(LINK, SailworksPonderScenes.SCHEMATIC, SailworksPonderScenes::binding);
    }

    @Override
    public void registerTags(PonderTagRegistrationHelper<ResourceLocation> helper) {
        // addToIndex puts the tag in the Ponder index even when Create's own
        // index is the one being opened; without it the scenes are only
        // reachable by holding the item, which most players never try.
        helper.registerTag(SAILS_TAG)
                .title("Sails")
                .description("Rigging a sail, binding it to a controller, and finishing the canvas.")
                .addToIndex()
                .item(SailworksItems.SAIL_CONTROLLER.get())
                .register();

        MultiTagBuilder.Tag<ResourceLocation> tag = helper.addToTag(SAILS_TAG);
        tag.add(CONTROLLER);
        tag.add(LINK);
    }
}
