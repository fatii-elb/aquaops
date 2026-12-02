#!/bin/bash
docker logs -f modsec-proxy-modsec-proxy-1 2>&1 | while IFS= read -r line; do
  # On échappe les guillemets pour que ce soit du JSON valide
  escaped_line=$(echo "$line" | sed 's/\\/\\\\/g; s/"/\\"/g')
  echo "{\"timestamp\":\"$(date -u +%Y-%m-%dT%H:%M:%SZ)\",\"service\":\"modsecurity\",\"log\":\"$escaped_line\"}" >> /var/log/aquaops/modsecurity/modsec_audit.log
done
