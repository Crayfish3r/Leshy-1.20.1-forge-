#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
JAVA=java
if [ -n "${JAVA_HOME:-}" ]; then JAVA="$JAVA_HOME/bin/java"; fi
"$JAVA" "$ROOT/tools/BootstrapWrapper.java" "$ROOT/gradle/wrapper/gradle-wrapper.jar"
exec "$JAVA" -classpath "$ROOT/gradle/wrapper/gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain -p "$ROOT" "$@"
