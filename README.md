# RealisticX

One jar, drop it in `mods/`, get Bliss "EVERYTHING EXTREME" realism (PBR, POM, SSR, volumetric clouds/fog, ...).

## How it really works (read this once)
Minecraft cannot do shadow maps, SSR, volumetric clouds or POM by itself - that needs a *shader pipeline*.
Writing a second one from scratch inside a mod would take years (Bliss is ~300 GLSL files), so RealisticX does the smart thing:

1. **Embeds the Bliss pack inside the mod jar** (built locally from your own zip).
2. On every launch, **before Minecraft starts**, it copies the pack into `shaderpacks/`, writes the **Extreme preset** into
   Bliss's option file and tells **Iris** to enable it.
3. You install **Iris + Sodium** (once) - RealisticX does the rest. No manual shader menu.

It touches **no Minecraft classes**, so the same jar works across Minecraft versions as long as Fabric Loader + Iris + Sodium support that version.

## Build (local, personal use)
```bash
# 1. put your Bliss zip into bliss-input/   (any name, must end in .zip)
cp ~/Downloads/Bliss_v2_1_2__Chocapic13_Shaders_edit_.zip bliss-input/

# 2. one-time: create the Gradle wrapper (needs Gradle installed), then build
gradle wrapper
./gradlew build            # jar -> build/libs/realisticx-0.1.0.jar
```
Requires JDK 17+ (JDK 21/25 is fine).

### GitHub
`git init && git add . && git commit -m "init" && git push`. The Actions workflow builds the jar on every push.
**The CI jar does NOT contain Bliss** (the zip is git-ignored on purpose, see License). Use CI to check the code compiles; build the
real jar on your PC.

## Install in game
`mods/` needs: **Fabric Loader + Fabric API + Sodium + Iris + realisticx jar**. Launch. Done.
Config: `config/realisticx.properties` (`applyPresetOnNextLaunch=true` re-applies the preset).

## POM / PBR textures (important!)
Vanilla textures have **no height/normal/specular maps**, so POM and PBR specular do nothing without them. Two options:
- Install a real **labPBR** resource pack (best quality), or
- generate approximate ones from vanilla textures:
```bash
python3 tools/make_pbr.py <extracted .../assets/minecraft/textures/block> out_pack --pack-format <N>
```
then zip `out_pack/` and enable it as a resource pack. (Needs `pip install pillow numpy`.)

## Extreme preset notes
- `shadowMapResolution=8192` + shadows 384 blocks + 200 POM steps + DOF ultra = **needs a very strong GPU** (RTX 4080+ class). If FPS is bad, edit
  `config/realisticx.properties` -> `preset=high` (add your own `src/main/resources/realisticx/presets/high.properties`) or just lower values in Iris's shader menu.
- Values were snapped to what Bliss v2.1.2 allows (e.g. POM depth 0.35 -> 0.50, POM distance 32 -> 30, bloom 0.8 -> 0.75).
- Sheet items with no matching option in this Bliss version: *Rain Fog toggle, Border Fog, Fog resolution, Screenshot-only mode, Seasons (left optional/off), "Clouds as fog"*.
- Validate a preset against any Bliss zip: `python3 tools/validate_preset.py <bliss.zip> src/main/resources/realisticx/presets/extreme.properties`

## License
Mod code: MIT (`LICENSE.txt`). Bliss is a Chocapic13 Shaders edit with its own license: do **not** publish a jar that contains it unless you follow
those rules (credit, same-rules text, title scheme, no monetization links). When in doubt, ask X0nk / Chocapic13.

## Status
v0.1 - untested in a real game yet (see "Known risks").
**Known risks:** Iris option-file name/format (`shaderpacks/Bliss.zip.txt`) and `config/iris.properties` keys were taken from Iris docs/memory, not run against your Iris version;
Vulkan builds of Minecraft are not supported by Iris.
