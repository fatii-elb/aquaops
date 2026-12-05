package ma.aquaops.dashboard.service;

/** Resultat d'un appel a un service : la valeur, ou le message d'erreur si l'appel a echoue. */
public record Fetched<T>(T value, String error) {

    public static <T> Fetched<T> ok(T value) {
        return new Fetched<>(value, null);
    }

    public static <T> Fetched<T> failed(String error) {
        return new Fetched<>(null, error);
    }

    public boolean isOk() {
        return error == null;
    }
}
