// Content module "vimjet.frontend" (plugin model v2): the editor integration.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform.module")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // The engine is its own content module (vimjet.engine); :ide packages it.
    compileOnly(project(":engine"))

    intellijPlatform {
        intellijIdea("2026.2.5")
    }
}

intellijPlatform {
    // Kotlin-only module: no forms or @NotNull instrumentation needed.
    instrumentCode = false
}

// The IDE looks a content module up as lib/modules/<module name>.jar.
tasks.jar {
    archiveBaseName.set("vimjet.frontend")
    archiveVersion.set("")
}
