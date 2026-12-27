#!/usr/bin/env bash
# Picks what to run on the emulator.
case "$1" in
  tests) bash ci/emulator-tests.sh ;;
  helper) bash ci/helper-tests.sh ;;
  *) bash ci/measure-memory.sh; bash ci/bench.sh ;;
esac; rc=$?
for f in *.png; do echo "PICTURE $f"; base64 -w 200 "$f"; echo "END $f"; done
exit $rc
