package dev.realisticx;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * Runs before Minecraft (and before Iris reads its config), so the pack + settings are
 * already in place when the game starts.
 */
public class RealisticXPreLaunch implements PreLaunchEntrypoint {
    private static final String PACK_FILE = "Bliss.zip";

    @Override
    public void onPreLaunch() {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return;
        try {
            FabricLoader loader = FabricLoader.getInstance();
            Path gameDir = loader.getGameDir();
            Path cfg = loader.getConfigDir().resolve("realisticx.properties");

            PackInstaller.Settings settings = PackInstaller.Settings.load(cfg);

            InputStream pack = RealisticXPreLaunch.class.getResourceAsStream("/realisticx/pack/" + PACK_FILE);
            InputStream preset = RealisticXPreLaunch.class
                    .getResourceAsStream("/realisticx/presets/" + settings.preset + ".properties");

            PackInstaller.Result r = PackInstaller.install(gameDir, settings, PACK_FILE, pack, preset);

            if (r.presetApplied) settings.applyPresetOnNextLaunch = false;
            settings.save(cfg);

            System.out.println("[RealisticX] " + r.message);
            if (!loader.isModLoaded("iris")) {
                System.out.println("[RealisticX] WARNING: Iris is not installed. Install Iris + Sodium "
                        + "for your Minecraft version, otherwise the shader pack will not load.");
            }
        } catch (Throwable t) {
            // never crash the game because of a convenience mod
            System.err.println("[RealisticX] setup failed: " + t);
            t.printStackTrace();
        }
    }
}
