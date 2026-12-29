pluginManagement { repositories { maven("https://dl.google.com/dl/android/maven2/"); maven("https://repo1.maven.org/maven2/"); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { maven("https://dl.google.com/dl/android/maven2/"); maven("https://repo1.maven.org/maven2/") } }
rootProject.name = "sintonia-tv"
include(":app")
