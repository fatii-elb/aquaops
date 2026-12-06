# Preuve T-13 : API incidents, filtres, tri et pagination

`GET /api/incidents` accepte maintenant les paramètres facultatifs `priority`, `assignee`, `unassigned`, `from`, `to`, `q`, `sort`, `dir`, `page`, `size`. Sans paramètre, la réponse est identique à avant. Le total après filtres est dans l'en-tête `X-Total-Count`.

## Tests

Commande (Docker, sans installer Java) :

    docker run --rm -v <dossier incidents-service>:/app -v aquaops-m2:/root/.m2 -w /app maven:3.9-eclipse-temurin-21 mvn -B -ntp -Dtest='IncidentFilterTest,IncidentServiceSearchTest,IncidentServiceTest,IncidentControllerActorTests,IncidentCommentHistoryControllerTests' test

Résultat : 85 tests, 0 échec, 0 erreur, `BUILD SUCCESS` (dont 10 nouveaux tests : 5 sur les filtres, 5 sur le tri et la pagination).

![Résultat des tests T-13](T-13-tests-filtres.png)
