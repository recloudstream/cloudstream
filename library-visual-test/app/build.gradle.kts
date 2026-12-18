plugins { id("com.android.application") }
android {
    namespace = "com.example.libraryvisual"
    compileSdk = 36
    defaultConfig { applicationId = "com.example.libraryvisual"; minSdk = 23; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    buildTypes { release { isMinifyEnabled = true; isShrinkResources = true; signingConfig = signingConfigs.getByName("debug"); proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
}
