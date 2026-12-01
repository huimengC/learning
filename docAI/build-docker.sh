#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"

# Package the Java modules before invoking this script.
for service in user ai document gateway; do
    docker build -t "learning/docai-${service}:local" "${service}-service/"
done
