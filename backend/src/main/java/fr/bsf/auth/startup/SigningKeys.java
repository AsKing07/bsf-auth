package fr.bsf.auth.startup;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.converter.RsaKeyConverters;

/**
 * La clé qui signe les jetons (ADR-003). Elle vient d'un fichier hors du dépôt : un jeton reste valable après un
 * redémarrage. Sur un poste de développement seulement, une clé temporaire la remplace si aucun fichier n'est donné.
 *
 * <p>Ni la clé ni le contenu du fichier n'apparaissent jamais dans un message ou un journal.
 */
public final class SigningKeys {

    private static final Logger LOG = LoggerFactory.getLogger(SigningKeys.class);

    private static final int MIN_BITS = 2048;

    private static final String HOW_TO =
            "Créer une clé (docs/configuration.md, « Clé de signature »), et donner son chemin complet dans "
                    + "JWT_SIGNING_KEY_PATH.";

    private SigningKeys() {}

    /** @param development vrai si les comptes fictifs sont activés, ce qui n'arrive que sur un poste (D-104) */
    public static RSAKey load(String path, boolean development) {
        if (!path.isBlank()) {
            return fromFile(path.trim());
        }
        if (!development) {
            throw new StartupRefusedException(
                    "JWT_SIGNING_KEY_PATH est vide : sans clé stable, chaque redémarrage annulerait tous les jetons.",
                    HOW_TO + " Sur un poste de développement, remplir plutôt BSF_DEV_PASSWORD : une clé temporaire "
                            + "suffit alors.");
        }
        LOG.warn("JWT_SIGNING_KEY_PATH est vide : clé de signature temporaire. Les jetons émis ne seront plus "
                + "valables après un redémarrage.");
        try {
            return new RSAKeyGenerator(MIN_BITS).keyIDFromThumbprint(true).generate();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Génération de la clé de signature impossible", ex);
        }
    }

    private static RSAKey fromFile(String path) {
        RSAPrivateCrtKey privateKey = read(path);
        if (privateKey.getModulus().bitLength() < MIN_BITS) {
            throw new StartupRefusedException(
                    "La clé de JWT_SIGNING_KEY_PATH fait moins de " + MIN_BITS + " bits : trop courte.", HOW_TO);
        }
        try {
            RSAPublicKey publicKey = (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            // Même clé, même identifiant (kid) : les autres produits la reconnaissent après un redémarrage.
            return new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyIDFromThumbprint()
                    .build();
        } catch (GeneralSecurityException | JOSEException ex) {
            throw new IllegalStateException("Clé publique impossible à calculer", ex);
        }
    }

    private static RSAPrivateCrtKey read(String path) {
        try (InputStream file = Files.newInputStream(Path.of(path))) {
            if (RsaKeyConverters.pkcs8().convert(file) instanceof RSAPrivateCrtKey key) {
                return key;
            }
        } catch (IOException | InvalidPathException ex) {
            throw new StartupRefusedException(
                    "Le fichier de JWT_SIGNING_KEY_PATH est introuvable ou illisible.", HOW_TO);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            // Mauvais format : l'exception d'origine pourrait citer le contenu, elle n'est pas reprise.
        }
        throw new StartupRefusedException(
                "Le fichier de JWT_SIGNING_KEY_PATH n'est pas une clé privée RSA au format PKCS#8 "
                        + "(« BEGIN PRIVATE KEY »).",
                HOW_TO);
    }
}
