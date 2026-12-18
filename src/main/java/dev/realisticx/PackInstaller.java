package dev.realisticx;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Pure-Java logic (no Fabric / Minecraft classes) so it can be unit-tested anywhere.
 *
 * What it does, once per launch, BEFORE Minecraft/Iris start:
 *  1. copies the embedded shader pack into  <gameDir>/shaderpacks/<packFile>  (only if changed)
 *  2. merges the preset into              <gameDir>/shaderpacks/<packFile>.txt  (Iris option file)
 *  3. sets enableShaders=true + shaderPack=<packFile> in <gameDir>/config/iris.properties
 */
public final class PackInstaller {

    public static final class Settings {
        public boolean installPack = true;
        public boolean enableShaders = true;
        /** When true the preset is (re)applied once, then this flips to false so in-game tweaks survive. */
        public boolean applyPresetOnNextLaunch = true;
        public String preset = "extreme";

        public static Settings load(Path file) throws IOException {
            Settings s = new Settings();
            if (!Files.exists(file)) return s;
            Properties p = readProps(file);
            s.installPack = bool(p, "installPack", s.installPack);
            s.enableShaders = bool(p, "enableShaders", s.enableShaders);
            s.applyPresetOnNextLaunch = bool(p, "applyPresetOnNextLaunch", s.applyPresetOnNextLaunch);
            s.preset = p.getProperty("preset", s.preset).trim();
            return s;
        }

        public void save(Path file) throws IOException {
            Properties p = new Properties();
            p.setProperty("installPack", Boolean.toString(installPack));
            p.setProperty("enableShaders", Boolean.toString(enableShaders));
            p.setProperty("applyPresetOnNextLaunch", Boolean.toString(applyPresetOnNextLaunch));
            p.setProperty("preset", preset);
            writeProps(file, p, "RealisticX config. Set applyPresetOnNextLaunch=true to re-apply the preset.");
        }
    }

    public static final class Result {
        public boolean packCopied;
        public boolean presetApplied;
        public boolean irisConfigUpdated;
        public String message = "";
    }

    private PackInstaller() {}

    /**
     * @param packStream   embedded shader zip, or null if the jar was built without one
     * @param presetStream preset .properties (option=value), or null
     */
    public static Result install(Path gameDir, Settings settings, String packFile,
                                 InputStream packStream, InputStream presetStream) throws IOException {
        Result r = new Result();
        if (!settings.installPack) {
            r.message = "installPack=false, nothing to do";
            return r;
        }
        if (packStream == null) {
            r.message = "No shader pack embedded in this jar. Put the Bliss zip into bliss-input/ and rebuild.";
            return r;
        }

        Path packs = gameDir.resolve("shaderpacks");
        Path config = gameDir.resolve("config");
        Files.createDirectories(packs);
        Files.createDirectories(config);

        // 1) copy pack if missing or different
        byte[] packBytes = readAll(packStream);
        Path target = packs.resolve(packFile);
        if (!Files.exists(target) || !Arrays.equals(sha256(Files.readAllBytes(target)), sha256(packBytes))) {
            writeAtomic(target, packBytes);
            r.packCopied = true;
        }

        // 2) preset -> Iris option file
        if (settings.applyPresetOnNextLaunch && presetStream != null) {
            Properties preset = new Properties();
            try (Reader rd = new java.io.InputStreamReader(presetStream, StandardCharsets.UTF_8)) {
                preset.load(rd);
            }
            Path optionFile = packs.resolve(packFile + ".txt");
            Properties merged = Files.exists(optionFile) ? readProps(optionFile) : new Properties();
            for (String k : preset.stringPropertyNames()) {
                merged.setProperty(k, preset.getProperty(k).trim());
            }
            writeProps(optionFile, merged, null);
            r.presetApplied = true;
        }

        // 3) Iris config
        if (settings.enableShaders) {
            Path iris = config.resolve("iris.properties");
            Properties ip = Files.exists(iris) ? readProps(iris) : new Properties();
            boolean changed = !"true".equals(ip.getProperty("enableShaders"))
                    || !packFile.equals(ip.getProperty("shaderPack"));
            if (changed) {
                ip.setProperty("enableShaders", "true");
                ip.setProperty("shaderPack", packFile);
                writeProps(iris, ip, "This file stores configuration options for Iris (edited by RealisticX)");
                r.irisConfigUpdated = true;
            }
        }

        r.message = "pack copied=" + r.packCopied + ", preset applied=" + r.presetApplied
                + ", iris config updated=" + r.irisConfigUpdated;
        return r;
    }

    // ---------- helpers ----------

    static boolean bool(Properties p, String key, boolean def) {
        String v = p.getProperty(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    static Properties readProps(Path file) throws IOException {
        Properties p = new Properties();
        try (Reader rd = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(rd);
        }
        return p;
    }

    /** Sorted, deterministic output. Properties.store() adds a timestamp comment, so write by hand. */
    static void writeProps(Path file, Properties p, String comment) throws IOException {
        Map<String, String> sorted = new TreeMap<>();
        for (String k : p.stringPropertyNames()) sorted.put(k, p.getProperty(k));
        StringBuilder sb = new StringBuilder();
        if (comment != null) sb.append('#').append(comment).append('\n');
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            sb.append(escape(e.getKey(), true)).append('=').append(escape(e.getValue(), false)).append('\n');
        }
        writeAtomic(file, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String escape(String s, boolean key) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '=' || c == ':' || c == '#' || c == '!') sb.append('\\');
            if (c == ' ' && (key || i == 0)) sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }

    static void writeAtomic(Path target, byte[] data) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, data);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        try (InputStream i = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            i.transferTo(out);
            return out.toByteArray();
        }
    }

    static byte[] sha256(byte[] data) throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
