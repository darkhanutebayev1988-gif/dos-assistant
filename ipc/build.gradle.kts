plugins { id("com.android.library") }
android {
    namespace = "kz.utebayev.offlineassistant.ipc"
    compileSdk = 34
    defaultConfig { minSdk = 29 }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
