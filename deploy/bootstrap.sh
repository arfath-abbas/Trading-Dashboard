#!/usr/bin/env bash
# First-time setup of the shared server (Ubuntu on Oracle Cloud, see docs/SERVER_SETUP.md steps 2, 4, 5):
#   1. opens ports 80 and 443 in the server's own firewall
#   2. adds 4 GB of swap
#   3. updates the system and installs Docker Engine with the compose plugin
# Safe to run again: every step checks whether it is already done.
#
#   sudo bash deploy/bootstrap.sh
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then
  echo "Run this with sudo: sudo bash $0" >&2
  exit 1
fi
RUN_USER="${SUDO_USER:-ubuntu}"
echo "== Server: $(. /etc/os-release && echo "$PRETTY_NAME"), $(uname -m), $(free -m | awk '/Mem:/ {print $2}') MB memory"

echo "== 1/4 Firewall: ports 80 (TCP), 443 (TCP and UDP)"
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y iptables-persistent netfilter-persistent
# Oracle's Ubuntu image ends its INPUT list with a REJECT rule; ours must go before it
add_rule() {
  if iptables -C INPUT "$@" 2>/dev/null; then
    echo "   already open: $*"
  else
    pos="$(iptables -L INPUT --line-numbers -n | awk '/REJECT/ {print $1; exit}')"
    iptables -I INPUT "${pos:-1}" "$@"
    echo "   opened: $* (at position ${pos:-1})"
  fi
}
add_rule -p tcp --dport 80 -m state --state NEW -j ACCEPT
add_rule -p tcp --dport 443 -m state --state NEW -j ACCEPT
add_rule -p udp --dport 443 -j ACCEPT
netfilter-persistent save

echo "== 2/4 Swap: 4 GB safety net"
if swapon --show | grep -q '/swapfile'; then
  echo "   swap already on"
else
  [ -f /swapfile ] || { fallocate -l 4G /swapfile && chmod 600 /swapfile && mkswap /swapfile; }
  swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

echo "== 3/4 System updates"
apt-get upgrade -y

echo "== 4/4 Docker Engine (from Docker's own apt repository)"
if command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1; then
  echo "   Docker already installed: $(docker --version)"
else
  apt-get install -y ca-certificates curl
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  cat > /etc/apt/sources.list.d/docker.sources <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF
  apt-get update -y
  apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
usermod -aG docker "$RUN_USER"
docker run --rm hello-world | head -3

echo
echo "Done. Log out and back in (exit, then ssh again) so '$RUN_USER' can run docker without sudo."
echo "Then continue with step 6 of docs/SERVER_SETUP.md (Caddy)."
