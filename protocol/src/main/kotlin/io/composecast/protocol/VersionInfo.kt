package io.composecast.protocol

import kotlinx.serialization.Serializable

/**
 * Version metadata returned by the /version endpoint.
 *
 * @param serverVersion  the release of the running server, e.g. `"0.31.0"`;
 *   `"main"` or `"development"` when it is not one.
 * @param protocolVersion SemVer string of the protocol this server speaks, e.g. `"1.0.0"`.
 */
@Serializable
public data class VersionInfo(val serverVersion: String, val protocolVersion: String)
