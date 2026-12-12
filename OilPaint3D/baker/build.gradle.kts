// Build the same deterministic geometry as the app, on the host JVM.
plugins { java }
apply(plugin = "org.jetbrains.kotlin.jvm")

configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
    sourceSets.getByName("main").kotlin.apply {
        srcDir("../app/src/main/java/com/riba2534/oilpaint3d")
        include("oil/**", "interaction/**", "scene/*Builder.kt", "render/BrushAtlas.kt",
            "render/StrokeMeshBuilder.kt", "render/GroundPaint.kt", "render/PaintArchive.kt",
            "Bake.kt")
        // The host baker only needs the simulation, not Android input diagnostics.
        exclude("interaction/InteractionCoordinator.kt", "interaction/DiagnosticTelemetry.kt")
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0")
}

val destination = layout.buildDirectory.dir("generated/assets")
tasks.register<JavaExec>("bake") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("BakeKt")
    maxHeapSize = "1600m"
    jvmArgs("-XX:ActiveProcessorCount=2", "-Djava.awt.headless=true")
    args(destination.get().asFile.absolutePath)
    outputs.dir(destination)
}
