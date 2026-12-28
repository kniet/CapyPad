#!/usr/bin/env bash
set -euo pipefail

# Called by update.sh before anything on the host is touched: a missing secret would otherwise
# surface only as a restart loop of the new container.
#
# The file is read key by key with grep and never sourced, because sourcing would execute
# whatever it contains. Only key names are ever printed, never values.

REQUIRED_KEYS=(
	POSTGRES_PASSWORD
	CAPYPAD_GOOGLE_CLIENT_IDS
	CAPYPAD_JWT_SECRET
	CAPYPAD_ALLOWED_EMAILS
)
# The app works without these, but production is meant to have them.
# CAPYPAD_AI_API_KEY may stay empty with a self-hosted model that needs none.
WANTED_KEYS=(
	CAPYPAD_AI_BASE_URL
	CAPYPAD_AI_API_KEY
)

if [ $# -ne 1 ]; then
	echo "Usage: $0 <env-file>" >&2
	exit 1
fi

ENV_FILE="$1"

if [ ! -r "$ENV_FILE" ]; then
	echo "ERROR: $ENV_FILE is not readable" >&2
	exit 1
fi

is_set() {
	local line value
	# The last occurrence wins, as in Compose. Comments never match the anchored pattern.
	line=$(grep -E "^[[:space:]]*(export[[:space:]]+)?$1[[:space:]]*=" "$ENV_FILE" | tail -n1 || true)
	value="${line#*=}"
	value="${value%$'\r'}"
	# Trim surrounding whitespace.
	value="${value#"${value%%[![:space:]]*}"}"
	value="${value%"${value##*[![:space:]]}"}"
	# Unwrap one pair of matching quotes, so `KEY=""` counts as empty.
	if [[ "$value" == \"*\" || "$value" == \'*\' ]] && [ "${#value}" -ge 2 ]; then
		value="${value:1:${#value}-2}"
	fi
	# So does a placeholder nobody replaced.
	[ -n "$value" ] && [[ "$value" != '${'* ]]
}

MISSING=0
for KEY in "${REQUIRED_KEYS[@]}"; do
	if ! is_set "$KEY"; then
		echo "ERROR: $KEY is missing or empty in $ENV_FILE" >&2
		MISSING=1
	fi
done
for KEY in "${WANTED_KEYS[@]}"; do
	if ! is_set "$KEY"; then
		echo "WARNING: $KEY is missing or empty in $ENV_FILE, the feature that uses it may be off" >&2
	fi
done

if [ "$MISSING" -ne 0 ]; then
	exit 1
fi

echo "All required keys are set in $ENV_FILE: ${REQUIRED_KEYS[*]}"
