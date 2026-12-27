package fr.bsf.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Service d'authentification des trois produits : fournisseur OpenID Connect (Spring Authorization Server). */
@SpringBootApplication
public class BsfAuthApplication {

    public static void main(String[] args) {
        SpringApplication.run(BsfAuthApplication.class, args);
    }
}
