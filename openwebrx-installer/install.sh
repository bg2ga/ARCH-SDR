#!/bin/bash
set -Eeuo pipefail

VERSION="1.0.1"
BASE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HTDOCS="/usr/lib/python3/dist-packages/htdocs"
WEB_USER="${ARCH_USER:-admin}"
WEB_PASSWORD="${ARCH_PASSWORD:-}"
RECEIVER_NAME="${ARCH_RECEIVER_NAME:-ARCH-Web-SDR}"
RECEIVER_LOCATION="${ARCH_RECEIVER_LOCATION:-本地接收站}"
RECEIVER_COUNTRY="${ARCH_RECEIVER_COUNTRY:-CN}"
GENERATED_PASSWORD=0

info() { printf '\n\033[1;36m[ARCH]\033[0m %s\n' "$*"; }
warn() { printf '\n\033[1;33m[警告]\033[0m %s\n' "$*"; }
die() { printf '\n\033[1;31m[错误]\033[0m %s\n' "$*" >&2; exit 1; }

if [[ ${EUID:-$(id -u)} -ne 0 ]]; then
    die "请使用 root 运行，例如：curl ... | sudo bash"
fi
if [[ ! "$WEB_USER" =~ ^[A-Za-z0-9_.-]{1,32}$ ]]; then
    die "ARCH_USER 格式不正确"
fi
if [[ -n "$WEB_PASSWORD" && ${#WEB_PASSWORD} -lt 6 ]]; then
    die "ARCH_PASSWORD 至少需要 6 个字符"
fi

cd "$BASE_DIR"
[[ -f checksums.sha256 ]] || die "缺少 checksums.sha256"
sha256sum -c checksums.sha256 --quiet
info "安装包完整性校验通过，ARCH OpenWebRX $VERSION"

source /etc/os-release
case "${VERSION_CODENAME:-}" in
    bookworm|trixie) ;;
    *) die "只支持 Debian 12 Bookworm 或 Debian 13 Trixie，当前：${PRETTY_NAME:-未知}" ;;
esac
[[ "$(uname -m)" == "aarch64" ]] || die "此发行包只支持 Raspberry Pi OS 64 位 aarch64"

if [[ "${ARCH_DRY_RUN:-0}" == "1" ]]; then
    info "DRY RUN 成功：系统、架构和安装包校验通过"
    info "系统：$PRETTY_NAME；代码：$VERSION_CODENAME；架构：$(uname -m)"
    info "将安装 OpenWebRX 1.2.125-ARCH、ARCH-SDR Gateway、Nginx 和中文界面"
    exit 0
fi

export DEBIAN_FRONTEND=noninteractive
info "安装基础依赖并添加 OpenWebRX+ 软件源"
apt-get update
apt-get install -y ca-certificates curl gnupg nginx apache2-utils ffmpeg python3-aiohttp jq openssl
install -d -m 0755 /etc/apt/keyrings
install -m 0644 "$BASE_DIR/payload/openwebrx-plus.gpg" /etc/apt/keyrings/openwebrx-plus.gpg
printf 'deb [signed-by=/etc/apt/keyrings/openwebrx-plus.gpg] https://luarvique.github.io/ppa/%s ./\n' \
    "$VERSION_CODENAME" > /etc/apt/sources.list.d/openwebrx-plus.list
apt-get update

info "安装已验证的 OpenWebRX 1.2.125 ARCH 应用包"
apt-get install -y --allow-downgrades "$BASE_DIR/payload/openwebrx_1.2.125_all.deb"
apt-mark hold openwebrx >/dev/null

info "安装 FT8、APRS、数字语音和音频依赖"
for pkg in wsjtx direwolf aprs-symbols lame python3-digiham codecserver csdr-skimmer; do
    apt-get install -y "$pkg" || warn "可选依赖 $pkg 安装失败，主接收功能仍可继续"
done
if apt-cache show soapysdr-module-sdrplay3 >/dev/null 2>&1; then
    apt-get install -y soapysdr-module-sdrplay3 || warn "SDRplay Soapy 模块安装失败"
fi
info "安装 ARCH 中文界面、模式目录和自定义解码插件"
tar -xzf "$BASE_DIR/payload/arch-openwebrx-ui-overlay.tar.gz" -C "$HTDOCS"
chown -R root:root "$HTDOCS/plugins/receiver/zh_cn" \
    "$HTDOCS/plugins/receiver/autoband" \
    "$HTDOCS/plugins/receiver/freqwheel" \
    "$HTDOCS/plugins/receiver/gaincontrol" \
    "$HTDOCS/plugins/receiver/modecatalog"
chmod 0644 "$HTDOCS/plugins/receiver/init.js" "$HTDOCS/artemis-signals.json" "$HTDOCS/talkgroups.json"

info "配置 OpenWebRX"
if [[ -f /etc/openwebrx/openwebrx.conf ]]; then
    cp -a /etc/openwebrx/openwebrx.conf "/etc/openwebrx/openwebrx.conf.bak-arch-$(date +%Y%m%d-%H%M%S)"
fi
install -m 0644 "$BASE_DIR/templates/openwebrx.conf" /etc/openwebrx/openwebrx.conf

install -d -m 0755 -o openwebrx -g openwebrx /var/lib/openwebrx
SETTINGS="/var/lib/openwebrx/settings.json"
if [[ -s "$SETTINGS" ]] && grep -q '"sdrs"' "$SETTINGS" && [[ "${ARCH_REPLACE_SETTINGS:-0}" != "1" ]]; then
    cp -a "$SETTINGS" "/var/lib/openwebrx/settings.json.bak-arch-$(date +%Y%m%d-%H%M%S)"
    info "检测到已有接收机设置，保留现有 settings.json"
else
    tmp_settings="$(mktemp)"
    jq --arg name "$RECEIVER_NAME" \
       --arg location "$RECEIVER_LOCATION" \
       --arg country "$RECEIVER_COUNTRY" \
       '.receiver_name=$name | .receiver_location=$location | .receiver_country=$country' \
       "$BASE_DIR/templates/settings.template.json" > "$tmp_settings"
    install -m 0644 -o openwebrx -g openwebrx "$tmp_settings" "$SETTINGS"
    rm -f "$tmp_settings"
    info "已安装 53 个 ARCH 接收频道配置，SDRplay 自动选择第一台设备"
fi

info "安装 ARCH-SDR 控制网关"
install -d -m 0755 /opt/arch-sdr-gateway
install -m 0755 "$BASE_DIR/payload/gateway/arch_sdr_gateway.py" /opt/arch-sdr-gateway/arch_sdr_gateway.py
install -m 0644 "$BASE_DIR/payload/gateway/presets.json" /opt/arch-sdr-gateway/presets.json
install -m 0644 "$BASE_DIR/payload/gateway/tone_decoder.py" /opt/arch-sdr-gateway/tone_decoder.py
install -m 0644 "$BASE_DIR/payload/systemd/arch-sdr-gateway.service" /etc/systemd/system/arch-sdr-gateway.service

info "配置 Nginx、局域网免密和公网 Basic Auth"
EXISTING_USER=""
if [[ -f /etc/nginx/arch-sdr.htpasswd ]]; then
    EXISTING_USER="$(cut -d: -f1 /etc/nginx/arch-sdr.htpasswd)"
    if [[ -z "${ARCH_USER:-}" && -n "$EXISTING_USER" ]]; then
        WEB_USER="$EXISTING_USER"
    fi
fi
if [[ -n "${ARCH_USER:-}" && -n "$EXISTING_USER" && "$ARCH_USER" != "$EXISTING_USER" && -z "${ARCH_PASSWORD:-}" ]]; then
    die "修改用户名时请同时设置 ARCH_PASSWORD"
fi
install -m 0644 "$BASE_DIR/templates/nginx-arch-sdr.conf" /etc/nginx/sites-available/arch-sdr
ln -sfn /etc/nginx/sites-available/arch-sdr /etc/nginx/sites-enabled/arch-sdr
if [[ ! -f /etc/nginx/arch-sdr.htpasswd || -n "${ARCH_PASSWORD:-}" ]]; then
    if [[ -z "$WEB_PASSWORD" ]]; then
        WEB_PASSWORD="$(openssl rand -hex 12)"
        GENERATED_PASSWORD=1
    fi
    htpasswd -bc /etc/nginx/arch-sdr.htpasswd "$WEB_USER" "$WEB_PASSWORD" >/dev/null
    chown root:www-data /etc/nginx/arch-sdr.htpasswd
    chmod 0640 /etc/nginx/arch-sdr.htpasswd
else
    info "保留已有 Nginx 用户名和密码"
fi
nginx -t

info "配置 SDRplay API 守护（检测到官方 API 时启用）"
if [[ -f /usr/local/lib/libsdrplay_api.so.3 && -x /opt/sdrplay_api/sdrplay_apiService ]]; then
    install -m 0755 "$BASE_DIR/payload/sdrplay/sdrplay-watchdog.sh" /usr/local/sbin/sdrplay-watchdog.sh
    install -m 0644 "$BASE_DIR/payload/sdrplay/sdrplay-watchdog.service" /etc/systemd/system/sdrplay-watchdog.service
    install -m 0644 "$BASE_DIR/payload/sdrplay/sdrplay-watchdog.timer" /etc/systemd/system/sdrplay-watchdog.timer
    install -d -m 0755 /etc/systemd/system/sdrplay.service.d
    install -m 0644 "$BASE_DIR/payload/sdrplay/wait-for-rsp1.conf" /etc/systemd/system/sdrplay.service.d/wait-for-rsp1.conf
    install -d -m 0755 /etc/systemd/system/openwebrx.service.d
    install -m 0644 "$BASE_DIR/payload/systemd/openwebrx-fast-stop.conf" /etc/systemd/system/openwebrx.service.d/arch-fast-stop.conf
    systemctl daemon-reload
    systemctl enable sdrplay.service >/dev/null 2>&1 || true
    systemctl enable --now sdrplay-watchdog.timer >/dev/null 2>&1 || true
    systemctl restart sdrplay.service || warn "SDRplay 服务重启失败，请运行 arch-openwebrx-doctor"
else
    warn "未检测到 SDRplay API v3。网页和网关已安装，但连接 RSP1 前必须先安装官方 SDRplay API。"
    warn "下载地址：https://www.sdrplay.com/downloads/  （选择 Linux ARM64 / API v3.15 或更新）"
fi

info "安装维护工具和本机重应用副本"
install -d -m 0755 /opt/arch-openwebrx
if [[ "$BASE_DIR" != "/opt/arch-openwebrx" ]]; then
    cp -a "$BASE_DIR/." /opt/arch-openwebrx/
fi
install -m 0755 "$BASE_DIR/tools/arch-openwebrx-doctor" /usr/local/sbin/arch-openwebrx-doctor
ln -sfn /opt/arch-openwebrx/install.sh /usr/local/sbin/arch-openwebrx-reapply

info "启用并重启服务"
systemctl daemon-reload
systemctl enable openwebrx.service arch-sdr-gateway.service nginx.service >/dev/null
systemctl restart openwebrx.service
sleep 3
systemctl restart arch-sdr-gateway.service
systemctl restart nginx.service

info "执行本机健康检查"
for i in $(seq 1 20); do
    if curl -fsS --max-time 2 http://127.0.0.1:8075/ >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
curl -fsS --max-time 5 http://127.0.0.1:8099/arch-sdr/health || warn "ARCH-SDR 网关健康检查失败"
printf '\n'
curl -fsS --max-time 5 http://127.0.0.1:8073/ >/dev/null || warn "8073 网页入口检查失败"
systemctl is-active --quiet openwebrx || warn "openwebrx 服务未运行"
systemctl is-active --quiet arch-sdr-gateway || warn "arch-sdr-gateway 服务未运行"
systemctl is-active --quiet nginx || warn "nginx 服务未运行"

IP_ADDR="$(hostname -I 2>/dev/null | awk '{print $1}')"
[[ -n "$IP_ADDR" ]] || IP_ADDR="树莓派IP"
printf '\n============================================================\n'
printf ' ARCH OpenWebRX 安装完成\n'
printf ' 版本             : %s\n' "$VERSION"
printf ' 本机网页         : http://%s:8073/\n' "$IP_ADDR"
printf ' APP 控制接口     : http://%s:8073/arch-sdr/\n' "$IP_ADDR"
printf ' 用户名           : %s\n' "$WEB_USER"
if [[ $GENERATED_PASSWORD -eq 1 ]]; then
    umask 077
    {
        printf 'ARCH OpenWebRX %s\n' "$VERSION"
        printf 'URL=http://%s:8073/\n' "$IP_ADDR"
        printf 'USER=%s\n' "$WEB_USER"
        printf 'PASSWORD=%s\n' "$WEB_PASSWORD"
    } > /root/.arch-openwebrx-credentials
    printf ' 密码             : %s\n' "$WEB_PASSWORD"
    printf ' 凭据文件         : /root/.arch-openwebrx-credentials（仅 root 可读）\n'
elif [[ -n "${ARCH_PASSWORD:-}" ]]; then
    printf ' 密码             : 已按 ARCH_PASSWORD 设置\n'
else
    printf ' 密码             : 保留原有 Nginx 密码\n'
fi
printf ' 维护检查         : sudo arch-openwebrx-doctor\n'
printf ' 重新应用 ARCH 层 : sudo arch-openwebrx-reapply\n'
printf '============================================================\n'
printf '\n局域网访问默认免密码；公网和 APP 访问需要上面的用户名密码。\n'
printf '外网使用建议通过 HTTPS 反向代理或 VPN，不要直接裸暴露 8073。\n'
if [[ ! -f /usr/local/lib/libsdrplay_api.so.3 ]]; then
    printf '\n下一步：先安装官方 SDRplay API v3，再运行 sudo arch-openwebrx-reapply && sudo arch-openwebrx-doctor。\n'
fi

