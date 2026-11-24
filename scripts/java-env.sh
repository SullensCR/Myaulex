#!/usr/bin/env bash
client_java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
client_javac="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
java_version="$("$client_java" -version 2>&1)"
if [[ "$java_version" != *'version "21.'* && "$java_version" != *'version "21"'* ]]; then
    echo "Myaulex V2 requires Java 21. Set JAVA_HOME or select Java 21 on PATH." >&2
    exit 1
fi
