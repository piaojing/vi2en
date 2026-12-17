# Setup

Create an "Empty Views Activity" project, package `com.example.translator`, minimum SDK 30.

## app/build.gradle.kts
    android {
        buildFeatures { buildConfig = true }
        defaultConfig {
            // Testing only. Do not publish an app with the key inside.
            buildConfigField("String", "GEMINI_API_KEY", "\"PASTE_YOUR_KEY\"")
        }
    }
    dependencies {
        implementation("androidx.activity:activity-ktx:1.9.3")
        implementation("androidx.media3:media3-session:1.5.1")
        implementation("com.squareup.okhttp3:okhttp:4.12.0")
    }

## AndroidManifest.xml
Above `<application>`:

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />

Inside `<application>`:

    <service android:name=".TranslatorService"
        android:foregroundServiceType="microphone"
        android:exported="false" />

## Use
1. Connect earphones.
2. Open the app and press "Turn translator on".
3. Tap the earphone once to start, tap again to stop.
