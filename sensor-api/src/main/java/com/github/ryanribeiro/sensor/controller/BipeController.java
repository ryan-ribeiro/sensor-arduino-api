package com.github.ryanribeiro.sensor.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.github.ryanribeiro.sensor.dto.BipeDTO;
import com.github.ryanribeiro.sensor.services.BipeServices;
import com.github.ryanribeiro.sensor.exceptions.GenericException;

@Controller
@RequestMapping("bipes")
@Tag(name = "Bipes", description = "Envio, leitura e navegação de bipes recebidos")
public class BipeController {

    /** Usuário (JWT, porta principal) ou placa (certificado, porta das placas). */
    static final String USUARIO_OU_PLACA = "hasAnyAuthority('SCOPE_USER', 'SCOPE_DEVICE')";

    @Autowired
    private BipeServices bipeServices;
    //TODO: retirar senderId e receiverId como variáveis obrigatórias de serem passadas
    // Assume a chave composta local + arduino

    @Operation(summary = "Envia um bipe", description = "Envia uma mensagem para o usuário dono do par local/arduino informado. O número sequencial do destinatário é atribuído pela API.")
    @PostMapping("/enviarBipe")
    @PreAuthorize(USUARIO_OU_PLACA)
    @Transactional(readOnly = false, propagation = Propagation.REQUIRED)
    public ResponseEntity<Object> enviarBipe(@RequestBody BipeDTO bipeDTO, Authentication token) {
        BipeDTO bipeSaved;
        if (token.getName() == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Token inválido: userId não encontrado.");
        }
        
        bipeDTO.setSenderId(UUID.fromString(token.getName()));

        bipeSaved = bipeServices.enviarBipe(bipeDTO);

        return ResponseEntity
                    .status(HttpStatus.CREATED)
                    .body(bipeSaved);
    }

    @Operation(summary = "Mensagem do último bipe (por local/arduino)", description = "Texto da mensagem do último bipe recebido pelo par local/arduino.")
    @GetMapping("/ultimo-bipe")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<String> getLastBipe(
        @RequestParam String arduino,
        @RequestParam String local,
        JwtAuthenticationToken token	
    ) {
        BipeDTO bipe = bipeServices.getLastBipe(
            token.getName(),
            local,
            arduino
        );
        if (bipe == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(null);
        }
        return ResponseEntity.ok(bipe.getMensagem());
    }

    @Operation(summary = "Id do último bipe (por local/arduino)", description = "Id global do último bipe recebido pelo par local/arduino.")
    @GetMapping("/id-ultimo-bipe")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<String> getLastBipeId(
        @RequestParam String local,
        @RequestParam String arduino,
        JwtAuthenticationToken token	
    ) {
        String id = bipeServices.getLastBipeId(
            token.getName(),
            local, 
            arduino
        );
        if (id == null) {
            throw new RuntimeException("Nenhum bipe encontrado para os parâmetros fornecidos.");
        }
        return ResponseEntity.ok(id);
    }

    @Operation(summary = "Hora do último bipe (por local/arduino)", description = "Data e hora do último bipe recebido pelo par local/arduino.")
    @GetMapping("/hora-ultimo-bipe")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<String> getLastBipeHora(
        @RequestParam String local,
        @RequestParam String arduino,
        JwtAuthenticationToken token	
    ) {
        BipeDTO bipe = bipeServices.getLastBipe(
            token.getName(),
            local, 
            arduino
        );
        if (bipe == null) {
            throw new RuntimeException("Nenhum bipe encontrado para os parâmetros fornecidos.");
        }
        return ResponseEntity.ok(bipe.getCreatedAt().toString());
    }
    
    @Operation(summary = "Bipe pelo id", description = "Bipe recebido pelo usuário do token, pelo id global.")
    @GetMapping("")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<BipeDTO> getBipeById(
                @RequestParam String id,
                JwtAuthenticationToken token
    ) {
        try {
            BipeDTO bipe = bipeServices.getBipeById(id, token.getName());
            return ResponseEntity.ok(bipe);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
    }

    /**
     * Devolve "true" se o usuário do token recebeu bipe desde a última
     * chamada, senão "false" (texto puro). Consultado periodicamente pelo
     * bipe-esp32 para tocar o buzzer.
     */
    @Operation(summary = "Há bipe novo?", description = "Responde true se o usuário do token recebeu bipe desde a última consulta (cada bipe é avisado uma vez). A primeira consulta só marca o ponto de partida.")
    @GetMapping("/check-new-bipes")
    @PreAuthorize(USUARIO_OU_PLACA)
    @Transactional(readOnly = false, propagation = Propagation.REQUIRED)
    public ResponseEntity<String> checkNewBipes(Authentication token) {
        boolean novos = bipeServices.checkNewBipes(token.getName());
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .body(String.valueOf(novos));
    }

    @Operation(summary = "Bipe anterior (por id)", description = "Bipe recebido imediatamente antes do id informado. Compatibilidade: prefira /bipes/numero.")
    @GetMapping("/before")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<BipeDTO> getBipeBeforeBipeId(
                @RequestParam String id,
                JwtAuthenticationToken token
    ) {
        BipeDTO bipe = bipeServices.getBipeById(id, token.getName());
        if (bipe == null) {
            throw new GenericException("Bipe com id " + id + " não encontrado.");
        }
        // Get bipe before the given bipe id
        BipeDTO bipeBefore = bipeServices.findFirstBipeBeforeId(id, token.getName());
        if (bipeBefore == null) {
            throw new GenericException("Nenhum bipe anterior encontrado para o id " + id + ".");
        }
        return ResponseEntity.ok(bipeBefore);
    }

    @Operation(summary = "Bipe seguinte (por id)", description = "Bipe recebido imediatamente depois do id informado. Compatibilidade: prefira /bipes/numero.")
    @GetMapping("/after")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<BipeDTO> getBipeAfterBipeId(
                @RequestParam String id,
                JwtAuthenticationToken token
    ) {
        BipeDTO bipe = bipeServices.getBipeById(id, token.getName());
        if (bipe == null) {
            throw new GenericException("Bipe com id " + id + " não encontrado.");
        }
        // Get bipe after the given bipe id
        BipeDTO bipeAfter = bipeServices.findFirstBipeAfterId(id, token.getName());
        if (bipeAfter == null) {
            throw new GenericException("Nenhum bipe posterior encontrado para o id " + id + ".");
        }
        return ResponseEntity.ok(bipeAfter);
    }

    // ---- Número sequencial por destinatário (1, 2, 3...) ----

    @Operation(summary = "Número do último bipe recebido", description = "Número sequencial (1, 2, 3...) do último bipe recebido pelo usuário do token; 0 se nenhum. Texto puro.")
    @GetMapping(value = "/ultimo-numero", produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize(USUARIO_OU_PLACA)
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<String> getUltimoNumero(Authentication token) {
        return ResponseEntity.ok(String.valueOf(bipeServices.getUltimoNumero(token.getName())));
    }

    @Operation(summary = "Bipe pelo número sequencial", description = "Bipe recebido pelo usuário do token com o número n. 404 se não existe. Usado pelo cache do bipe-esp32 (n+1 para novos, n-1 para antigos). Inclui senderUsername, senderLocal e senderArduino.")
    @GetMapping("/numero")
    @PreAuthorize(USUARIO_OU_PLACA)
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<BipeDTO> getBipeByNumero(@RequestParam long n, Authentication token) {
        try {
            return ResponseEntity.ok(bipeServices.getBipeByNumero(n, token.getName()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
    }
    
}