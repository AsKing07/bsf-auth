package fr.bsf.auth.startup;

import java.net.URI;

/**
 * L'adresse publique de {@code bsf-auth}, écrite dans chaque jeton (claim {@code iss}). Les autres produits refusent un
 * jeton dont l'émetteur diffère d'un seul caractère : une adresse mal écrite arrête donc le démarrage.
 */
public final class PublicAddress {

    private PublicAddress() {}

    /** @return l'adresse vérifiée, ou {@code null} si elle est vide : chaque requête donne alors la sienne */
    public static String check(String value) {
        String address = value.trim();
        if (address.isEmpty()) {
            return null;
        }
        if (!isOrigin(address)) {
            throw new StartupRefusedException(
                    "BSF_PUBLIC_URL n'est pas une adresse valable : « " + address + " ».",
                    "Donner l'adresse en https, sans barre finale ni chemin, par exemple https://auth.exemple.test. "
                            + "Le http n'est accepté que pour localhost. Sur son poste, laisser vide.");
        }
        return address;
    }

    private static boolean isOrigin(String address) {
        try {
            URI uri = URI.create(address);
            boolean secure = "https".equals(uri.getScheme())
                    || ("http".equals(uri.getScheme()) && "localhost".equals(uri.getHost()));
            // Reconstruire l'adresse écarte d'un coup la barre finale, le chemin, les paramètres et l'identifiant.
            String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
            return secure && address.equals(uri.getScheme() + "://" + uri.getHost() + port);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
