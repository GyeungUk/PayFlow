#!/usr/bin/env bash
# 이 스크립트가 만든 임시 클러스터만 사용한다. 사용자의 기본 PostgreSQL에는 접속하지 않는다.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
if [[ ${OSTYPE:-} == darwin* ]]; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
fi
pg_bin=${PG_BIN:-$(pg_config --bindir)}
if [[ "$("$pg_bin/pg_ctl" --version)" != *" 16."* ]]; then
    echo 'PG_BIN에 PostgreSQL 16의 bin 경로를 지정하세요.' >&2
    exit 1
fi

work="$(mktemp -d /tmp/payflow-pg.XXXXXXXX)"
data="$work/data"
cleanup() {
    if [[ -e "$data/postmaster.pid" ]]; then
        "$pg_bin/pg_ctl" -D "$data" -m fast -w -t 30 stop || {
            echo "임시 서버 종료 실패. 데이터를 보존했습니다. $data" >&2
            return 1
        }
    fi
    rm -rf -- "$work"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

port="$(python3 -c 'import socket
with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    print(sock.getsockname()[1])')"
user_name="pf_$(openssl rand -hex 8)"
password="$(openssl rand -hex 24)"
printf '%s\n' "$password" | "$pg_bin/initdb" -D "$data" -U "$user_name" \
    --auth=scram-sha-256 --pwfile=/dev/stdin --no-locale -E UTF8 >/dev/null
cat >> "$data/postgresql.conf" <<CONF
listen_addresses = '127.0.0.1'
unix_socket_directories = ''
port = $port
CONF
"$pg_bin/pg_ctl" -D "$data" -l "$work/server.log" -w -t 30 start
PAYFLOW_TEST_PG_PORT="$port" PAYFLOW_TEST_PG_USER="$user_name" \
    PAYFLOW_TEST_PG_PASSWORD="$password" ./gradlew postgresTest --rerun-tasks
