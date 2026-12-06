#!/bin/bash
# Test uniquement : copie les événements Keycloak (docker logs) vers /var/log/aquaops/keycloak.log
docker logs -f --since 0s aquaops-test-keycloak-1 2>&1 | grep --line-buffered "org.keycloak.events" >> /var/log/aquaops/keycloak.log
