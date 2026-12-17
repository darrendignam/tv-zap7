plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseKeystore = providers.environmentVariable("TV7_KEYSTORE")

android {
    namespace = "home.tv.tv7"
    compileSdk = 34

    defaultConfig {
        applicationId = "home.tv.tv7"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (releaseKeystore.isPresent) {
            create("release") {
                val password = providers.environmentVariable("TV7_KEYSTORE_PASSWORD").get()
                storeFile = file(releaseKeystore.get())
                storePassword = password
                keyAlias = providers.environmentVariable("TV7_KEY_ALIAS").get()
                // A PKCS12 keystore, the keytool default, has one password for store and key.
                keyPassword = providers.environmentVariable("TV7_KEY_PASSWORD").getOrElse(password)
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without TV7_KEYSTORE the build machine's debug key signs it, which is fine for sideloading.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
    // android.jar's org.json is a stub in JVM tests.
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
