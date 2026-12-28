#!/usr/bin/env bash
# Uploads target/release/bundle.zip to Maven Central and waits for its checks. It does not publish:
# a maintainer does that by hand at https://central.sonatype.com/publishing/deployments.
# It needs CENTRAL_USERNAME and CENTRAL_PASSWORD, which are the two parts of a user token.
set -euo pipefail

api=${CENTRAL_URL:-https://central.sonatype.com}/api/v1/publisher
call() {
  # The token goes in through standard input, so it is not visible in the list of processes.
  local token
  token=$(printf '%s:%s' "$CENTRAL_USERNAME" "$CENTRAL_PASSWORD" | base64 --wrap=0)
  curl --config - --silent --show-error --fail-with-body --max-time 300 --request POST "$@" <<< "header = \"Authorization: Bearer $token\""
}

id=$(call --form bundle=@target/release/bundle.zip "$api/upload?name=jarsound-$RELEASE_TAG&publishingType=USER_MANAGED")
echo "Uploaded. Deployment: $id"
for ((i = 0; i < ${TRIES:-60}; i++)); do
  # One failed question does not mean that the upload failed.
  answer=$(call "$api/status?id=$id") || answer='{}'
  state=$(jq --raw-output '.deploymentState // "UNKNOWN"' <<< "$answer" 2> /dev/null || echo UNKNOWN)
  case $state in
    VALIDATED)
      echo "Maven Central accepted the files. Publish them at https://central.sonatype.com/publishing/deployments"
      exit 0
      ;;
    FAILED)
      echo "::error::Maven Central did not accept the files."
      jq . <<< "$answer"
      exit 1
      ;;
  esac
  sleep "${PAUSE:-10}"
done
echo "::error::No answer yet, last state: $state. Look at https://central.sonatype.com/publishing/deployments"
exit 1
