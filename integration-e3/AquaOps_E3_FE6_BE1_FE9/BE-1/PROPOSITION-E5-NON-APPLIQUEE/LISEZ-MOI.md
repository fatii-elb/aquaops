# Proposition pour E5 : infrastructure du detection-service (NON appliquée)

Ces modifications touchent des fichiers d'infrastructure appartenant à E5. **Elles ne sont pas incluses dans `BE-1.patch`** et ne doivent être appliquées qu'avec l'accord d'E5.

`E5-infra-proposition.patch` modifie :
- `deploy/postgres-init/01-bases.sql` : création de la base `aquaops_detection` ;
- `deploy/integration/postgres-init/01-databases.sh` : même ajout pour la pile d'intégration ;
- `deploy/test/compose.yml` et `deploy/integration/docker-compose.integration.yml` : identifiants de base, `DETECTION_DB_URL`, `KEYCLOAK_ISSUER_URI` et dépendances de démarrage pour le service detection ;
- `.env.example` : `DETECTION_DB_URL`.

Points d'attention :
- Les scripts d'initialisation PostgreSQL ne s'exécutent que sur un **volume vide**. Sur un environnement existant, ne pas supprimer le volume : créer la base à la main (`CREATE DATABASE aquaops_detection OWNER aquaops;`).
- Le patch n'a pas été exécuté sur la VM : à tester par E5. La CI (`ci.yml`) n'est pas à modifier : les tests de detection utilisent H2.
