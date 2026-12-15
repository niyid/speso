#!/bin/sh
# Four JVMs, because Params are static: each suite configures its own network (publishers, deflation, ...).
# Always rebuilds first: running the tests against a stale out/ would test the OLD code.
set -e
cd "$(dirname "$0")"
./build.sh
java -cp out com.techducat.speso.SelfTest
java -cp out com.techducat.speso.AnchoredTest
java -cp out com.techducat.speso.DeflationTest
java -cp out com.techducat.speso.ToolsTest
