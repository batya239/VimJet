plugins {
    id("org.jetbrains.kotlin.jvm") apply false
}

allprojects {
    group = "org.vimjet"
    version = providers.gradleProperty("version").get()
}
