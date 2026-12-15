package com.github.ryanribeiro.sensor.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.github.ryanribeiro.sensor.services.DestinoServices;

/** Destinos de bipe para os aparelhos (lista, resolução e anonimato). */
@RestController
@Tag(name = "Destinos", description = "Para quem um aparelho pode mandar bipes, e anonimato")
public class DestinoController {

    /** Usuário (JWT, porta principal) ou placa (certificado, porta das placas). */
    static final String USUARIO_OU_PLACA = BipeController.USUARIO_OU_PLACA;

    private final DestinoServices destinoServices;

    public DestinoController(DestinoServices destinoServices) {
        this.destinoServices = destinoServices;
    }

    /** Uma linha por destino: "local\tarduino\tusername" (sem anônimos e sem o próprio usuário). */
    @Operation(summary = "Lista de destinos", description = "Texto puro, uma linha por destino: local<TAB>arduino<TAB>username. Sem anônimos e sem o próprio usuário. limite: padrão 20, máximo 50.")
    @GetMapping(value = "/users/destinos", produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize(USUARIO_OU_PLACA)
    public ResponseEntity<String> listar(
            @RequestParam(defaultValue = "" + DestinoServices.LIMITE_PADRAO) int limite,
            Authentication token) {
        return ResponseEntity.ok(destinoServices.listarDestinos(token.getName(), limite));
    }

    /** Username do dono do par local/arduino: 404 se não existe, 409 se é o próprio usuário. */
    @Operation(summary = "Resolve local/arduino em usuário", description = "Username do dono do par (texto). 404 se ninguém usa o par; 409 se é o próprio usuário. Anônimos também são resolvidos.")
    @GetMapping(value = "/users/destino", produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize(USUARIO_OU_PLACA)
    public ResponseEntity<String> resolver(@RequestParam String local, @RequestParam String arduino,
                                           Authentication token) {
        try {
            return ResponseEntity.ok(destinoServices.resolverDestino(token.getName(), local, arduino));
        } catch (DestinoServices.ProprioUsuarioException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
    }

    /** Liga ou desliga o anonimato do usuário do token. */
    @Operation(summary = "Liga/desliga anonimato", description = "Usuário anônimo não aparece em GET /users/destinos. Responde true/false.")
    @PutMapping(value = "/users/anonimo", produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    public ResponseEntity<String> anonimo(@RequestParam boolean ativo, JwtAuthenticationToken token) {
        return ResponseEntity.ok(String.valueOf(destinoServices.definirAnonimo(token.getName(), ativo)));
    }
}
