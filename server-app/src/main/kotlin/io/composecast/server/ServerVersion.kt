package io.composecast.server

/** What `GET /version` answers for a server that was not built by the release workflow. */
internal const val DEVELOPMENT_VERSION = "development"

/**
 * T-104: the release this server was built from, without the tag's `v` (the number an app puts into
 * `composecast`); `main` for the image of the main branch. The release workflow bakes it into the image
 * as `COMPOSECAST_BUILD_VERSION`. Not `COMPOSECAST_VERSION`: that is the image tag in an install's
 * `.env`, which also reaches the container and usually says `release`.
 */
internal fun serverVersion(env: (String) -> String? = System::getenv): String {
    val version = env("COMPOSECAST_BUILD_VERSION")?.trim().orEmpty()
    return version.replace(Regex("^v(?=\\d)"), "").ifEmpty { DEVELOPMENT_VERSION }
}
