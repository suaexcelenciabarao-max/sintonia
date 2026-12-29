plugins {
    kotlin("jvm") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
    id("org.jetbrains.compose") version "1.8.2"
    id("com.google.devtools.ksp") version "2.1.21-2.0.1"
}
sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("da-tv"))
kotlin { jvmToolchain(17); compilerOptions { freeCompilerArgs.addAll("-Xskip-metadata-version-check"); suppressWarnings.set(true) } }
dependencies {
    implementation(compose.desktop.windows_x64)
    implementation(compose.foundation); implementation(compose.material3); implementation(compose.materialIconsExtended)
    implementation("androidx.room:room-runtime:2.7.1"); ksp("androidx.room:room-compiler:2.7.1")
    implementation("androidx.sqlite:sqlite-bundled:2.5.1")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0"); implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("io.coil-kt.coil3:coil-compose:3.2.0"); implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0"); implementation("com.google.zxing:core:3.5.3")
    implementation("net.java.dev.jna:jna:5.17.0"); implementation("net.java.dev.jna:jna-platform:5.17.0")
    implementation("org.json:json:20250517"); implementation("net.sf.kxml:kxml2:2.3.0"); implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
}
tasks.register<Sync>("libs") { from(configurations.runtimeClasspath); from(tasks.jar); into(layout.buildDirectory.dir("libs-prontas")) }
