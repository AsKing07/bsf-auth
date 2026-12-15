package fr.bsf.auth.user;

/** État d'un compte (`claude/DATA_DICTIONARY.md` §6.13). Seul {@link #ACTIF} peut se connecter. */
public enum AccountStatus {
    INVITE,
    ACTIF,
    DESACTIVE
}
