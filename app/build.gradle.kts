plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.universalconverter.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.universalconverter.app"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    // Free, open-source (Apache 2.0): PDF merge/split (vector), text extraction, JPEG-embedded PDFs
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Free, open-source (Apache 2.0): Tesseract OCR engine (language packs are downloaded on first use)
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.7.0")
    // Free on-device text recognition (Latin script) from Google ML Kit, bundled model, works offline
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Free on-device face detection (ID photo), translation, barcode scanning (all Google ML Kit)
    implementation("com.google.mlkit:face-detection:16.1.6")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // QR code generation (Apache-2.0)
    implementation("com.google.zxing:core:3.5.3")
    // Free on-device handwriting (finger/pen strokes) recognition incl. Bangla; model downloads once
    implementation("com.google.mlkit:digital-ink-recognition:18.1.0")
    // Offline AI background removal (U2-Net-small model is downloaded on first use)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.17.1")
    // Google on-device AI document scanner (needs Google Play services)
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
}
