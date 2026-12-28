#!/usr/bin/env bash
set -euo pipefail

# Brings the stack to the image that compose.yaml points at: `latest`, or the CAPYPAD_TAG pinned in the
# env file. Run by capypad-update.timer; by hand use `systemctl start capypad-update`, because systemd
# keeps it to one instance at a time.
#
# Installed as <stack>/bin/update.sh, next to check-env.sh and pg-dump.sh, with <stack>/compose.yaml.

STACK=$(cd "$(dirname "$0")/.." && pwd)
ENV_FILE="${ENV_FILE:-/etc/capypad/.env}"
# The image whose update failed. It is not tried again, or every run would dump and restart.
FAILED_FILE="$STACK/failed-image"
# The label backend.yml gives the images.
SOURCE=https://github.com/kniet/CapyPad

capypad() { docker compose --env-file "$ENV_FILE" -f "$STACK/compose.yaml" "$@"; }

image_of() { [ -z "$1" ] || docker inspect -f '{{.Image}}' "$1"; }

revision_of() { docker image inspect -f '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$1"; }

expect() {
	local status
	status=$(curl -s -m 10 -o /dev/null -w '%{http_code}' "http://$(capypad port app 8080)$1") || true
	[ "$status" = "$2" ] || {
		echo "$1 answered $status, expected $2" >&2
		return 1
	}
}

start_and_check() {
	capypad up -d --wait --wait-timeout 180 && expect /actuator/health 200 && expect /api/notes 401
}

"$STACK/bin/check-env.sh" "$ENV_FILE" >/dev/null

if ! capypad pull -q app; then
	echo "Cannot pull the image. If the registry says denied or unauthorized: the package is private and root needs a valid docker login to ghcr.io." >&2
	exit 1
fi
IMAGE=$(capypad config --images app | grep /capypad:)
NEW=$(docker image inspect -f '{{.Id}}' "$IMAGE")
OLD=$(image_of "$(capypad ps -aq app)")
FAILED=$(cat "$FAILED_FILE" 2>/dev/null || true)

if [ "$NEW" = "$FAILED" ]; then
	# The pull moved the tag to the failed image again. Point it back, so a manual `up` stays safe.
	[ -z "$OLD" ] || docker tag "$OLD" "$IMAGE"
	echo "Version $(revision_of "$NEW") failed before and is not tried again. Current version: $([ -z "$OLD" ] || revision_of "$OLD")" >&2
	exit 1
fi
if [ "$NEW" = "$OLD" ]; then
	exit 0
fi
# A version that failed on the first start is nothing to return to.
[ "$OLD" != "$FAILED" ] || OLD=

echo "Updating to $(revision_of "$NEW")"
if [ -n "$(capypad ps -q --status running db)" ]; then
	"$STACK/bin/pg-dump.sh" --label "before-$(revision_of "$NEW" | cut -c1-12)"
else
	echo "The database is not running, no backup taken (expected only on the first start)." >&2
fi

echo "$NEW" >"$FAILED_FILE"
if ! start_and_check; then
	capypad ps -a >&2
	capypad logs --tail=50 app >&2
	if [ -z "$OLD" ]; then
		echo "Version $(revision_of "$NEW") failed, there is no previous version to return to." >&2
		exit 1
	fi
	# Compose starts whatever the local tag points at and pulls only a missing image.
	docker tag "$OLD" "$IMAGE"
	if start_and_check; then
		echo "Version $(revision_of "$NEW") failed. Returned to version $(revision_of "$OLD"), which runs now." >&2
	else
		capypad logs --tail=50 app >&2
		echo "Version $(revision_of "$NEW") failed and so did the return to $(revision_of "$OLD"). CapyPad does not work now." >&2
	fi
	exit 1
fi
rm "$FAILED_FILE"

# Only images built from this repository. Never a prune: other containers live on this host.
for ID in $(docker image ls -aq --no-trunc --filter "label=org.opencontainers.image.source=$SOURCE"); do
	[ "$ID" = "$NEW" ] || docker image rm "$ID" >/dev/null || true
done
echo "Updated"
