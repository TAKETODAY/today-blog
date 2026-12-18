#!/usr/bin/env bash
# 首次安装或更新运维入口，在 Linux 服务器以 root 执行。
set -Eeuo pipefail
[[ $EUID == 0 ]] || { echo '请以 root 执行'; exit 1; }
MODE_FILE=/etc/today-blog/service-manager
MODE=''
LOAD_SETTINGS_CREDENTIAL=0
while [[ $# -gt 0 ]]; do
  case $1 in
    --direct|--systemd) MODE=${1#--} ;;
    --load-settings-credential) LOAD_SETTINGS_CREDENTIAL=1 ;;
    *) break ;;
  esac
  shift
done
if [[ $# != 2 ]]; then
  echo '用法: install-server.sh [--direct|--systemd] [--load-settings-credential] {package.zip|--runtime-only} cli.jar' >&2
  exit 2
fi
if [[ -z "$MODE" && $1 == --runtime-only && -f "$MODE_FILE" ]]; then
  MODE=$(cat "$MODE_FILE")
fi
MODE=${MODE:-direct}
if [[ "$MODE" != direct && "$MODE" != systemd ]]; then
  echo '服务管理方式必须为 direct 或 systemd' >&2
  exit 2
fi
if [[ "$LOAD_SETTINGS_CREDENTIAL" == 1 && "$MODE" != systemd ]]; then
  echo '--load-settings-credential 仅适用于 systemd 模式' >&2
  exit 2
fi
ROOT=/opt/today-blog
DATA_ROOT_FILE=/etc/today-blog/data-root
DATA_ROOT=${TODAY_BLOG_RUNTIME_DIR:-}
if [[ -z "$DATA_ROOT" && $1 == --runtime-only && -f "$DATA_ROOT_FILE" ]]; then
  DATA_ROOT=$(cat "$DATA_ROOT_FILE")
fi
DATA_ROOT=${DATA_ROOT:-/var/lib/today-blog}
if [[ "$DATA_ROOT" != /* ]]; then
  echo 'TODAY_BLOG_RUNTIME_DIR 必须是绝对路径' >&2
  exit 2
fi
DATA_ROOT=$(realpath -ms -- "$DATA_ROOT")
STATE=$DATA_ROOT/upgrade
if [[ $1 != --runtime-only ]]; then
  [[ ! -e "$ROOT/current" ]] || { echo '已有安装，请使用后台升级'; exit 1; }
fi
if [[ "$MODE" == systemd ]]; then
  if ! SYSTEMD_VERSION=$(/usr/bin/systemctl --system show --property=Version --value); then
    echo '当前系统没有可用的 systemd 服务管理器' >&2
    exit 1
  fi
  if [[ "$LOAD_SETTINGS_CREDENTIAL" == 1 ]]; then
    if [[ ! "$SYSTEMD_VERSION" =~ ^([0-9]+) ]] || (( BASH_REMATCH[1] < 247 )); then
      echo '--load-settings-credential 需要 systemd 247 或更高版本' >&2
      exit 1
    fi
    if [[ ! -f /etc/today-blog/settings.keys || -L /etc/today-blog/settings.keys ]] ||
        [[ $(stat -c '%u:%a' -- /etc/today-blog/settings.keys) != 0:600 ]]; then
      echo '请先将站点密钥放在 /etc/today-blog/settings.keys（root 所有，权限 0600）' >&2
      exit 1
    fi
  fi
  if [[ -e "$ROOT/run/blog-api.pid" || -L "$ROOT/run/blog-api.pid" ]]; then
    echo '请先用原来的直接进程模式执行 today-blog stop，再切换到 systemd' >&2
    exit 1
  fi
elif [[ -x /usr/bin/systemctl ]]; then
  SERVICE_STATE=$(/usr/bin/systemctl --system show -p ActiveState --value today-blog.service 2>/dev/null || true)
  case "$SERVICE_STATE" in
    active|activating|reloading|deactivating|refreshing)
      echo '请先停止 today-blog.service，再切换到直接进程模式' >&2
      exit 1
      ;;
  esac
  if /usr/bin/systemctl --system is-enabled --quiet today-blog.service 2>/dev/null; then
    echo '请先禁用 today-blog.service 的开机自启，再切换到直接进程模式' >&2
    exit 1
  fi
fi
id today >/dev/null 2>&1 || useradd --system --home "$DATA_ROOT" --shell /usr/sbin/nologin today
install -d -m 755 "$ROOT/releases" /etc/today-blog /usr/local/lib/today-blog
# 运行时数据统一放在 DATA_ROOT 下；配置、发行版本和运维入口留在各自的安全位置。
install -d -m 755 "$DATA_ROOT" "$DATA_ROOT/backups" "$DATA_ROOT/backups/db" \
  "$DATA_ROOT/upgrade" "$DATA_ROOT/logs"
install -d -m 755 -o root -g root "$DATA_ROOT/tmp" "$DATA_ROOT/backups/jobs"
install -d -m 700 -o root -g root "$DATA_ROOT/backups/site"
install -d -m 700 -o today -g today "$STATE/packages" "$DATA_ROOT/tmp/files"
install -d -m 755 -o today -g today "$DATA_ROOT/data" "$DATA_ROOT/data/upload"
touch "$DATA_ROOT/data/.keep"
chown today:today "$DATA_ROOT/data/.keep"
# 数据根目录供 CLI 和启动脚本读取，避免同一组路径在多处硬编码。
printf '%s\n' "$DATA_ROOT" | install -m 644 /dev/stdin "$DATA_ROOT_FILE"
touch "$STATE/updater.log"
chmod 600 "$STATE/updater.log"
install -m 644 "$2" /usr/local/lib/today-blog/cli.jar
# 首次包校验文件完整性后安装；包必须来自可信渠道，不运行包内的任何 root 脚本。
WORK=''
SUDOERS=''
trap '[[ -z "$WORK" ]] || rm -rf -- "$WORK"; [[ -z "$SUDOERS" ]] || rm -f -- "$SUDOERS"' EXIT
if [[ $1 != --runtime-only ]]; then
  WORK="$(mktemp -d "$ROOT/releases/.initial-XXXXXX")"
  cp "$1" "$WORK/package.zip"
  TODAY_BLOG_RUNTIME_DIR="$DATA_ROOT" /usr/bin/java -jar /usr/local/lib/today-blog/cli.jar \
    prepare-release "$WORK/package.zip" "$WORK/release"
  [[ -f "$WORK/release/release.properties" ]] || exit 1
  chmod -R a+rX "$WORK/release"
  INITIAL="initial-$(date -u +%Y%m%d%H%M%S)"
  mv "$WORK/release" "$ROOT/releases/$INITIAL"
  ln -s "$ROOT/releases/$INITIAL" "$ROOT/current"
fi
cat > /usr/local/lib/today-blog/launch-api <<'EOF'
#!/bin/bash
set -euo pipefail
exec /usr/bin/setsid /usr/bin/setpriv --reuid=today --regid=today --init-groups \
  /usr/local/lib/today-blog/start-api "$1"
EOF
cat > /usr/local/lib/today-blog/start-api <<'EOF'
#!/bin/bash
set -euo pipefail
DATA_ROOT=$(/usr/bin/cat /etc/today-blog/data-root 2>/dev/null || echo /var/lib/today-blog)
readonly DATA_ROOT
# direct 模式的安装目录由 CLI 传入，避免被应用环境文件覆盖。
install_dir=${TODAY_BLOG_INSTALL_DIR:-${BLOG_INSTALL_PATH:-/opt/today-blog}}
export HOME="$DATA_ROOT/data" USER=today LOGNAME=today
export JAVA_OPTS=-Dinfra.profiles.active=prod
if [[ -r /etc/today-blog/today-blog.env ]]; then
  set -a
  source /etc/today-blog/today-blog.env
  set +a
fi
if [[ $# == 1 ]]; then
  executable=$1
  release_dir=${executable%/api/bin/blog-api}
else
  install_dir=/opt/today-blog
  release_dir=$(/usr/bin/readlink -e "$install_dir/current")
  [[ ${release_dir%/*} == "$install_dir/releases" ]]
  executable="$release_dir/api/bin/blog-api"
fi
export TODAY_BLOG_INSTALL_DIR="$install_dir"
export TODAY_BLOG_RELEASE_DIR="$release_dir"
layout_file="${executable%/*}/data-root-layout"
if [[ -f "$layout_file" ]] && grep -q '^TODAY_BLOG_RUNTIME_DIR ' "$layout_file"; then
  unset BLOG_DATA_ROOT TODAY_BLOG_DATA
  export TODAY_BLOG_RUNTIME_DIR="$DATA_ROOT"
elif [[ -f "$layout_file" ]]; then
  unset BLOG_DATA_ROOT
  export TODAY_BLOG_DATA="$DATA_ROOT"
else
  # 旧发行版仅在启动边界转换变量；两个值仍来自同一个已安装的数据根目录。
  export BLOG_DATA_ROOT="$DATA_ROOT"
  export TODAY_BLOG_DATA="$DATA_ROOT/data"
fi
# 旧发行包的健康检查、升级和备份仍读取 BLOG_*。
if [[ ! -f "$layout_file" ]] || ! grep -qx 'environment=TODAY_BLOG' "$layout_file"; then
  export_legacy_override() {
    if [[ $2 =~ [^[:space:]] ]]; then
      export "$1=$2"
    fi
  }
  export BLOG_INSTALL_PATH="$TODAY_BLOG_INSTALL_DIR"
  export BLOG_RELEASE_PATH="$TODAY_BLOG_RELEASE_DIR"
  export_legacy_override BLOG_UPGRADE_CONFIG "${TODAY_BLOG_UPGRADE_CONFIG_FILE:-}"
  export_legacy_override BLOG_MAPPING_ROOTS "${TODAY_BLOG_RELEASE_MAPPING_ROOTS_FILE:-}"
  export_legacy_override BLOG_UPDATER_COMMAND "${TODAY_BLOG_UPDATER_EXECUTABLE:-}"
fi
exec "$executable"
EOF
cat > /usr/local/bin/today-blog <<'EOF'
#!/bin/bash
set -euo pipefail
if [[ $# != 0 && $1 != --help && $EUID != 0 ]]; then
  echo '请以 root 执行运维命令' >&2
  exit 2
fi
umask 022
DATA_ROOT=$(/usr/bin/cat /etc/today-blog/data-root 2>/dev/null || echo /var/lib/today-blog)
export TODAY_BLOG_RUNTIME_DIR="$DATA_ROOT"
export TODAY_BLOG_SERVICE_MANAGER=direct
if [[ -f /etc/today-blog/service-manager ]]; then
  TODAY_BLOG_SERVICE_MANAGER=$(/usr/bin/cat /etc/today-blog/service-manager)
fi
exec /usr/bin/java -jar /usr/local/lib/today-blog/cli.jar "$@"
EOF
cat > /usr/local/lib/today-blog/updater <<'EOF'
#!/bin/bash
set -euo pipefail
[[ $EUID == 0 && $# == 1 && $1 =~ ^[1-9][0-9]{0,18}$ ]] || exit 2
cd /usr/local/lib/today-blog
DATA_ROOT=$(/usr/bin/cat /etc/today-blog/data-root 2>/dev/null || echo /var/lib/today-blog)
if [[ -f /etc/today-blog/service-manager && $(/usr/bin/cat /etc/today-blog/service-manager) == systemd ]]; then
  # 等待 oneshot 退出，API 才能判断升级器是否在接管任务前失败。
  exec /usr/bin/systemctl --system --no-pager start "today-blog-updater@$1.service" >>"$DATA_ROOT/upgrade/updater.log" 2>&1
fi
exec /usr/local/bin/today-blog upgrade --task-id "$1" >>"$DATA_ROOT/upgrade/updater.log" 2>&1
EOF
cat > /usr/local/lib/today-blog/today-updater <<'EOF'
#!/bin/bash
set -euo pipefail
[[ $# == 1 && $1 =~ ^[1-9][0-9]{0,18}$ ]] || exit 2
exec /usr/bin/sudo -n -- /usr/local/lib/today-blog/updater "$1"
EOF
chmod 755 /usr/local/lib/today-blog/{launch-api,start-api,updater,today-updater} /usr/local/bin/today-blog
SYSTEMD_AVAILABLE=0
if /usr/bin/systemctl --system show --property=Version --value >/dev/null 2>&1; then
  SYSTEMD_AVAILABLE=1
fi
if [[ "$MODE" == systemd || ( "$MODE" == direct && "$SYSTEMD_AVAILABLE" == 1 ) ]]; then
  cat > /etc/systemd/system/today-blog.service <<EOF
[Unit]
Description=TODAY Blog API
Wants=network-online.target
After=network-online.target

[Service]
Type=exec
User=today
Group=today
WorkingDirectory=$DATA_ROOT
ExecCondition=/usr/bin/grep -qx systemd /etc/today-blog/service-manager
ExecStart=/usr/local/lib/today-blog/start-api
Restart=on-failure
RestartSec=5s
TimeoutStopSec=30s
PrivateTmp=true

[Install]
WantedBy=multi-user.target
EOF
  if [[ "$LOAD_SETTINGS_CREDENTIAL" == 1 ]]; then
    install -d -m 755 /etc/systemd/system/today-blog.service.d
    install -m 644 /dev/stdin /etc/systemd/system/today-blog.service.d/50-settings-credential.conf <<'EOF'
[Service]
LoadCredential=settings.keys:/etc/today-blog/settings.keys
EOF
  fi
  cat > /etc/systemd/system/today-blog-updater@.service <<'EOF'
[Unit]
Description=TODAY Blog upgrade task %i

[Service]
Type=oneshot
WorkingDirectory=/usr/local/lib/today-blog
ExecCondition=/usr/bin/grep -qx systemd /etc/today-blog/service-manager
ExecStart=/usr/local/bin/today-blog upgrade --task-id %i
TimeoutStartSec=2h
PrivateTmp=true
EOF
  cat > /usr/local/lib/today-blog/backup-submit <<'EOF'
#!/bin/bash
set -euo pipefail
PATTERN='^[0-9a-f]{32}_[A-Z-]{1,80}_[01]$'
[[ $EUID == 0 && $# == 1 ]] || exit 2
DATA_ROOT=$(/usr/bin/cat /etc/today-blog/data-root)
STATUS=$DATA_ROOT/backups/jobs
# 任务目录及其父目录必须由 root 控制，拒绝符号链接和非 root 可写的目录。
[[ $(/usr/bin/realpath -e -- "$STATUS") == "$STATUS" ]] || exit 2
directory=$STATUS
while :; do
  [[ -d "$directory" ]] || exit 2
  read -r owner permissions < <(/usr/bin/stat -c '%u %a' -- "$directory")
  [[ $owner == 0 ]] && (( (8#$permissions & 022) == 0 )) || exit 2
  [[ $directory == / ]] && break
  directory=${directory%/*}
  directory=${directory:-/}
done
if [[ $1 == --run ]]; then
  IFS= read -r job < "$STATUS/.pending"
  /usr/bin/rm -- "$STATUS/.pending"
  [[ $job =~ $PATTERN ]] || exit 2
  exec /usr/local/bin/today-blog backup-site --job "$job"
fi
[[ $1 =~ $PATTERN ]] || exit 2
[[ $(/usr/bin/cat /etc/today-blog/service-manager) == systemd ]] || exit 2
[[ -f /etc/today-blog/backup-console.properties ]] || exit 2
umask 077
# 仅序列化后台提交，不能代替 Java 对采集窗口的升级锁。
exec 9>"$STATUS/.submit.lock"
/usr/bin/flock -n 9 || exit 3
state=$(/usr/bin/systemctl --system show -p ActiveState -p Job today-blog-backup-console.service)
[[ $'\n'"$state"$'\n' == *$'\nJob=\n'* ]] || exit 3
[[ $'\n'"$state"$'\n' == *$'\nActiveState=inactive\n'* || $'\n'"$state"$'\n' == *$'\nActiveState=failed\n'* ]] || exit 3
IFS=_ read -r id types offsite <<< "$1"
record="$STATUS/$id.properties"
[[ ! -e $record ]] || exit 2
started=$(/usr/bin/date -u +%Y-%m-%dT%H:%M:%SZ)
if [[ $offsite == 1 ]]; then
  upload=true
else
  upload=false
fi
tmp=$(/usr/bin/mktemp "$STATUS/.submit-XXXXXXXX")
trap '/usr/bin/rm -f -- "$tmp"' EXIT
printf 'id=%s\ntypes=%s\noffsite=%s\ncreatedAt=%s\nstatus=STARTING\n' \
  "$id" "${types//-/,}" "$upload" "$started" > "$tmp"
/usr/bin/chmod 644 "$tmp"
/usr/bin/mv -- "$tmp" "$record"
printf '%s\n' "$1" > "$STATUS/.pending"
if ! /usr/bin/systemctl --system --no-block start today-blog-backup-console.service; then
  /usr/bin/rm -f -- "$STATUS/.pending" "$record"
  exit 2
fi
EOF
  chmod 755 /usr/local/lib/today-blog/backup-submit
  cat > /etc/systemd/system/today-blog-backup-console.service <<'EOF'
[Unit]
Description=TODAY Blog console backup

[Service]
Type=oneshot
ExecCondition=/usr/bin/grep -qx systemd /etc/today-blog/service-manager
ExecStart=/usr/local/lib/today-blog/backup-submit --run
TimeoutStartSec=5h
UMask=0077
PrivateTmp=true
EOF
  /usr/bin/systemctl daemon-reload
fi
# 同一个 root 配置供终端 CLI 和后台任务选择服务管理方式，不从 API 继承。
printf '%s\n' "$MODE" | install -m 644 /dev/stdin "$MODE_FILE"
# sudo >= 1.9.10 支持参数正则；固定命令与任务 ID，不允许任意路径或 shell。
SUDOERS="$(mktemp)"
cat > "$SUDOERS" <<'EOF'
today ALL=(root) NOPASSWD: NOSETENV: /usr/local/lib/today-blog/updater ^[1-9][0-9]{0,18}$
EOF
if [[ "$MODE" == systemd ]]; then
  echo 'today ALL=(root) NOPASSWD: NOSETENV: /usr/local/lib/today-blog/backup-submit ^[0-9a-f]{32}_[A-Z-]{1,80}_[01]$' >> "$SUDOERS"
fi
visudo -cf "$SUDOERS"
install -m 440 "$SUDOERS" /etc/sudoers.d/today-blog-upgrade
if [[ "$MODE" == systemd ]]; then
  echo 'systemd 模式：API 日志使用 journalctl -u today-blog.service；如需开机自启，配置完成后执行 systemctl enable today-blog.service'
fi
echo '安装完成。配置 /etc/today-blog/today-blog.env、数据库和反向代理后，执行 sudo today-blog install --wizard'
echo "运行时数据根目录: $DATA_ROOT（可通过 TODAY_BLOG_RUNTIME_DIR 指定，使用 today-blog data --help 管理）"
echo '向导完成后执行 sudo today-blog start；也可以直接编辑配置文件后跳过向导。'
