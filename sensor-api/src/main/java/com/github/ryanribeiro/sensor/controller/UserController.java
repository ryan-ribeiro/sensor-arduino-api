package com.github.ryanribeiro.sensor.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.util.List;
import com.github.ryanribeiro.sensor.services.UserServices;

import com.github.ryanribeiro.sensor.dto.UpdateUserDTO;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.dto.CreateUserDTO;
import org.springframework.web.bind.annotation.RequestBody;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

@RestController
@Tag(name = "Usuários", description = "Cadastro e dados do usuário")
public class UserController {

    @Autowired
    private UserServices userServices;

    @Operation(summary = "Dados do usuário do token", description = "userId, username, local e arduino (sem senha).")
    @GetMapping("/user")
    public ResponseEntity<User> getCurrentUser(JwtAuthenticationToken authentication) {
        if (authentication == null || authentication.getPrincipal() == null) {
            return ResponseEntity.status(401).build();
        }
        
        String userId = authentication.getName();
        System.out.println("[DEBUG] GET /user - userId: " + userId);
        User user = userServices.getUserById(userId);
        
        if (user != null) {
            System.out.println("[DEBUG] Retornando user - username: " + user.getUsername() + 
                " | local: " + user.getLocal() + 
                " | arduino: " + user.getArduino());
            return ResponseEntity.ok(user);
        } else {
            System.out.println("[DEBUG] Usuário não encontrado");
            return ResponseEntity.notFound().build();
        }
    }

    @Operation(summary = "Cadastra usuário", description = "Cria um usuário com o perfil USER. Público.")
    @SecurityRequirements  // público: sem token
    @PostMapping("/users")
    @Transactional(readOnly = false, propagation = Propagation.REQUIRED)
    public ResponseEntity<Void> createUser(@RequestBody CreateUserDTO createUserDTO) {
        userServices.createUser(createUserDTO);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @Operation(summary = "Lista usuários (admin)", description = "Todos os usuários, sem senha. Exige perfil ADMIN.")
    @GetMapping("/admin/users")
    public ResponseEntity<List<User>> getAllUsers() {
        return ResponseEntity.ok(userServices.getAllUsers());
    }

    @Operation(summary = "Atualiza local/arduino", description = "Altera o local e o arduino de um usuário.")
    @GetMapping("/users/update-bipe-info")
    public ResponseEntity<UpdateUserDTO> updateUserBipeInfo(
                String username, String local, String arduino,
                JwtAuthenticationToken authentication) {
        UpdateUserDTO updatedUser = userServices.updateUserBipeInfo(username, local, arduino);
        if (updatedUser != null) {
            return ResponseEntity.ok(updatedUser);
        } else {
            return ResponseEntity.notFound().build();
        }
    }
}
