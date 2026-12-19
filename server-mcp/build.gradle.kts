plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    // T-084: the official Kotlin MCP SDK (Streamable HTTP transport on Ktor).
    implementation(libs.mcp.sdk.server)
    implementation(libs.ktor.server.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.server.content.negotiation)
    testImplementation(libs.ktor.serialization.kotlinx.json)
    testImplementation(libs.ktor.client.content.negotiation)
}

// get_format serves the screen format reference itself, so it never drifts from the docs.
tasks.processResources {
    from(rootProject.layout.projectDirectory.file("docs/screen-json-format.md")) {
        into("composecast")
    }
}
