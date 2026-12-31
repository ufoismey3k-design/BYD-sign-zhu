plugins {
    id("com.android.application")
}

android {
    namespace = "com.byd.signauto"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.byd.signauto"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.3.0"
    }

    // 签名配置从环境变量或 local.properties 读取，绝不写进版本库。
    // 参见仓库根目录 local.properties.example 与 README「构建」章节。
    val keystorePath = providers.gradleProperty("BYD_SIGN_KEYSTORE").orNull
        ?: System.getenv("BYD_SIGN_KEYSTORE")
    val storePasswordValue = providers.gradleProperty("BYD_SIGN_STORE_PASSWORD").orNull
        ?: System.getenv("BYD_SIGN_STORE_PASSWORD")
    val keyAliasValue = providers.gradleProperty("BYD_SIGN_KEY_ALIAS").orNull
        ?: System.getenv("BYD_SIGN_KEY_ALIAS")
    val keyPasswordValue = providers.gradleProperty("BYD_SIGN_KEY_PASSWORD").orNull
        ?: System.getenv("BYD_SIGN_KEY_PASSWORD")

    val hasSigning = !keystorePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank()
            && !keyAliasValue.isNullOrBlank() && !keyPasswordValue.isNullOrBlank()
            && rootProject.file(keystorePath).exists()

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = rootProject.file(keystorePath!!)
                storePassword = storePasswordValue
                this.keyAlias = keyAliasValue
                this.keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            // 没有签名配置时，release 产物是未签名的（可自行用 apksigner 签）
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/**",
                "kotlin/**",
                "**/*.kotlin_metadata",
                "**/*.kotlin_module"
            )
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.core:core:1.13.1")
}
