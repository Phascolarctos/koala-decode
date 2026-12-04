# App-specific R8 rules.
#
# Compose, AndroidX, navigation3 and kotlinx.serialization ship their own
# consumer rules, so no keep rules are required for the current code base.
# Add app-specific keep rules here if a release build breaks reflection-based
# code (for example a SerializationException after enabling R8).
