#!/bin/bash
#
# Replaces the long-lived access key of one Develocity host in DEVELOCITY_ACCESS_KEY with a short-lived access token,
# for the steps that follow: TeamCity's OIDC plugin mints a token for this build, and the host exchanges it.
#
# It stands down, leaving the long-lived key in place and tagging the build, when
# - the kill switch, the server parameter gbt.develocity.workload.identity.enabled, is anything but "true"
# - the build is personal, as no Develocity Workload Identity rule matches personal builds
# Any other failure fails the step. common/WorkloadIdentity.kt sets the environment variables this reads.

set -euo pipefail

stand_down() {
  echo "$1 - keeping the long-lived access key"
  echo "##teamcity[addBuildTag '$2']"
  exit 0
}

fail() {
  echo "##teamcity[buildProblem description='Workload Identity: $1']"
  exit 1
}

if [ "${WORKLOAD_IDENTITY_ENABLED:-}" != "true" ]; then
  stand_down "Workload Identity is switched off" "workload-identity-disabled"
fi
if [ "${BUILD_IS_PERSONAL:-}" = "true" ]; then
  stand_down "This is a personal build" "workload-identity-personal"
fi

response="$(mktemp)"
trap 'rm -f "${response}"' EXIT

# Leaves the response body in token. The credentials come on stdin as curl config, to keep them off the command line.
request() {
  local what="$1" status
  shift
  status="$(curl -sS -K - -o "${response}" -w '%{http_code}' --connect-timeout 5 --max-time 30 \
    --retry 3 --retry-connrefused --retry-max-time 60 "$@")" || fail "${what} failed with HTTP status ${status}, curl exit code $?"
  [ "${status}" = "200" ] || fail "${what} failed with HTTP status ${status}"
  token="$(tr -d '\r\n' < "${response}")"
  # A login or error page served with a 200 must not end up in the key map.
  case "${token}" in
    "" | *[[:space:]\;]*) fail "${what} returned HTTP status 200 but no token" ;;
  esac
}

request "Minting the OIDC token" --get --data-urlencode "aud=${WORKLOAD_IDENTITY_AUDIENCE}" \
  "${TEAMCITY_SERVER_URL}/app/oidc-jwt/issue" <<< "user = \"${TEAMCITY_BUILD_CREDENTIALS}\""
request "Exchanging the OIDC token at ${WORKLOAD_IDENTITY_HOST}" -X POST \
  "https://${WORKLOAD_IDENTITY_HOST}/api/auth/token?expiresInHours=${WORKLOAD_IDENTITY_EXPIRES_IN_HOURS}" \
  <<< "header = \"Authorization: Bearer ${token}\""

new_entry="${WORKLOAD_IDENTITY_HOST}=${token}"
remaining="${DEVELOCITY_ACCESS_KEY:-};"
access_keys=""
replaced=false
while [ -n "${remaining}" ]; do
  entry="${remaining%%;*}"
  remaining="${remaining#*;}"
  if [ "${entry%%=*}" = "${WORKLOAD_IDENTITY_HOST}" ]; then
    entry="${new_entry}"
    replaced=true
  fi
  access_keys="${access_keys:+${access_keys};}${entry}"
done
if [ "${replaced}" = false ]; then
  access_keys="${access_keys:+${access_keys};}${new_entry}"
fi

# Service messages escape | ' [ ] and line breaks with a leading |.
# shellcheck disable=SC2001
escaped="$(sed "s/[]['|]/|&/g" <<< "${access_keys}")"
escaped="${escaped//$'\n'/|n}"
escaped="${escaped//$'\r'/|r}"
echo "##teamcity[setParameter name='env.DEVELOCITY_ACCESS_KEY' value='${escaped}']"
echo "##teamcity[addBuildTag 'workload-identity-exchanged']"
echo "Replaced the access key for ${WORKLOAD_IDENTITY_HOST} with a token that expires in ${WORKLOAD_IDENTITY_EXPIRES_IN_HOURS} hours"
