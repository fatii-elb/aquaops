package ma.aquaops.notifications.center;

import java.util.Set;

/**
 * Utilisateur qui consulte les notifications, tire du jeton Keycloak.
 * Regle de visibilite (proposition a valider avec le PO) : operateur, superviseur et administrateur voient tout ;
 * un technicien ne voit que les notifications d'incidents qui lui sont assignes.
 */
public record Viewer(String userId, String username, Set<String> roles) {

    public static final Set<String> FULL_ACCESS = Set.of("operateur", "superviseur", "administrateur");

    public boolean seesEverything() {
        return roles.stream().anyMatch(FULL_ACCESS::contains);
    }

    public boolean canSee(NotificationEntity n) {
        if ("MANUAL_MESSAGE".equals(n.type)) {
            return userId != null && userId.equals(n.recipientId);
        }
        if ("INTERVENTION_ASSIGNED".equals(n.type)) {
            return roles.contains("technicien") && (n.recipientId != null ? n.recipientId.equals(userId)
                : username != null && username.equals(n.assignedTo));
        }
        return seesEverything() || (username != null && username.equals(n.assignedTo));
    }
}
