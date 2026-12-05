package ma.aquaops.notifications.center;

/** Compteurs des indicateurs de la page et de la cloche, pour l'utilisateur courant. */
public record NotificationSummary(long total, long unread, long read, long critical, long criticalUnread, long last24h) {
}
