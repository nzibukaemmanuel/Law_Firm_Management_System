#!/usr/bin/env sh
# Watches a running LEXORA stack from OUTSIDE the application, so you hear about it even when the application itself
# is down and cannot send its own alerts. Run it every 5 minutes from cron on the server (see docs/DEPLOYMENT_GUIDE.md).
#
# Checks: the web page and the API answer, every container of the stack is running, and the disk is not nearly full.
# Tells you once when something breaks and once when it is fixed (not every 5 minutes). Exit code 1 = a problem now.
#
# Settings (environment variables, all optional):
#   LEXORA_URL           where the stack answers              default http://localhost:8080
#   COMPOSE_FILE         compose file of the stack            default docker-compose.prod.yml (skipped if not found)
#   DISK_PATH            disk to watch                        default /
#   DISK_WARN_PERCENT    warn at this much used               default 85
#   ALERT_WEBHOOK_URL    a chat webhook (Slack, Teams, Mattermost style: POST {"text": "..."}); without it
#                        the result is only printed, which cron mails to the server's owner if mail is set up
#   MONITOR_STATE_FILE   remembers the last result            default /tmp/lexora-monitor.state
set -u
BASE="${LEXORA_URL:-http://localhost:8080}"
COMPOSE="${COMPOSE_FILE:-docker-compose.prod.yml}"
DISK="${DISK_PATH:-/}"
WARN="${DISK_WARN_PERCENT:-85}"
STATE="${MONITOR_STATE_FILE:-/tmp/lexora-monitor.state}"
problems=""; keys=""
# add KEY "message": the message is shown, the key decides whether this is a new problem (so a disk going from 86% to 87% does not alert again)
add() { keys="${keys}${1},"; problems="${problems}${2}
"; }

code() { curl -s -o /dev/null -m 10 -w '%{http_code}' "$1" 2>/dev/null || true; }
[ "$(code "$BASE/healthz")" = "200" ] || add web "The web page does not answer at $BASE/healthz"
[ "$(code "$BASE/api/v1/system/info")" = "200" ] || add api "The API does not answer at $BASE/api/v1/system/info"

if [ -f "$COMPOSE" ] && command -v docker >/dev/null 2>&1; then
  down="$(docker compose -f "$COMPOSE" ps -a --format '{{.Service}} {{.State}}' 2>/dev/null | awk '$2 != "running" {print $1 " (" $2 ")"}')"
  [ -z "$down" ] || add "containers:$(echo "$down" | awk '{print $1}' | tr '\n' '+')" "Not running: $(echo "$down" | tr '\n' ' ')"
fi

used="$(df -P "$DISK" 2>/dev/null | awk 'NR==2 {gsub("%", "", $5); print $5}')"
if [ -n "$used" ] && [ "$used" -ge "$WARN" ] 2>/dev/null && [ "$used" -le 100 ]; then add disk "Disk $DISK is ${used}% full"; fi

summary="$(printf '%s' "$problems" | tr '\n' ';')"
previous="$(cat "$STATE" 2>/dev/null || true)"
printf '%s' "$keys" > "$STATE" 2>/dev/null || true

notify() {
  echo "$1"
  [ -z "${ALERT_WEBHOOK_URL:-}" ] || curl -s -m 10 -o /dev/null -X POST -H 'Content-Type: application/json' \
    -d "{\"text\": \"$1\"}" "$ALERT_WEBHOOK_URL" || true
}

if [ -n "$problems" ]; then
  [ "$keys" = "$previous" ] || notify "LEXORA alert on $(hostname): $summary"
  [ "$keys" != "$previous" ] || echo "Still failing: $summary"
  exit 1
fi
[ -z "$previous" ] || notify "LEXORA on $(hostname) is back to normal"
echo "ok"
exit 0
