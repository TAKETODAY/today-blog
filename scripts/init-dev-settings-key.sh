#!/usr/bin/env bash
set -euo pipefail

key_file="${TODAY_BLOG_SETTINGS_KEY_FILE:-$HOME/.config/today-blog/settings.keys}"
if [[ "$key_file" != /* ]]; then
  printf '密钥文件必须使用绝对路径。\n' >&2
  exit 1
fi

if [[ -e "$key_file" || -L "$key_file" ]]; then
  if [[ -f "$key_file" && ! -L "$key_file" ]]; then
    printf '继续使用已有开发密钥：%s\n' "$key_file"
    exit 0
  fi
  printf '密钥路径不是普通文件：%s\n' "$key_file" >&2
  exit 1
fi

umask 077
key_dir="$(dirname "$key_file")"
mkdir -p "$key_dir"
key="$(openssl rand -base64 32 | tr '/+' '_-' | tr -d '=\n')"
if [[ ${#key} -ne 43 ]]; then
  printf '无法生成开发密钥。\n' >&2
  exit 1
fi

set -o noclobber
printf 'active=local\nkey.local=%s\n' "$key" > "$key_file"
printf '已创建开发密钥：%s\n' "$key_file"
