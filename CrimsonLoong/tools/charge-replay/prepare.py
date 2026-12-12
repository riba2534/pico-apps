#!/usr/bin/env -S uv run python3
"""Make a separate Debug-only workspace. The normal project and both of its variants stay untouched."""
from pathlib import Path
import shutil
import sys

TOOLS = Path(__file__).resolve().parent
BASE = TOOLS.parents[1]
PACKAGE = Path("com/riba2534/crimsonloong")


def replace(path, old, new, expected=1):
    source = path.read_text()
    if source.count(old) != expected:
        raise ValueError(f"{path.name}: unexpected source for {old!r}")
    path.write_text(source.replace(old, new))


def instrument(scene):
    activity = scene / "platform/LaunchActivity.kt"
    replace(activity, "        super.onCreate(savedInstanceState)", """        if (savedInstanceState == null) {
            com.riba2534.crimsonloong.ChargeReplay.arm(intent?.getStringExtra("crimson.chargeReplay"))
        }
        super.onCreate(savedInstanceState)""")
    driver = scene / "CrimsonController.kt"
    replace(driver, "        filmTimeSec = ch.startTimeSec", """        ChargeReplay.onChapter(ch == StoryChapter.FACEOFF && !trial.active)
        filmTimeSec = ch.startTimeSec""")
    replace(driver, "            suspended = false", """            if (ChargeReplay.current != null) ChargeReplay.cancel()
            suspended = false""")
    replace(driver, "        world?.close()", """        ChargeReplay.cancel()
        world?.close()""")
    replace(driver, "        skipAdvance = false", """        val run = ChargeReplay.current
        if (run != null) {
            val clean = activeForInput && playing && playbackSpeed == 1f && panelVisible && !trial.active &&
                cameraRig.viewpoint == VrViewpoint.VALLEY_PANORAMA && !uiRoar && !uiThunder &&
                ChargeReplay.idle(inputFrame)
            if (run.step(filmTimeSec, nowNs, clean)) {
                filmTimeSec = ChargeReplay.START
                resetEffects()
                audio?.seekTo(filmTimeSec)
            }
            if (run.finished) ChargeReplay.cancel()
        }
        skipAdvance = false""")
    # Keep real clocks for controller input, the film, haptics and the main panel.
    replace(driver, "        redOverlay.wallTimeSec = wallTimeSec", """        val effectTime = if (run?.active == true) filmTimeSec else wallTimeSec
        redOverlay.wallTimeSec = effectTime""")
    replace(driver, "whiteOverlay.wallTimeSec = wallTimeSec", "whiteOverlay.wallTimeSec = effectTime")
    replace(driver, "wallTime = wallTimeSec", "wallTime = effectTime", 4)
    replace(driver, "        // 7) Sync 90s", """        run?.finishFrame(stageTf, liveHmdPose)
        // 7) Sync 90s""")

    vfx = scene / "render/VfxSystem.kt"
    dragon = scene / "render/DynamicDragonRenderer.kt"
    for path in (vfx, dragon):
        package = "package com.riba2534.crimsonloong.render"
        replace(path, package, package + "\n\nimport com.riba2534.crimsonloong.ChargeReplay")
    # Do not hide the light by altering its charge, TRS, radius or intensity.
    # The first frame following a cancellation must restore visibility even at constant intensity.
    replace(vfx, "    private var lastFireLightInt = -1f", """    private var wasProbing = false
    private var lastFireLightInt = -1f""")
    for stem in ("Fire", "Frost"):
        original = "if ((last" + stem + "LightInt > 0f) != (intensity > 0f))"
        replace(vfx, original, "if (ChargeReplay.current?.active != true && " + original[4:])
    replace(vfx, "        setFrostLight(frostLux)", """        setFrostLight(frostLux)
        val run = ChargeReplay.current
        if (run?.active == true || wasProbing) {
            wasProbing = run?.active == true
            observeLight(run, ChargeReplay.FIRE, fireLightEntity, lastFireLightInt > 0f)
            observeLight(run, ChargeReplay.FROST, frostLightEntity, lastFrostLightInt > 0f)
        }""")
    replace(vfx, "    private fun setFireLight(intensity: Float) {", """    private fun observeLight(run: ChargeReplay?, bit: Int, entity: Entity, requested: Boolean) {
        val draw = requested && ((run?.suppressed ?: 0) and bit == 0)
        if (entity.selfEnabled != draw) entity.enabled = draw
        run?.record(bit, requested, entity.selfEnabled)
    }

    private fun setFireLight(intensity: Float) {""")
    # Keep vertex uploads, colour writes, emitters, timers and the visible mane intact.
    replace(dragon, "        if (chargeSpineEntity.selfEnabled != show) chargeSpineEntity.enabled = show",
            """        val bit = if (isRed) ChargeReplay.RED else ChargeReplay.WHITE
        val run = ChargeReplay.current
        val draw = show && ((run?.suppressed ?: 0) and bit == 0)
        if (chargeSpineEntity.selfEnabled != draw) chargeSpineEntity.enabled = draw
        run?.record(bit, show, chargeSpineEntity.selfEnabled)""")


def prepare(dest):
    if dest.exists() or dest.is_relative_to(BASE):
        raise ValueError("use a new, isolated destination outside CrimsonLoong")
    dest.mkdir(mode=0o700)
    for f in ("gradlew", "settings.gradle.kts", "build.gradle.kts", "gradle.properties"):
        shutil.copy2(BASE / f, dest / f)
    shutil.copytree(BASE / "gradle", dest / "gradle")
    app = dest / "app"
    shutil.copytree(BASE / "app/src", app / "src")
    for f in ("build.gradle.kts", "proguard-rules.pro"):
        shutil.copy2(BASE / "app" / f, app / f)
    for source_set, filename in (("debug", "ChargeReplay.kt"), ("testDebug", "ChargeReplayTest.kt")):
        target = app / "src" / source_set / "java" / PACKAGE
        target.mkdir(parents=True, exist_ok=True)
        shutil.copy2(TOOLS / filename, target / filename)
    instrument(app / "src/main/java" / PACKAGE)
    # Never assemble a Release from the instrumented copy.
    with (app / "build.gradle.kts").open("a") as script:
        script.write('\nandroidComponents { beforeVariants(selector().withBuildType("release")) { it.enable = false } }\n')
    print(dest)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("prepare.py <new-directory>")
    prepare(Path(sys.argv[1]).resolve())
