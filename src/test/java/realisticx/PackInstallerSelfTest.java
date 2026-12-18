package dev.realisticx;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Properties;

/** Plain main()-style test (no JUnit needed):  java -cp build/classes PackInstallerSelfTest */
public class PackInstallerSelfTest {
    static void check(boolean c, String m) { if (!c) throw new AssertionError(m); System.out.println("PASS " + m); }

    public static void main(String[] a) throws Exception {
        Path dir = Files.createTempDirectory("rx");
        Files.createDirectories(dir.resolve("config"));
        // existing iris config with unrelated key + existing option file with a user tweak
        Files.writeString(dir.resolve("config/iris.properties"), "disableUpdateMessage=true\nenableShaders=false\n");
        Files.createDirectories(dir.resolve("shaderpacks"));
        Files.writeString(dir.resolve("shaderpacks/Bliss.zip.txt"), "USER_ONLY=1\nPOM=false\n");

        byte[] pack = "fakezip".getBytes(StandardCharsets.UTF_8);
        String preset = "POM=true\nshadowMapResolution=8192\nTONEMAP=ToneMap_AgX_minimal\n";
        PackInstaller.Settings s = new PackInstaller.Settings();

        PackInstaller.Result r = PackInstaller.install(dir, s, "Bliss.zip",
                new ByteArrayInputStream(pack), new ByteArrayInputStream(preset.getBytes(StandardCharsets.UTF_8)));
        check(r.packCopied && Files.exists(dir.resolve("shaderpacks/Bliss.zip")), "pack copied");
        Properties opt = PackInstaller.readProps(dir.resolve("shaderpacks/Bliss.zip.txt"));
        check("true".equals(opt.getProperty("POM")), "preset overrides POM");
        check("1".equals(opt.getProperty("USER_ONLY")), "unrelated user option preserved");
        Properties ip = PackInstaller.readProps(dir.resolve("config/iris.properties"));
        check("true".equals(ip.getProperty("enableShaders")) && "Bliss.zip".equals(ip.getProperty("shaderPack")), "iris enabled + pack selected");
        check("true".equals(ip.getProperty("disableUpdateMessage")), "iris unrelated key preserved");

        // second launch: preset flag off -> user tweak must survive, pack not re-copied
        s.applyPresetOnNextLaunch = false;
        Files.writeString(dir.resolve("shaderpacks/Bliss.zip.txt"), "POM=false\n");
        PackInstaller.Result r2 = PackInstaller.install(dir, s, "Bliss.zip",
                new ByteArrayInputStream(pack), new ByteArrayInputStream(preset.getBytes(StandardCharsets.UTF_8)));
        check(!r2.packCopied && !r2.presetApplied && !r2.irisConfigUpdated, "idempotent second launch");
        check("false".equals(PackInstaller.readProps(dir.resolve("shaderpacks/Bliss.zip.txt")).getProperty("POM")), "user tweak survives");

        // no embedded pack -> graceful
        PackInstaller.Result r3 = PackInstaller.install(dir, s, "Bliss.zip", null, null);
        check(!r3.packCopied && r3.message.contains("No shader pack"), "missing embedded pack handled");

        // settings roundtrip
        Path cfg = dir.resolve("config/realisticx.properties");
        PackInstaller.Settings s2 = new PackInstaller.Settings(); s2.preset = "extreme"; s2.save(cfg);
        check(PackInstaller.Settings.load(cfg).preset.equals("extreme"), "settings roundtrip");
        System.out.println("ALL TESTS PASSED");
    }
}
