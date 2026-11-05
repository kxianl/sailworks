package dev.sailworks.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * Client-only wiring that has to run from the mod constructor.
 *
 * <p>Kept out of {@code Sailworks} because it names client-only NeoForge
 * classes: an integrated server loads {@code Sailworks} too, and the class
 * verifier must never have to resolve {@link ConfigurationScreen} there. The
 * caller checks the physical side before calling this class, so it is only
 * loaded on a client.
 *
 * <p>{@link ConfigurationScreen} is NeoForge's auto-generated config UI. Without
 * this extension point the "Config" button in the mod list has no screen to
 * open, which is why both config files existed but could not be edited in game.
 * It lists the CLIENT config everywhere and the SERVER config while a world (and
 * therefore an integrated server) is running.
 */
public final class ClientSetup {

    private ClientSetup() {
    }

    public static void registerConfigScreen(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }
}
