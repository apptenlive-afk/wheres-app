import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("com.google.gms.google-services")
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

android {
    namespace = "com.plestar.wheresapp"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.plestar.wheresapp"
        minSdk = 29
        targetSdk = 36
        versionCode = 57
        versionName = "1.39"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val googleApiKey = localProperties.getProperty("GOOGLE_API_KEY") ?: ""
        val adUnitId = localProperties.getProperty("AD_UNIT_ID") ?: ""
        val admobAppId = localProperties.getProperty("ADMOB_APP_ID") ?: ""
        val firebaseUtilsUrl = localProperties.getProperty("FIREBASE_URL") ?: ""

        buildConfigField("String", "AD_UNIT_ID", "\"$adUnitId\"")
        buildConfigField("String", "FIREBASE_URL", "\"$firebaseUtilsUrl\"")
        buildConfigField("String", "GOOGLE_API_KEY", "\"$googleApiKey\"")

        manifestPlaceholders["GOOGLE_API_KEY"] = googleApiKey
        manifestPlaceholders["ADMOB_APP_ID"] = admobAppId
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Fix: Upload native debug symbols to Play Console
            ndk {
                debugSymbolLevel = "full"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}
configurations.all {
    resolutionStrategy {
        force("androidx.core:core-ktx:1.15.0")
        force("androidx.core:core:1.15.0")
    }
}
dependencies {
    implementation(project(":common"))
    implementation("com.google.firebase:firebase-appcheck-debug:19.0.2")
    implementation("com.googlecode.libphonenumber:libphonenumber:9.0.31")
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("com.google.android.play:app-update-ktx:2.1.0")
    implementation("androidx.lifecycle:lifecycle-process:2.10.0")
    implementation("com.google.android.gms:play-services-ads:25.3.0")
    implementation("com.android.billingclient:billing-ktx:9.0.0")
    implementation("com.android.billingclient:billing:9.0.0")
    implementation("androidx.room:room-runtime:2.8.4")
    annotationProcessor ("androidx.room:room-compiler:2.8.4")
    implementation("com.github.bumptech.glide:glide:5.0.7")
    implementation("com.google.firebase:firebase-analytics:23.2.0")
    implementation("com.google.firebase:firebase-appcheck-playintegrity:19.0.2")
    implementation(platform("com.google.firebase:firebase-bom:34.13.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-storage")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.android.gms:play-services-maps:20.0.0")
    implementation("com.google.maps.android:android-maps-utils:4.4.0")
    implementation("com.google.android.libraries.places:places:5.2.0")
    implementation("com.github.yalantis:ucrop:2.2.10")
    implementation(libs.play.services.wearable)
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.navigation.fragment)
    implementation(libs.navigation.ui)
    implementation(libs.activity)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}