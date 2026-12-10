#!/bin/sh
#
# Gradle wrapper start script for Lifeline Mesh (POSIX sh). Gradle 8.7 comes from gradle/wrapper/gradle-wrapper.properties
# (which also pins the SHA-256 of the distribution, so Gradle itself is verified on download).
#
# The binary gradle/wrapper/gradle-wrapper.jar could NOT be shipped in the ZIP (it was produced in an offline sandbox).
# If it is missing this script (1) downloads the official jar from the Gradle source repository, tag v8.7.0,
# (2) verifies its SHA-256 against the value published on https://gradle.org/release-checksums/ and refuses to use it on mismatch,
# or (3) falls back to `gradle wrapper` when Gradle is installed. Android Studio does not need this script at all.
#
WRAPPER_SHA256="cb0da6751c2b753a16ac168bb354870ebb1e162e9083f116729cec9c781156b8"   # gradle-wrapper.jar of Gradle 8.7
JAR_URL="${LIFELINE_WRAPPER_URL:-https://raw.githubusercontent.com/gradle/gradle/v8.7.0/gradle/wrapper/gradle-wrapper.jar}"   # override only for a trusted mirror

app_path=$0
while [ -h "$app_path" ]; do
    ls=$(ls -ld -- "$app_path")
    link=${ls#*' -> '}
    case $link in
        /*) app_path=$link ;;
        *) app_path=$(dirname "$app_path")/$link ;;
    esac
done
APP_HOME=$(cd "$(dirname "$app_path")" > /dev/null && pwd -P) || exit 1
WRAPPER_JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

sha256_of() {
    if command -v sha256sum > /dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1
    elif command -v shasum > /dev/null 2>&1; then shasum -a 256 "$1" | cut -d' ' -f1
    else echo "unavailable"; fi
}

if [ ! -s "$WRAPPER_JAR" ]; then
    echo "gradle-wrapper.jar not found; downloading the official one (Gradle v8.7.0)..." >&2
    mkdir -p "$APP_HOME/gradle/wrapper"
    if command -v curl > /dev/null 2>&1; then
        curl -fsSL -o "$WRAPPER_JAR" "$JAR_URL" || rm -f "$WRAPPER_JAR"
    elif command -v wget > /dev/null 2>&1; then
        wget -q -O "$WRAPPER_JAR" "$JAR_URL" || rm -f "$WRAPPER_JAR"
    fi
    if [ -s "$WRAPPER_JAR" ]; then
        ACTUAL=$(sha256_of "$WRAPPER_JAR")
        if [ "$ACTUAL" != "$WRAPPER_SHA256" ] && [ "$LIFELINE_SKIP_WRAPPER_CHECKSUM" != "1" ]; then
            echo "ERROR: gradle-wrapper.jar checksum mismatch." >&2
            echo "  expected $WRAPPER_SHA256" >&2
            echo "  actual   $ACTUAL" >&2
            echo "Compare with https://gradle.org/release-checksums/ (Gradle 8.7, wrapper jar). If the page lists the actual value," >&2
            echo "re-run with LIFELINE_SKIP_WRAPPER_CHECKSUM=1. The file was deleted." >&2
            rm -f "$WRAPPER_JAR"
            exit 1
        fi
    fi
    if [ ! -s "$WRAPPER_JAR" ]; then
        rm -f "$WRAPPER_JAR"
        if command -v gradle > /dev/null 2>&1; then
            echo "Download failed; generating the wrapper with the installed Gradle..." >&2
            (cd "$APP_HOME" && gradle wrapper --gradle-version 8.7) || exit 1
        else
            echo "ERROR: could not obtain gradle-wrapper.jar (no network and no 'gradle' on PATH)." >&2
            echo "Open the project in Android Studio (it downloads Gradle itself) or install Gradle 8.7 and run: gradle wrapper --gradle-version 8.7" >&2
            exit 1
        fi
    fi
fi

if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JAVACMD=$JAVA_HOME/bin/java
else
    JAVACMD=java
    command -v java > /dev/null 2>&1 || { echo "ERROR: JAVA_HOME is not set and no 'java' found (JDK 17 required)." >&2; exit 1; }
fi

DEFAULT_JVM_OPTS='"-Xmx64m" "-Xms64m"'
CLASSPATH=$WRAPPER_JAR
# shellcheck disable=SC2086
eval "set -- $DEFAULT_JVM_OPTS $JAVA_OPTS $GRADLE_OPTS \"-Dorg.gradle.appname=gradlew\" -classpath \"\$CLASSPATH\" org.gradle.wrapper.GradleWrapperMain \"\$@\""
exec "$JAVACMD" "$@"
