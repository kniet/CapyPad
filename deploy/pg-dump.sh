#!/usr/bin/env bash
set -euo pipefail

# Dumps the database to $BACKUP_DIR/capypad-<UTC time>-<label>.sql.gz and keeps the newest
# $BACKUP_KEEP of these files. Called by update.sh before an update and daily from root's crontab, there
# with a directory on another disk:
#   15 3 * * * BACKUP_DIR=<directory> /srv/capypad/bin/pg-dump.sh --label daily >>/var/log/capypad-backup.log 2>&1
#
# It finds the db container by Compose labels, so it needs neither the compose file nor the env file.

BACKUP_DIR="${BACKUP_DIR:-/srv/capypad/backups}"
BACKUP_KEEP="${BACKUP_KEEP:-30}"
PROJECT="${COMPOSE_PROJECT_NAME:-capypad}"
MIN_SIZE_BYTES=100

if [ $# -ne 2 ] || [ "$1" != "--label" ] || [[ ! "$2" =~ ^[A-Za-z0-9._-]+$ ]]; then
	echo "Usage: $0 --label <label of letters, digits, '.', '_' and '-'>" >&2
	exit 1
fi
LABEL="$2"

if [[ ! "$BACKUP_KEEP" =~ ^[1-9][0-9]*$ ]]; then
	echo "ERROR: BACKUP_KEEP must be a positive number." >&2
	exit 1
fi

# Not created here: a missing directory can mean that the backup disk is not mounted.
if [ ! -d "$BACKUP_DIR" ] || [ ! -w "$BACKUP_DIR" ]; then
	echo "ERROR: $BACKUP_DIR does not exist or is not writable." >&2
	exit 1
fi

DB_CID=$(docker ps --filter "label=com.docker.compose.project=$PROJECT" \
	--filter "label=com.docker.compose.service=db" -q | head -n1 || true)

if [ -z "$DB_CID" ]; then
	echo "ERROR: No running db container of the $PROJECT project." >&2
	exit 1
fi

if ! docker exec "$DB_CID" sh -c 'pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB"' >/dev/null 2>&1; then
	echo "ERROR: db container $DB_CID is not accepting connections (pg_isready failed)." >&2
	exit 1
fi

TIMESTAMP=$(date -u +%Y%m%dT%H%M%SZ)
# In the target directory, so the final mv is a plain rename and never leaves a partial dump.
TMP_FILE=$(mktemp "$BACKUP_DIR/.capypad-dump.XXXXXX")
trap 'rm -f "$TMP_FILE"' EXIT

if ! docker exec "$DB_CID" sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' | gzip >"$TMP_FILE"; then
	echo "ERROR: pg_dump failed for db container $DB_CID." >&2
	exit 1
fi

gzip -t "$TMP_FILE" || {
	echo "ERROR: Backup archive failed gzip integrity check." >&2
	exit 1
}

ACTUAL_SIZE=$(stat -c%s "$TMP_FILE")
if [ "$ACTUAL_SIZE" -lt "$MIN_SIZE_BYTES" ]; then
	echo "ERROR: Backup archive is suspiciously small ($ACTUAL_SIZE bytes)." >&2
	exit 1
fi

DEST="$BACKUP_DIR/capypad-${TIMESTAMP}-${LABEL}.sql.gz"
mv "$TMP_FILE" "$DEST"
echo "Backup written to $DEST"

# Retention, reached only after a good dump. The glob matches this script's own names and expands in
# name order, which is oldest first.
DUMPS=("$BACKUP_DIR"/capypad-20??????T??????Z-*.sql.gz)
for ((I = 0; I < ${#DUMPS[@]} - BACKUP_KEEP; I++)); do
	rm -f -- "${DUMPS[I]}"
	echo "Removed old backup ${DUMPS[I]}"
done
