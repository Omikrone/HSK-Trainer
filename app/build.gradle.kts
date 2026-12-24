plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * Clé de signature stable de la release, facultative. Elle ne vient jamais du dépôt, seulement
 * de l'environnement : secrets de la CI, ou variables posées à la main pour un build local.
 * Android n'installe une version par-dessus la précédente que si les deux sont signées avec la
 * même clé ; sinon il faut désinstaller, et la progression part avec l'application.
 */
val stableKey: Map<String, String?> = listOf(
    "HANZI_KEYSTORE_PATH", "HANZI_KEYSTORE_PASSWORD", "HANZI_KEY_ALIAS", "HANZI_KEY_PASSWORD"
).associateWith { name -> providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() } }

android {
    namespace = "fr.hanzicoach"
    compileSdk = 37
    defaultConfig {
        applicationId = "fr.hanzicoach"
        minSdk = 26
        targetSdk = 37
        // Android refuse une mise à jour dont le versionCode recule. Le numéro d'exécution de la CI
        // ne fait que croître (tant que le fichier du workflow n'est pas renommé) : chaque APK de
        // CI peut donc remplacer le précédent. Hors CI, le versionCode reste 1.
        versionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull() ?: 1
        versionName = "0.1.0-prototype"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        val missing = stableKey.filterValues { it == null }.keys
        // Une clé à moitié configurée est refusée plutôt qu'ignorée : la release serait signée en
        // silence avec une clé jetable, et ne pourrait plus être mise à jour sans désinstallation.
        if (missing.isNotEmpty() && missing.size < stableKey.size) {
            throw GradleException("Clé de signature stable incomplète, il manque : ${missing.joinToString()}")
        }
        if (missing.isEmpty()) {
            create("stable") {
                storeFile = file(stableKey.getValue("HANZI_KEYSTORE_PATH")!!)
                storePassword = stableKey.getValue("HANZI_KEYSTORE_PASSWORD")
                keyAlias = stableKey.getValue("HANZI_KEY_ALIAS")
                keyPassword = stableKey.getValue("HANZI_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            // Sans clé stable, la release est signée avec la configuration de debug par défaut
            // d'AGP, pour que l'artefact de CI reste directement installable. Il ne faut surtout
            // pas redéfinir cette configuration de debug avec un storeFile explicite : AGP cesse
            // alors de générer le keystore de debug, et le build échoue sur toute machine neuve —
            // CI comprise. La clé stable est donc une configuration à part.
            signingConfig = signingConfigs.findByName("stable") ?: signingConfigs.getByName("debug")
            // R8 en mode complet : sans minification, l'APK traîne tout Compose et Room
            // non utilisés. shrinkResources élague en plus les ressources orphelines.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    sourceSets.getByName("androidTest").assets.directories.add("$projectDir/schemas")
}

kotlin { jvmToolchain(17) }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

/**
 * Génère le catalogue précompilé dans un répertoire de build déclaré à AGP comme source
 * d'assets. Écrire directement dans `src/main/assets` créait une dépendance implicite que
 * Gradle refuse : les tâches de lint lisent ce répertoire sans savoir qu'une tâche le remplit.
 *
 * L'ordonnancement vis-à-vis de KSP reste critique. Room refuse d'ouvrir une base dont
 * l'empreinte de schéma ne correspond pas à celle compilée dans l'APK, et cette empreinte n'est
 * écrite qu'à la compilation : générer la base avant KSP la construirait à partir du schéma
 * précédent, et l'application planterait au démarrage.
 */
abstract class BuildCatalogDb : DefaultTask() {
    @get:InputFile abstract val script: RegularFileProperty
    @get:InputFile abstract val catalog: RegularFileProperty
    @get:InputFile abstract val schema: RegularFileProperty
    @get:InputFile abstract val decompositions: RegularFileProperty
    @get:InputFile abstract val sentences: RegularFileProperty
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
    @get:Inject abstract val execOperations: ExecOperations

    @TaskAction
    fun generate() {
        execOperations.exec {
            commandLine(
                "python3", script.get().asFile.absolutePath,
                "--catalog", catalog.get().asFile.absolutePath,
                "--schema", schema.get().asFile.absolutePath,
                "--decompositions", decompositions.get().asFile.absolutePath,
                "--sentences", sentences.get().asFile.absolutePath,
                "--output", outputDirectory.get().file("catalog.db").asFile.absolutePath
            )
        }
    }
}

val buildCatalogDb = tasks.register<BuildCatalogDb>("buildCatalogDb") {
    script.set(rootProject.layout.projectDirectory.file("tools/build_db.py"))
    catalog.set(rootProject.layout.projectDirectory.file("data/catalog-v1.json"))
    schema.set(layout.projectDirectory.file("schemas/fr.hanzicoach.data.catalog.CatalogDatabase/7.json"))
    decompositions.set(rootProject.layout.projectDirectory.file("data/decompositions.json"))
    sentences.set(rootProject.layout.projectDirectory.file("data/sentences-v1.json"))
    outputDirectory.set(layout.buildDirectory.dir("generated/catalog"))
    dependsOn(tasks.matching { it.name.matches(Regex("ksp.*Kotlin")) })
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(buildCatalogDb, BuildCatalogDb::outputDirectory)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    androidTestImplementation(platform(libs.compose.bom))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // `org.json` n'est qu'un bouchon dans android.jar : sans une implémentation réelle, toute
    // méthode appelée depuis un test unitaire lève « not mocked ». C'est ce qui rendait la
    // sauvegarde JSON — le seul filet de la progression — impossible à éprouver hors appareil.
    testImplementation(libs.json)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.compose.ui.test.junit4)

    constraints {
        // L'APK de test partage les classes de l'application, à leurs versions : `room-testing`
        // lit les schémas exportés avec kotlinx.serialization 1.8, et l'application n'en tirait
        // que la 1.7.3, si bien que chaque test de migration tombait sur une AbstractMethodError
        // avant la première ligne.
        implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.8.1")
    }
}
