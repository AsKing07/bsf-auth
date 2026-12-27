package fr.bsf.auth.account;

/** Longueur d'un mot de passe : 12 à 128 caractères. <strong>Provisoire</strong>, hypothèse de la maquette. */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    public static boolean accepts(String password) {
        int length = password.codePointCount(0, password.length());
        return length >= MIN_LENGTH && length <= MAX_LENGTH;
    }
}
