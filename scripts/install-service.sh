#!/usr/bin/env bash
trap 'log "$RED" "脚本被中断，建议下载脚本再运行"; exit 130' INT TERM
set -euo pipefail

# ========== 颜色定义 ==========
RED='\e[31m'
GREEN='\e[32m'
YELLOW='\e[33m'
BLUE='\e[34m'
CYAN='\e[36m'
NC='\e[0m'

# ========== 变量定义 ==========
SCRIPT_VERSION="v1.2"
LOG_FILE="/opt/atv/log/upgrade.log"
mkdir -p "$(dirname "$LOG_FILE")"
echo "===== 升级日志 $(date '+%F %T') =====" > "$LOG_FILE"

# ========== 打印函数 ==========
log() {
  local COLOR="$1"
  local MSG="$2"
  echo -e "${COLOR}${MSG}${NC}" | tee -a "$LOG_FILE"
}

# ========== 欢迎信息 ==========
log "$CYAN" "=== AList TvBox 一键升级脚本 ${SCRIPT_VERSION} ==="

if ! sudo -v; then
  log "$RED" "需要 sudo 权限才能运行此脚本，请确保已配置。"
  exit 1
fi

FORCE=false
[[ "${1:-}" == "--force" ]] && FORCE=true

# ========== 安装 SQLite3 ==========
check_and_install_sqlite3() {
  if ! command -v sqlite3 &>/dev/null; then
    log "$RED" "SQLite3 未安装，正在自动安装..."

    if [ -f /etc/debian_version ]; then
      sudo apt update && sudo apt install -y sqlite3
    elif [ -f /etc/redhat-release ]; then
      sudo yum install -y sqlite3
    elif [ -f /etc/arch-release ]; then
      sudo pacman -Sy --noconfirm sqlite
    elif [ -f /etc/alpine-release ]; then
      sudo apk add sqlite
    else
      log "$RED" "无法自动安装 SQLite3，请手动安装！"
      exit 1
    fi

    if ! command -v sqlite3 &>/dev/null; then
      log "$RED" "SQLite3 安装失败，请手动安装！"
      exit 1
    else
      log "$GREEN" "SQLite3 安装成功！"
    fi
  fi
}
check_and_install_sqlite3

# ========== 检查运行中容器 ==========
if command -v docker &>/dev/null; then
  running=$(docker ps --format '{{.Names}}' | grep -E '^(xiaoya-tvbox|alist-tvbox)$' || true)
  if [ -n "$running" ] && [ "$FORCE" = false ]; then
    log "$RED" "检测到以下容器正在运行:\n$running\n请先停止这些容器再执行脚本。"
    exit 1
  elif [ -n "$running" ]; then
    log "$YELLOW" "检测到运行中的容器，尝试停止..."
    for name in $running; do
      log "$YELLOW" "Stopping container: $name"
      docker stop "$name"
    done
  fi
fi

# ========== 获取远程版本 ==========
VERSION1=$(curl -fsSL https://d.har01d.cn/app.version.txt)
[ -z "$VERSION1" ] && log "$RED" "获取 AList TvBox 版本失败！" && exit 1

VERSION2=$(curl -fsSL https://d.har01d.cn/alist.version.txt)
[ -z "$VERSION2" ] && log "$RED" "获取 Power AList 版本失败！" && exit 1

# ========== 获取本地版本 ==========
LOCAL_VERSION1="0.0.0"
LOCAL_VERSION2="0.0.0"
APP=atv
GROUP=$(id -gn)
USER=$(id -un)

[ -f /opt/atv/data/app_version ] && LOCAL_VERSION1=$(head -n 1 /opt/atv/data/app_version)
[ -f /opt/atv/alist/data/version ] && LOCAL_VERSION2=$(head -n 1 /opt/atv/alist/data/version)

if [ "$LOCAL_VERSION1" = "$VERSION1" ] && [ "$LOCAL_VERSION2" = "$VERSION2" ]; then
  log "$GREEN" "✅ 当前已是最新版本："
  log "$BLUE" "   AList TvBox: $VERSION1"
  log "$BLUE" "   Power AList: $VERSION2"
  if [ "$FORCE" = true ]; then
    log "$CYAN" "准备启动服务 atv.service..."
    sudo systemctl daemon-reload
    sudo systemctl enable atv.service
    if ! sudo systemctl restart atv.service; then
      log "$RED" "❌ atv.service 启动失败！"
      log "$YELLOW" "查看日志：sudo journalctl -u atv.service -n 50 --no-pager"
      exit 1
    fi
    log "$GREEN" "✅ 服务启动成功"
  fi
  exit 0
fi

log "$CYAN" "当前用户: $USER:$GROUP"

# ========== 创建目录结构 ==========
sudo mkdir -p /opt/atv/{config,scripts,index,log,data/atv,data/backup,www/{cat,pg,zx,tvbox,files},alist/{data,log}}
sudo chown -R ${USER}:${GROUP} /opt/atv

conf=/opt/atv/config/application-production.yaml
if [ ! -f "$conf" ]; then
  sudo tee "$conf" > /dev/null <<EOF
spring:
  datasource:
    url: jdbc:h2:file:/opt/atv/data/data
EOF
fi

# ========== 使用临时目录下载并解压 ==========
TMPDIR=$(mktemp -d)
cd "$TMPDIR"

case "$(uname -m)" in
  x86_64|amd64) ARCH="amd64" ;;
  aarch64|arm64) ARCH="arm64" ;;
  *)
    log "$RED" "不支持的系统架构: $(uname -m)"
    exit 1
    ;;
esac

# ========== GitHub 下载代理(可选) ==========
# 通过环境变量 GH_PROXY 提供镜像前缀,示例: GH_PROXY=https://edgeone.gh-proxy.org
GH_PREFIX=""
if [ -n "${GH_PROXY:-}" ]; then
  case "$GH_PROXY" in
    http://*|https://*) GH_PREFIX="${GH_PROXY%/}/" ;;
    *) GH_PREFIX="https://${GH_PROXY%/}/" ;;
  esac
  log "$YELLOW" "已启用 GitHub 下载代理: ${GH_PREFIX}"
fi

# 注意: 必须用 if 而不是 [ ] && { } — 后者会让 set -e 失效, 下载失败后脚本会继续执行并删除旧程序
if [ "$LOCAL_VERSION1" != "$VERSION1" ]; then
  log "$YELLOW" "升级 AList TvBox: $LOCAL_VERSION1 -> $VERSION1"
  if ! wget "${GH_PREFIX}https://github.com/power721/alist-tvbox/releases/download/${VERSION1}/atv.tar.gz" -O atv.tgz; then
    log "$RED" "AList TvBox ${VERSION1} 下载失败(404 表示该版本未发布服务器版 atv.tar.gz),已中止,旧程序未受影响。"
    exit 1
  fi
  tar xf atv.tgz || { log "$RED" "atv.tar.gz 解压失败,已中止,旧程序未受影响。"; exit 1; }
  [ -s atv ] || { log "$RED" "atv.tar.gz 中缺少 atv 程序,已中止,旧程序未受影响。"; exit 1; }
fi

if [ "$LOCAL_VERSION2" != "$VERSION2" ]; then
  log "$YELLOW" "升级 Power AList: $LOCAL_VERSION2 -> $VERSION2"
  if ! wget "${GH_PREFIX}https://github.com/power721/PowerList/releases/download/${VERSION2}/alist-linux-musl-${ARCH}.tar.gz" -O alist.tgz; then
    log "$RED" "Power AList ${VERSION2} 下载失败,已中止,旧程序未受影响。"
    exit 1
  fi
  tar xf alist.tgz || { log "$RED" "alist.tgz 解压失败,已中止,旧程序未受影响。"; exit 1; }
  [ -s alist ] || { log "$RED" "alist.tgz 中缺少 alist 程序,已中止,旧程序未受影响。"; exit 1; }
fi

# ========== 生成 systemd 服务 ==========
cat <<EOF > atv.service
[Unit]
Description=atv API
After=syslog.target

[Service]
User=${USER}
Group=${GROUP}
Environment="NATIVE=true"
WorkingDirectory=/opt/atv
ExecStart=/opt/atv/atv --spring.profiles.active=standalone,production
Restart=on-failure
RestartSec=5
SuccessExitStatus=143

[Install]
WantedBy=multi-user.target
EOF

sudo mv atv.service /etc/systemd/system/atv.service
sudo systemctl daemon-reload
sudo systemctl stop atv.service || echo ""

# ========== 安装 AList TvBox ==========
# 注意: 不先 rm 旧程序 — install 失败时保留旧程序, 避免服务变 203/EXEC
if [ "$LOCAL_VERSION1" != "$VERSION1" ]; then
  log "$YELLOW" "安装新版本 ATV..."
  sudo install -m 755 -o "$USER" -g "$GROUP" atv /opt/atv/atv
  echo "$VERSION1" > /opt/atv/data/app_version
fi

# ========== 安装 Power AList ==========
if [ "$LOCAL_VERSION2" != "$VERSION2" ]; then
  log "$YELLOW" "安装新版本 AList..."
  sudo install -m 755 -o "$USER" -g "$GROUP" alist /opt/atv/alist/alist
  cd /opt/atv/alist
  ./alist admin > /opt/atv/log/init.log 2>&1 || log "$YELLOW" "alist admin 执行失败,详见 /opt/atv/log/init.log"
  echo "$VERSION2" > /opt/atv/alist/data/version
fi

# ========== 启动服务 ==========
sudo systemctl enable atv.service
sudo systemctl restart atv.service &
sleep 2

if ! sudo systemctl is-active --quiet atv.service; then
  log "$RED" "❌ atv.service 启动失败！"
  log "$YELLOW" "查看日志： sudo journalctl -u atv.service -n 50 --no-pager"
  exit 1
fi

log "$GREEN" "✅ 升级完成！服务已启动。"
log "$CYAN" "👉 请访问：http://localhost:4567"
log "$CYAN" "👉 查看服务状态：sudo systemctl status atv.service"
log "$CYAN" "👉 查看启动日志：sudo journalctl -u atv.service -n 50"
log "$CYAN" "👉 日志文件：$LOG_FILE"

rm -rf "$TMPDIR"
