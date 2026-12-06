package ma.aquaops.notifications.center;

import java.util.List;

/** Page de resultats (format stable, independant de Spring Data). */
public record NotificationPage(List<NotificationDto> content, int page, int size, long totalElements, int totalPages) {
}
