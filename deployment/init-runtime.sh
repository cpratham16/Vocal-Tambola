#!/bin/sh
# Store credentials outside the checkout. Never overwrite a running installation.
set -eu
: "${RUNTIME_DIR:?Set RUNTIME_DIR to a new absolute directory outside the checkout}"
case "$RUNTIME_DIR" in
  /*) ;;
  *) echo "Use an absolute path" >&2; exit 1 ;;
esac
parent=$(cd "$(dirname "$RUNTIME_DIR")" && pwd -P)
case "$parent/" in
    "$(pwd -P)/"*) echo "Use a runtime directory outside the checkout" >&2; exit 1 ;;
esac
umask 077
mkdir -m 700 "$RUNTIME_DIR"
mkdir -m 755 "$RUNTIME_DIR/control"
for name in DB_ADMIN_PASS DB_PASS JWT_SECRET; do
    openssl rand -hex 48 | tr -d '\n' > "$RUNTIME_DIR/$name"
    [ "$(wc -c < "$RUNTIME_DIR/$name")" -eq 96 ]
    # File-backed Compose secrets retain host modes. Only the owner can traverse the parent.
    chmod 444 "$RUNTIME_DIR/$name"
done
