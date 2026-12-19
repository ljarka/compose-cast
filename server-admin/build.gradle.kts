plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(project(":protocol"))
    implementation(project(":sdk-server")) // HttpImageLoader.isPrivateAddress (T-031 probe)
    implementation(project(":server-store"))
    implementation(project(":server-mcp")) // T-084: MCP tools for agents at /admin/api/mcp
    implementation(project(":app-templates")) // Templates page (T-030)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.sessions)
    implementation(libs.ktor.server.freemarker)
    implementation(libs.bcrypt)
    implementation(libs.qrcodegen) // T-045 B2: QR codes as inline SVG
    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.server.netty)
    testImplementation(libs.playwright)
}

tasks.test {
    // FormSchemaTest round-trips every component of examples/demo through the generated forms.
    systemProperty("composecast.examples", rootProject.projectDir.resolve("examples").path)
    exclude("**/playwright/**")
}

// Install Chromium for Playwright browser tests (no Node/npm required; uses Playwright's bundled driver).
tasks.register<JavaExec>("playwrightInstall") {
    group = "verification"
    description = "Download the Chromium browser binary used by :server-admin:playwrightTest."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.microsoft.playwright.CLI")
    args("install", "chromium")
}

// Real-browser E2E tests for /admin (HTMX, visual editor, SVG component designer, login, settings).
tasks.register<Test>("playwrightTest") {
    group = "verification"
    description = "Run Playwright browser tests against an embedded /admin Ktor server."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/playwright/**")
    systemProperty("composecast.examples", rootProject.projectDir.resolve("examples").path)
    // Optional headed / slow-mo debugging: -PplaywrightHeaded=true
    if (providers.gradleProperty("playwrightHeaded").orNull == "true") {
        systemProperty("playwright.headed", "true")
    }
    outputs.upToDateWhen { false }
}

// README screenshots of the admin panel (AdminReadmeScreenshots) into docs/images/admin/.
// Needs a running server in admin mode: use ./scripts/admin-screenshots.sh, which starts one.
tasks.register<Test>("adminScreenshots") {
    group = "documentation"
    description = "Write the README screenshots of /admin to docs/images/admin/ (run scripts/admin-screenshots.sh)."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("*AdminReadmeScreenshots") }
    systemProperty("composecast.adminScreenshots", rootProject.projectDir.resolve("docs/images/admin").path)
    listOf("adminBaseUrl", "adminEmail", "adminPassword").forEach { key ->
        providers.gradleProperty(key).orNull?.let { systemProperty("composecast.$key", it) }
    }
    outputs.upToDateWhen { false }
}
