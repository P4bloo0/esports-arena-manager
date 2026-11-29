package com.esports.common;

import java.util.List;
import java.util.Set;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.Jwt;

/** La firma se verifica en Nimbus; aqui se exige la identidad de esta API. */
public class ArenaJwtValidator implements OAuth2TokenValidator<Jwt> {
    private static final Set<String> ROLES = Set.of("JUGADOR", "ORGANIZADOR", "ADMINISTRADOR");

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        var roles = jwt.getClaims().get("roles");
        var id = jwt.getClaims().get("userId");
        boolean identidad;
        try {
            identidad = id instanceof Number && Long.parseLong(id.toString()) > 0;
        } catch (NumberFormatException error) {
            identidad = false;
        }
        if (jwt.getExpiresAt() != null && jwt.getSubject() != null && !jwt.getSubject().isBlank()
                && jwt.getAudience() != null && jwt.getAudience().contains("esports-arena") && identidad
                && roles instanceof List<?> lista && !lista.isEmpty()
                && lista.stream().allMatch(rol -> rol instanceof String && ROLES.contains(rol))) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                "El token no contiene una identidad y permisos validos para Arena.", null));
    }
}
