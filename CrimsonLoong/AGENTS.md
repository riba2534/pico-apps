# 赤龍 · Crimson Loong (PICO Space Pro Full-Immersion 3D Experience)

- **Package**: `com.riba2534.crimsonloong`
- **Target Device**: PICO Space Pro (`StageStyle.Full`, PICO Spatial SDK 6.3.4, 4160×2176 @ 90Hz)
- **Origin**: Ultra-HD spatial VR re-creation of [`https://chetaslua.github.io/crimson-loong/`](https://chetaslua.github.io/crimson-loong/), expanded into a true 1:1 colossal-scale eastern fantasy world.

## Architecture

1. **Offline Ultra-HD Asset Baker (`tools/bake_server.py`, `tools/baker_inject.js`)**
   - Captures 1:1 sculpted SDF dragon heads/jaws/legs/antlers/fangs/frills, 1:1 Chinese temple halls & three-bay 「赤龍」 waterfall sluice gate, Zhangjiajie karst spires & cliffs, autumn crimson/gold maples & Huangshan pines, 2K volumetric cloud dusk/storm skies (`sky/sky_dusk.png`, `sky/sky_storm.png`), 2K PBR normal/albedo/metallic/roughness/emissive maps (via UV-space GPU shader baking + 10-pass edge dilation), exact 15Hz 90-second full-body animation tracks (`.canm`), and the bit-exact 90s synthesized stereo erhu/dizi/guzheng/taiko/dragon soundtrack (`audio/crimson_score.m4a`).
2. **Pure Kotlin Core (`core/`)** — JVM unit-testable with zero Android dependencies:
   - `Math3D.kt`: `Vec3`, normalized/finite-guarded `Quat` (with conjugate/angle wrapping), Catmull-Rom spline, envelope curves.
   - `FilmTimeline.kt`: Frozen 90s 80-BPM beat sheet, 8 story chapters (`StoryChapter.next()`), storm/dusk/lightning/flash/gust/haptic curves.
   - `DragonChoreography.kt`: Decodes `.canm` tracks & `dragon_rails.json`, interpolates at 90Hz with smooth orthonormal spine framing, additive `DragonInteractionOverlay` (roar charge/burst + bounded gaze), and synchronized `mouthPos` rotation.
   - `WorldSpaceMapper.kt`: Bidirectional Stage↔World rigid transforms (OpenXR `-Z` aim), stereo pan solver, and analytic `PanelRayGuard` Ray-OBB UI collision test.
   - `DragonControlInput.kt`: Lock-free `ControllerEdgeLatch` (captures rapid 120Hz button edges across 30–90 FPS render frames), radial deadzone + exponential feel curve (`^1.35`), right-stick dominant-axis anti-crosstalk, comfort `TurnMode.SNAP_30` (30° hysteresis/repeat) & `TurnMode.SMOOTH`, dual-layer UI-blocked trigger isolation, analog roar charge/burst, Schmitt thunder hysteresis, and 400ms disconnect timeout zeroing.
   - `VrCameraRig.kt`: 5 horizon-level comfort viewpoints (`山谷全景`, `近观龙首`, `云巅观战`, `临水仰望`, `导演巡航`), real-time HMD gaze-aligned 6DoF flight with acceleration/braking damping, live HMD eye-pivot turning, emerald lake floor (`>= 2.2m`) / cloud ceiling (`<= 175m`) / soft valley wind-wall (`R <= 165m`) / `rockMain` anti-clipping, closeup vertical-dive singularity guard, and seamless `DUEL_ARENA` focus continuity.
   - `DragonMiracles.kt`: `RoarMiracleState`, `LightningMiracleState` (dusk heavenly thunder / dual-dragon frost-fire resonance), and `DragonPearlState` (6DoF dual-scale palm-to-sky Crimson Dragon Pearl + neck-safe `±26° yaw / ±18° pitch` Red Dragon gaze tracking).
   - `CinemaHapticsEngine.kt`: Dual-channel 90s story-synced & miracle-prioritized haptics synthesizer enforcing SDK 6.3.4 bounds (`level 0..255`, `freq 40..500Hz`, `ms 0..1000`) and `>= 70ms` per-channel IPC throttle.
   - `ProceduralWonderTextures.kt`: Pure-Kotlin generator for 17 cinema VFX & landscape textures (supernova core, 8-point starburst, fire-vs-frost plasma vortex, seamless scrolling & billowing fire/frost plumes, molten/glacial dragon throat furnaces, Chinese ink-wash cloud ribbons, warm lantern halos, waterfall plunge ripple rings, scrolling waterfall foam ropes, shimmering emerald lake caustics, sandstone-harmonized cliff moss/autumn-leaf patina, botanical hanging cliff vines, and storm rain streaks) with straight-alpha premultiplied-alpha safety.
   - `TerrainMeshRefiner.kt`: Pure-Kotlin `.cmesh`/`.cinst` refiner that seals missing-triangle holes across combined `rock_cliff` + `rock_moss` topology (fixing the 7 left-cliff sky pinholes without double-covering moss patches), fixes inverted windings, harmonizes moss strata UVs, strips invalid `y=-900 / scale=0` pine sentinels, and analyzes `arch_cloth` top-anchored banner flutter weights across 154 pieces.
   - `AmbientWonderChoreography.kt`: Zero-GC deterministic kinematics for 18 soaring oriental White Cranes (`丹顶鹤`, dusk-active / storm-retreating), 160 camera-wrapped 3D slanted storm rain streaks (storm-gated & lightning-lit), 32 near-field tumbling maple leaves, 48 floating golden motes/embers, 48 dual-dragon ambient aura sparks, and multi-branch forked lightning (10-seg trunk + 4 jagged branches + 2 clash side-arcs).
3. **Spatial SDK PBR Rendering Engine (`render/`)**:
   - `BinaryMeshLoader.kt` & `PbrMaterialFactory.kt`: 2K PBR scale normal maps, straight-alpha procedural texture uploader (`isPremultiplied=false`), dynamic UV-scrollable sleeves, batched quad pools, crane flock mesh, wind-cloth mesh, lantern halo batch, `REPEAT` samplers, specular AA.
   - `DynamicDragonRenderer.kt`: Zero-copy 2-slot `RawMesh(isDynamic=true)` body & dorsal crest skinning for 172m Crimson Loong & 150m White Loong, recessed molten/glacial gradient throat furnace (`R=0.35*2.75`, 0.00m lower-jaw protrusion), living scale/mane/jaw/frill emissive breathing & charge surge, traveling dorsal-neck `ADD` charging energy ribbon (idle-disabled), and decoupled body-skin vs. head/gaze/whisker dirty checks so paused interaction stays 90Hz zero-overhead.
   - `WorldSceneBuilder.kt`: Non-blocking async scene assembly with sealed cliff holes, sandstone-harmonized moss ledges, fuller sentinel-filtered pines & 32 hanging cliff vine curtains, dynamic wind-fluttering `arch_cloth` banners, 105-lantern + 6-window batched golden glow halos (0 extra PointLights), dual-layer shimmering emerald lake, scrolling 3-layer parabolic waterfall + dual expanding plunge foam ripple rings, opaque/fade dual storm skies (preserving R5 sky-dome depth-write sorting), extra interactive lightning sky flash, and 2-directional cinema lighting rig.
   - `VfxSystem.kt`: 3-layer coaxial counter-rotating UV-scrolling volumetric fire/frost breath + muzzle flash + directional sparks, 2-entity dynamic multi-branch forked lightning with cyan-violet plasma sheath, 6-layer cinema supernova beam-clash core (pinpoint nucleus + radial glow + swirling fire-frost vortex + dual counter-rotating 8-point starbursts + 3D plasma rings + 360° clash sparks), 22-layer Chinese ink-wash mountain cloud ribbons, continuous waterfall plunge spray, 18 soaring white cranes, 160 camera-wrapped 3D storm rain streaks, near-field 360° maple leaves/golden motes, dual-dragon ambient aura sparks, viewer-oriented shockwave ring, ascending story Dragon Pearl, pre-allocated 6-entity interactive 6DoF Crimson Dragon Pearl (borrowing `pearlLight`, 0 extra PointLights), and `wallTime`-driven live VFX while paused.
4. **Audio, Controls & Spatial UI (`audio/ScoreAudio.kt`, `CrimsonController.kt`, `content/HomeStage.kt`, `platform/LaunchActivity.kt`)**:
   - Background-prepared 90s stereo `MediaPlayer` (600ms rate-limited `SEEK_CLOSEST` drift sync, zero per-frame Binder IPC) + 6-stream stereo-panned `SoundPool` (`roar_red`, `roar_white`, `gong_chime`, plus startup-synthesized procedural thunderclap WAV) with zero AFD leaks.
   - Full Stage Back interception (`LaunchActivity` `OnBackInvokedCallback` + Compose `BackHandler` in Stage & AttachmentPanels), `LocalSpatialContainerRecenterManager`, and `LocalSpatialContainerStateOwner` focus guard.
   - Thread-safe `ConcurrentLinkedQueue` UI→ECS action dispatch, dual-layer UI trigger guard (`PanelRayGuard` + `PointerEventPass.Initial` hover tracking + 260ms click grace), and structured diagnostics (`CrimsonInput` + `CrimsonMetrics`).
   - Dark-lacquer & burnished-gold lower-third console (`1660×720`) with L/R controller & pearl LEDs, `引雷` button, `转向:分段30°/平滑` toggle, `震动:开/关` toggle, isolated `ClockReadout`/`FpsBadge`, and concise dual-controller key guide.

## Dual-Controller Key Map & Miracles

| Control | Left Controller | Right Controller |
| :--- | :--- | :--- |
| **Thumbstick X/Y** | 6DoF horizontal wind flight along live HMD gaze | X: Comfort turn (default **Snap 30°** / toggleable **Smooth**)<br>Y: Smooth altitude ascent/descent (axis-locked anti-crosstalk) |
| **Grip** | **Wind Boost**: smooth flight acceleration up to `2.35x` + airflow rumble | **Crimson Dragon Pearl**: summon & guide luminous 6DoF pearl (palm ↔ 18m sky reach); Red Dragon tracks pearl with subtle gaze & stardust ripples |
| **Trigger** | **Heavenly Thunder / Frost-Fire Resonance**: sky bolt in dusk, dual-dragon clash glow in storm (UI-ray isolated) | **Crimson Roar & Flame Breath**: quick pull for instant roar, hold to charge furnace & burst with shockwave ring; combine with held Pearl for **珠焰共鸣** (UI-ray isolated) |
| **Primary Button** | **X**: Cycle next story chapter (8 iconic scenes + gong chime) | **A**: Play / Pause 90s epic film (flight & dragon miracles stay live while paused) |
| **Secondary Button** | **Y**: Show / Hide dark-lacquer spatial console (Back intercepted) | **B**: Cycle 5 VR comfort viewpoints (Back intercepted) |
| **Stick Click (L3/R3)** | Recenter view & anchor | Recenter view & anchor |

## Build & Verification Commands

```sh
# JVM unit tests (with portable JDK 21)
JAVA_HOME="$HOME/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home" ./gradlew :app:testDebugUnitTest

# Android Lint check (expect 0 errors)
JAVA_HOME="$HOME/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home" ./gradlew :app:lintDebug

# Debug APK build
JAVA_HOME="$HOME/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home" ./gradlew :app:assembleDebug
```

## Real-Device Verification Checklist (Once PICO Space Pro Is Plugged In)

Always replace `<DEVICE_SERIAL>` with your connected headset ID from `pico-cli device list`:

```sh
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device <DEVICE_SERIAL>
pico-cli app launch com.riba2534.crimsonloong --device <DEVICE_SERIAL>
```

1. **Startup & Diagnostics**: Verify `adb logcat -s CrimsonMetrics CrimsonInput` logs `First 3D frame rendered!`, `support=SUPPORTED`, `L=true R=true`, and steady 45+ FPS with 0 crashes / 0 overload alerts.
2. **UI Ray Isolation**: Point Right/Left controller ray at the lower-third console and click `暂停`, `静音`, `转向：分段30°`, `震动：开`, `机位`, `章节` — verify buttons respond cleanly with **zero accidental roar/thunder misfire**.
3. **Comfort Flight & Turning**: Turn your head 90° and push Left Stick forward — confirm flight follows your real gaze; hold Left Grip for wind boost; test Right Stick X for crisp 30° Snap Turns (plus toggle to Smooth) and Right Stick Y for altitude without turn crosstalk; push down to lake surface (`Y=2.2m`) then up — confirm instant lift with zero sink-hole.
4. **Three Dragon Miracles**:
   - Right Trigger (aimed away from console): quick pull fires crisp roar + flame plume + strong low-freq rumble; hold 0.8s charges throat embers and unleashes super-roar + shockwave ring.
   - Left Trigger: summons jagged sky thunder (dusk) or dual-dragon frost-fire resonance (jump to `双龙对峙`/`冰火对波`) with crisp left crack + rolled thunder SFX & haptics.
   - Right Grip: summons luminous Crimson Dragon Pearl in palm, thrust arm forward to cast it out toward Crimson Loong, verify Red Dragon subtly turns head to watch pearl with stardust ripples; pull Right Trigger while holding pearl for 「珠焰共鸣」.
5. **Blind-Op Keys & Back Safety**: Verify `A` (Play/Pause — test flying/pearl/roar while paused), `B` (5 viewpoints, never exits app), `X` (8 chapters + gong), `Y` (hide/show console, never exits app), `L3`/`R3` (recenter), and console `● L` / `● R` / `R·珠` status LEDs.
6. **Cinema Haptics & Hot Reconnect**: Watch `烈焰长啸 (24s)` and `冰火对波 (63–69s)` to confirm split Left-frost/Right-flame tug-of-war + 3-stage supernova haptics; toggle `震动：关` to verify full silence; set a controller aside until sleep and wake it to confirm zero stick drift and automatic reconnect.
7. **Ultra-Immersion Visual Wonder Sightseeing (12-09 Upgrade)**:
   - **Dusk Valley (`盘柱苏醒 4s`, `山谷全景` & `临水仰望`)**: Confirm zero dark-green sawtooth triangles on the right mountain cliff & left pavilion rock pedestal, zero white sky pinholes on the left canyon wall, lush hanging cliff vines, 22 layered ink-wash cloud ribbons weaving around the Zhangjiajie karst spires, 18 soaring white cranes circling overhead, scrolling parabolic waterfall + expanding plunge foam ripples + mist spray, shimmering dual-layer emerald lake caustics, warm golden lantern/window glow halos (with sharp readable 「赤龍」 plaque), wind-fluttering golden banners, and 360° near-field tumbling crimson maple leaves & golden dusk motes.
   - **Dragon Fire Roar (`烈焰长啸 24.4s`, `近观龙首`)**: Confirm 0.00m lower-jaw throat protrusion, deep crimson-orange-white molten throat furnace, traveling dorsal-neck charging energy flow, 3-layer counter-rotating volumetric billowing flame breath (no hard straight cone edge), blinding muzzle flash, directional embers, and warm ambient dragon embers.
   - **Storm & Dual-Dragon Beam Duel (`双龙对峙 39.4s` & `冰火对波 64.5s`, `云巅观战`)**: Confirm 3D slanted storm rain streaking past your eyes (brightening on lightning flashes, blown away on BLAST), cranes retreated, 6-layer supernova beam-clash core (tight pinpoint core + spinning fire-frost plasma vortex + counter-rotating 8-point starbursts + 3D plasma rings + 360° clash burst sparks), and multi-branch forked lightning with electric cyan-violet plasma glow sheath + clash side-arcs.
