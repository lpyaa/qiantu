#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ ! -f .env ]; then
  umask 077
  password=$(openssl rand -hex 24)
  printf 'DB_PASSWORD=%s\n' "$password" > .env
fi
docker compose up -d --build
docker compose port web 80
echo 'Open http://127.0.0.1:8090 after startup unless you changed WEB_PORT.'
