#!/bin/sh
set -eu
cp /run/secrets/operator.htpasswd /etc/nginx/.htpasswd
chown nginx:nginx /etc/nginx/.htpasswd
chmod 600 /etc/nginx/.htpasswd
