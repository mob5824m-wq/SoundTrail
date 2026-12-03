#!/usr/bin/env bash
# Run Gradle, retrying only when the failure looks like a registry or network hiccup.
#
#   tools/gradle_retry.sh <log-file> <gradle args...>
#
# Maven Central answers 429 (Too Many Requests) to shared CI addresses often enough that a
# commit one workflow run calls green is red again on a re-run of the same commit. Gradle
# already treats a 429 as "retry, do not cache" rather than "not found", so the identical
# invocation normally succeeds a minute later; this script automates that wait instead of
# making someone press "re-run".
#
# It deliberately does NOT retry everything. The markers below are symptoms of a registry or
# a connection, never of our own code: a compile error, a failing test, or a missing artifact
# fails on the first attempt and keeps its original exit status, so a retry can never hide a
# real failure or turn a red build green by accident.
#
# Every attempt writes the full output to <log-file>, and the last attempt's log is the one
# left behind, so the caller's diagnostics see the failure that actually stopped the build.
set -uo pipefail

log=${1:?usage: gradle_retry.sh <log-file> <gradle args...>}
shift

attempts=${GRADLE_RETRY_ATTEMPTS:-3}
delay=${GRADLE_RETRY_DELAY:-30}

# Registry and connection failures only. Anything absent from this list is a real failure.
transient='429|Too Many Requests|5[0-9][0-9] (Bad Gateway|Service Unavailable|Gateway Timeout)'
transient+='|Connection reset|Read timed out|Remote host terminated|early EOF|Failed to connect'

for ((attempt = 1; attempt <= attempts; attempt++)); do
  echo "::group::gradlew, attempt ${attempt} of ${attempts}"
  ./gradlew "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  echo "::endgroup::"

  if [ "$status" -eq 0 ]; then
    exit 0
  fi

  if [ "$attempt" -lt "$attempts" ] && grep -qiE "$transient" "$log"; then
    wait=$((delay * attempt))
    echo "::warning title=Retrying the Gradle build::Attempt ${attempt} of ${attempts} failed while contacting a repository or the network, which is usually transient. Retrying in ${wait}s; nothing about the failed attempt is cached."
    sleep "$wait"
    continue
  fi

  exit "$status"
done
