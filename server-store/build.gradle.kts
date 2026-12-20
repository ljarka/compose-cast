plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    // api: feature modules define their own Exposed tables and run them through StoreDatabase.tx.
    api(libs.exposed.core)
    api(libs.exposed.jdbc)
    // Reading the brand's top-level `name` in the v9 migration (MigrationV9.extractBrandName).
    implementation(libs.kotlinx.serialization.json)
    runtimeOnly(libs.sqlite.jdbc)
    testImplementation(libs.kotlin.test)
}
