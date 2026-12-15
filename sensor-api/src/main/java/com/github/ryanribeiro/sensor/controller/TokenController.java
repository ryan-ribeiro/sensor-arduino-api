package com.github.ryanribeiro.sensor.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.github.ryanribeiro.sensor.dto.LoginRequestDTO;
import com.github.ryanribeiro.sensor.services.TokenServices;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.Map;


@RestController
@Tag(name = "Autenticação", description = "Login e token JWT")
public class TokenController {

    @Autowired
    private TokenServices tokenServices;
    
    @Operation(summary = "Login", description = "Devolve accessToken (JWT) e expiresIn em segundos. Use o token no botão Authorize.")
    @SecurityRequirements  // público: sem token
    @PostMapping("/login")
    public ResponseEntity<Object> login(@RequestBody LoginRequestDTO loginRequestDTO) {
        System.out.println("🔐 /login endpoint called");
        System.out.println("  Username: " + loginRequestDTO.username());
        
        Object response = tokenServices.loginService(loginRequestDTO);
        System.out.println("  Response type: " + response.getClass().getSimpleName());
        System.out.println("  Response: " + response);
        
        return ResponseEntity.ok(response);
    }
    
    @Operation(summary = "Eco (depuração)", description = "Devolve o que recebeu. Só para depuração.")
    @GetMapping("/debug/echo")
    public ResponseEntity<Map<String, Object>> debugEcho() {
        return ResponseEntity.ok(Map.of(
            "message", "API is responding",
            "timestamp", System.currentTimeMillis(),
            "status", "OK"
        ));
    }
}

