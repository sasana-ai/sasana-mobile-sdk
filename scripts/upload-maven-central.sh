#!/usr/bin/env bash
# Uploads a signed Maven repository layout to the Sonatype Central Portal and waits for it.
#   upload-maven-central.sh <staging-repo-dir> <deployment-name>
# Needs MAVEN_CENTRAL_USERNAME / MAVEN_CENTRAL_PASSWORD (a Central Portal user token).
set -euo pipefail
repo=$1
name=$2
: "${MAVEN_CENTRAL_USERNAME:?}" "${MAVEN_CENTRAL_PASSWORD:?}"

bundle=$(mktemp -d)/bundle.zip
(cd "$repo" && zip -qr "$bundle" . -x '*maven-metadata*')
auth=$(printf '%s:%s' "$MAVEN_CENTRAL_USERNAME" "$MAVEN_CENTRAL_PASSWORD" | base64 | tr -d '\n')
api=https://central.sonatype.com/api/v1/publisher

id=$(curl -sfS -X POST -H "Authorization: Bearer $auth" \
  -F "bundle=@$bundle" "$api/upload?name=$(printf %s "$name" | jq -sRr @uri)&publishingType=AUTOMATIC")
echo "deployment $id uploaded"

for _ in $(seq 1 60); do
  state=$(curl -sfS -X POST -H "Authorization: Bearer $auth" "$api/status?id=$id" | jq -r .deploymentState)
  echo "state: $state"
  case $state in
    PUBLISHING|PUBLISHED) exit 0 ;;
    FAILED) curl -sfS -X POST -H "Authorization: Bearer $auth" "$api/status?id=$id" | jq .; exit 1 ;;
  esac
  sleep 20
done
echo "timed out waiting for deployment $id" >&2
exit 1
