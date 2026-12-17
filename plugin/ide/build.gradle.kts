import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.aware.SplitModeAware

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
}

kotlin {
    jvmToolchain(21)
}

// Main module of the plugin (plugin model v2): only META-INF/plugin.xml. The code is in the content
// modules :engine (vimjet.engine) and :frontend (vimjet.frontend), packaged into lib/modules/.
dependencies {
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        intellijIdea("2026.2.5")
        testFramework(TestFrameworkType.Platform)

        pluginModule(implementation(project(":engine")))
        pluginModule(implementation(project(":frontend")))
    }
}

intellijPlatform {
    // Kotlin-only plugin: no forms or @NotNull instrumentation needed.
    instrumentCode = false

    // ./gradlew :ide:runIde -PsplitMode=true
    // Remote Development on one machine: backend and frontend (JetBrains Client) run as separate processes
    // and VimJet is installed in the frontend only, which is where its vimjet.frontend module belongs.
    if (providers.gradleProperty("splitMode").orNull == "true") {
        splitMode = true
        pluginInstallationTarget = SplitModeAware.PluginInstallationTarget.FRONTEND
    }

    pluginConfiguration {
        id = "org.vimjet"
        name = "VimJet"
        version = project.version.toString()
        ideaVersion {
            sinceBuild = "262"
        }
    }
    // ./gradlew :ide:publishPlugin with the Marketplace token in the environment variable PUBLISH_TOKEN.
    // Only for updates: the first version of a plugin has to be uploaded by hand on plugins.jetbrains.com.
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
    pluginVerification {
        ides {
            // verify against the build target only; recommended() would download several more IDEs
            create("IU", "2026.2.5")
        }
    }
}

// Optional for split mode: -PsplitModeOpen="<project dir> <file>" opens that project and file on start
// (plain --args is not supported in split mode) and trusts the project so that no dialog blocks the editor.
providers.gradleProperty("splitModeOpen").orNull?.let { paths ->
    tasks.named<org.jetbrains.intellij.platform.gradle.tasks.RunIdeTask>("runIde") {
        argumentProviders.add(CommandLineArgumentProvider { paths.split(' ').filter { it.isNotBlank() } })
        jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Didea.trust.all.projects=true") })
    }
}

tasks.named<Zip>("buildPlugin") {
    archiveBaseName.set("VimJet")
}

tasks.test {
    // the light fixture needs a writable sandbox; the default from the plugin is fine
    systemProperty("idea.force.use.core.classloader", "true")
}
