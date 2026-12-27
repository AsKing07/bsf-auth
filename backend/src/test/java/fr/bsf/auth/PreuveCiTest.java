package fr.bsf.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** BSF-51 — Échoue exprès, pour prouver que la CI bloque la fusion. À ne jamais fusionner. */
class PreuveCiTest {

    @Test
    void echoueExpres() {
        assertThat(1 + 1).isEqualTo(3);
    }
}
