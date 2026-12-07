package io.composecast.android

/**
 * The Remote Compose release this SDK was built with (T-072): `BuildConfig.RC_VERSION`, generated
 * from the version catalog (same source as `sdk-server`'s `CustomComponents.RC_VERSION`). The
 * default [ComposeCastConfig.playerVersion], sent as `X-Composecast-Player-Version`: the server
 * negotiates on the RC API level today; per-version gating of newer document operations arrives
 * with T-021.
 */
internal object RcPlayerVersion {
    internal val VALUE: String = BuildConfig.RC_VERSION
}
