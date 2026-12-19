# Intentionally (almost) empty: the SDK ships its own consumer rules (sdk-android/consumer-rules.pro,
# packaged as the AAR's proguard.txt) that keep the protocol serializers Ktor looks up by reflection.
# If R8 needs anything app-specific, add it here — the verify script builds this release variant.
