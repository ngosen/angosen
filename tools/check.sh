#!/bin/sh
# Every check a change must pass before it is merged; there is no CI. Run from the repository
# root, on the branch merged with the latest main.
set -eu

# gradlew runs gradle-wrapper.jar before anything checks the distribution's own checksum: the
# jar must be the one Gradle published for the version the wrapper names.
version=$(sed -n 's/^distributionUrl=.*gradle-\(.*\)-bin\.zip$/\1/p' gradle/wrapper/gradle-wrapper.properties)
want=$(curl -fsSL "https://services.gradle.org/distributions/gradle-$version-wrapper.jar.sha256")
have=$(sha256sum gradle/wrapper/gradle-wrapper.jar | cut -d' ' -f1)
if [ "$have" != "$want" ]; then
    echo "gradle-wrapper.jar is not Gradle $version's published wrapper" >&2
    exit 1
fi

cargo test --locked --manifest-path core-jni/Cargo.toml
tools/word-lists.sh --check
tools/key-colours.py --check
./gradlew --stacktrace lint test assembleDebug assembleRelease
tools/check-native-libs.sh app/build/outputs/apk/debug/app-debug.apk
# Unsigned, and named so, without the signing key.
for apk in app/build/outputs/apk/release/app-release*.apk; do tools/check-native-libs.sh "$apk"; done
