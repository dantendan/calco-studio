import java.util.Properties

plugins { id("com.android.application") }

// La clave de publicación vive fuera del repositorio. Ruta por defecto:
// ~/.config/calco-studio/keystore.properties (o la variable CALCO_KEYSTORE_PROPS).
val firma = Properties().apply {
    val ruta = System.getenv("CALCO_KEYSTORE_PROPS")
        ?: "${System.getProperty("user.home")}/.config/calco-studio/keystore.properties"
    val f = file(ruta)
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    // Los stickers de las mascotas se sirven a WhatsApp con AssetManager.openFd: sin comprimir.
    androidResources {
        noCompress += listOf("webp", "png")
    }

    namespace = "io.github.dantendan.calco"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.dantendan.calco"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "1.10"
    }

    signingConfigs {
        if (firma.containsKey("storeFile")) {
            create("publicacion") {
                storeFile = file(firma.getProperty("storeFile"))
                storePassword = firma.getProperty("storePassword")
                keyAlias = firma.getProperty("keyAlias")
                keyPassword = firma.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sin clave propia, se firma con la de depuración (solo para pruebas).
            signingConfig = signingConfigs.findByName("publicacion")
                ?: signingConfigs.getByName("debug").also {
                    logger.warn("Calco: sin clave de publicación; el release se firma con la de depuración")
                }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}
