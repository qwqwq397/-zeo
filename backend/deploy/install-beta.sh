#!/bin/bash
# Run from an unpacked /opt/meijian-media/releases/beta-* directory on pai.
set -euo pipefail
release=$(pwd -P)
[[ "$release" == /opt/meijian-media/releases/beta-* && -f app/environment.py ]]
test -f /etc/meijian-media/beta-tls/api.pem
test -x /opt/meijian-media/beta-proxy/dist/usr/sbin/nginx
umask 027
chown -R root:meijian-media "$release"
find "$release" -type d -exec chmod 750 {} +
find "$release" -type f -exec chmod 640 {} +
install -d -o meijian-media -g meijian-media -m 700 /var/lib/meijian-media/beta{,/tmp,/.mpl}
install -m 640 -g meijian-media deploy/beta.env /etc/meijian-media/beta.env
install -m 644 deploy/meijian-{beta,gateway,portraits}.service /etc/systemd/system/
install -d -m 755 /opt/meijian-gateway
install -m 755 /opt/meijian-media/beta-proxy/dist/usr/sbin/nginx /opt/meijian-gateway/nginx
install -m 644 deploy/nginx-beta.conf /opt/meijian-gateway/nginx.conf
ln -sfn "$release" /opt/meijian-media/beta-next
mv -Tf /opt/meijian-media/beta-next /opt/meijian-media/beta-current
systemctl daemon-reload
systemctl restart meijian-beta
curl --silent --show-error --fail --retry 10 --retry-delay 1 --retry-connrefused http://127.0.0.1:18767/health
systemctl restart meijian-gateway
curl --silent --show-error --fail --retry 6 --retry-delay 1 --retry-connrefused --cacert /etc/meijian-media/beta-tls/root.pem --connect-to 47.110.65.253:18443:127.0.0.1:18443 https://47.110.65.253:18443/health
systemctl enable meijian-beta meijian-gateway
systemctl is-active meijian-{beta,gateway,development}
