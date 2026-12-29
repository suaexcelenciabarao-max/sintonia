import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("io.github.takahirom.roborazzi")
}

val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}



/** Onde o app procura versões novas; opcional: atualizacao.properties com url=https://.../versao.json. Com -PupdateUrl e -PvCode dá para montar um teste. */
val update = Properties().apply { rootProject.file("atualizacao.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "tv.sintonia.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "tv.sintonia.app"
        minSdk = 23
        targetSdk = 35
        versionCode = (findProperty("vCode") as String?)?.toInt() ?: 39
        versionName = (findProperty("vName") as String?) ?: "1.0 beta 9"
        buildConfigField("String", "UPDATE_URL", "\"\"")
    }
    // Dois aplicativos do mesmo código: o da TV, igual ao de sempre, e o do celular, que é instalado à parte.
    flavorDimensions += "tela"
    productFlavors {
        create("tv") { dimension = "tela"; versionCode = (findProperty("vCode") as String?)?.toInt() ?: 26; versionName = (findProperty("vName") as String?) ?: "1.0 beta"; buildConfigField("boolean", "PHONE", "false") }
        create("celular") {
            dimension = "tela"; applicationIdSuffix = ".celular"; buildConfigField("boolean", "PHONE", "true")
            // O endereço é só do celular: o da TV traria o aplicativo errado.
            buildConfigField("String", "UPDATE_URL", "\"${(findProperty("updateUrl") as String?) ?: update.getProperty("url", "").trim()}\"")
        }
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { it.maxHeapSize = "2g"; it.maxParallelForks = 4; it.jvmArgs("--add-opens=java.base/java.net=ALL-UNNAMED"); it.systemProperty("robolectric.graphicsMode", "NATIVE") }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-transformer:1.8.0")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")

    testImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
