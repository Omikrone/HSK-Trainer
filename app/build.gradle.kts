plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "fr.hanzicoach"
    compileSdk = 37
    defaultConfig {
        applicationId = "fr.hanzicoach"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
 * Régénère le catalogue précompilé. La base n'est pas versionnée : seule sa source JSON l'est,
 * ce qui garde le dépôt lisible et rend la génération reproductible.
 *
 * L'ordonnancement est critique. Room refuse d'ouvrir une base dont l'empreinte de schéma ne
 * correspond pas à celle compilée dans l'APK, et cette empreinte n'est écrite par KSP qu'à la
 * compilation. Générer la base avant KSP la construirait donc à partir du schéma précédent :
 * l'application planterait au démarrage dès la première modification du schéma.
 */
val buildCatalogDb by tasks.registering(Exec::class) {
    val script = rootProject.file("tools/build_db.py")
    val catalog = rootProject.file("data/catalog-v1.json")
    val schema = file("schemas/fr.hanzicoach.data.catalog.CatalogDatabase/1.json")
    val decompositions = rootProject.file("data/decompositions.json")
    val output = file("src/main/assets/catalog.db")
    inputs.files(script, catalog, schema, decompositions)
    outputs.file(output)
    commandLine(
        "python3", script.absolutePath,
        "--catalog", catalog.absolutePath,
        "--schema", schema.absolutePath,
        "--decompositions", decompositions.absolutePath,
        "--output", output.absolutePath
    )
}

// Après KSP, pour lire le schéma fraîchement exporté...
buildCatalogDb { dependsOn(tasks.matching { it.name.matches(Regex("ksp.*Kotlin")) }) }

// ...et avant l'empaquetage des assets, pour que la base à jour entre dans l'APK.
tasks.matching { it.name.matches(Regex("merge.*Assets")) }.configureEach { dependsOn(buildCatalogDb) }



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
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.compose.ui.test.junit4)
}
