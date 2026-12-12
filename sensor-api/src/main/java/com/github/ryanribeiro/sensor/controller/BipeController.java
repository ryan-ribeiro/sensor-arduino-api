package com.github.ryanribeiro.sensor.controller;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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
public class BipeController {

    @Autowired
    private BipeServices bipeServices;
    //TODO: retirar senderId e receiverId como variáveis obrigatórias de serem passadas
    // Assume a chave composta local + arduino

    @PostMapping("/enviarBipe")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = false, propagation = Propagation.REQUIRED)
    public ResponseEntity<Object> enviarBipe(@RequestBody BipeDTO bipeDTO, JwtAuthenticationToken token) {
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
    @GetMapping("/check-new-bipes")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = false, propagation = Propagation.REQUIRED)
    public ResponseEntity<String> checkNewBipes(JwtAuthenticationToken token) {
        boolean novos = bipeServices.checkNewBipes(token.getName());
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .body(String.valueOf(novos));
    }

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

    @GetMapping(value = "/ultimo-numero", produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<String> getUltimoNumero(JwtAuthenticationToken token) {
        return ResponseEntity.ok(String.valueOf(bipeServices.getUltimoNumero(token.getName())));
    }

    @GetMapping("/numero")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public ResponseEntity<BipeDTO> getBipeByNumero(@RequestParam long n, JwtAuthenticationToken token) {
        try {
            return ResponseEntity.ok(bipeServices.getBipeByNumero(n, token.getName()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
    }
    
}