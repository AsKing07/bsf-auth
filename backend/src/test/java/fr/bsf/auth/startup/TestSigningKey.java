package fr.bsf.auth.startup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** Clé de signature des tests : tirée au hasard à chaque exécution, dans un fichier temporaire. Rien n'est versionné. */
public final class TestSigningKey {

    private static Path file;

    private TestSigningKey() {}

    public static synchronized Path file() {
        if (file == null) {
            file = write(pem(2048));
        }
        return file;
    }

    static String pem(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            byte[] encoded = generator.generateKeyPair().getPrivate().getEncoded();
            return envelope("PRIVATE KEY", Base64.getMimeEncoder().encodeToString(encoded));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Un fichier PEM : le contenu entre ses deux lignes de repère. */
    static String envelope(String label, String content) {
        return "-----BEGIN " + label + "-----\n" + content + "\n-----END " + label + "-----\n";
    }

    static Path write(String content) {
        try {
            Path path = Files.createTempFile("bsf-auth-test", ".pem");
            path.toFile().deleteOnExit();
            return Files.writeString(path, content);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
