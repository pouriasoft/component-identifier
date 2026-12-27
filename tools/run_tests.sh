#!/bin/bash
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME=$HOME/workspace/tools/jdk17
export PATH=$JAVA_HOME/bin:$PATH
mkdir -p build/test-classes
javac -encoding UTF-8 -d build/test-classes \
  app/src/main/java/ir/sabkhone/componentid/BandColor.java \
  app/src/main/java/ir/sabkhone/componentid/ResistorCode.java \
  app/src/main/java/ir/sabkhone/componentid/SmdCode.java \
  app/src/main/java/ir/sabkhone/componentid/CapacitorCode.java \
  app/src/main/java/ir/sabkhone/componentid/ColorDetector.java \
  app/src/main/java/ir/sabkhone/componentid/UpdateChecker.java \
  tests/TestMain.java
java -cp build/test-classes TestMain
