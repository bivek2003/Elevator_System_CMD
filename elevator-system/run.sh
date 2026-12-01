#!/bin/bash
set -e
cd "$(dirname "${BASH_SOURCE[0]}")"
if [ "$#" -gt 0 ]; then
    exec mvn javafx:run "-Djavafx.args=$*"
fi
exec mvn javafx:run
