package com.github.ryanribeiro.sensor.services;

import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.github.ryanribeiro.sensor.domain.Role;
import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.dto.LoginRequestDTO;
import com.github.ryanribeiro.sensor.dto.LoginResponseDTO;
import com.github.ryanribeiro.sensor.repository.UserRepository;

@Service
public class TokenServices {
    @Autowired
    private JwtEncoder jwtEncoder;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private BCryptPasswordEncoder bCryptPasswordEncoder;

    public LoginResponseDTO loginService(LoginRequestDTO loginRequestDTO) {
        Optional<User> user = userRepository.findByUsername(loginRequestDTO.username());
        if (user.isEmpty() || !user.get().isPasswordValid(loginRequestDTO, bCryptPasswordEncoder)) {
            throw new IllegalArgumentException("user or password is invalid");
        }

        LoginResponseDTO responseObj = gerarToken(user.get(), 54000L, null);
        String tokenJwt = responseObj.accessToken();
        
        System.out.println("  Token gerado (primeiros 50 chars): " + tokenJwt.substring(0, Math.min(50, tokenJwt.length())));
        System.out.println("  Token type: " + tokenJwt.getClass().getSimpleName());
        System.out.println("  Token length: " + tokenJwt.length());
        System.out.println("  Token is String? " + (tokenJwt instanceof String));

        System.out.println("✅ Response DTO created:");
        System.out.println("  DTO type: " + responseObj.getClass().getSimpleName());
        System.out.println("  DTO.accessToken(): " + responseObj.accessToken().substring(0, Math.min(30, responseObj.accessToken().length())));
        
        return responseObj;
    }

    /**
     * JWT do usuário, válido por validadeSegundos. "dispositivo" (pode ser null)
     * vai na claim "dev" quando o token foi obtido por uma placa via mTLS.
     */
    public LoginResponseDTO gerarToken(User user, long validadeSegundos, String dispositivo) {
        var agora = java.time.Instant.now();
        var expiresIn = agora.plusSeconds(validadeSegundos);

        var scopes = user.getRoles().stream()
            .map(Role::getName)
            .filter(Objects::nonNull)
            .map(s -> s.replaceFirst("^ROLE_", ""))
            .collect(Collectors.joining(" "));
            
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("sensor-api")
                .subject(user.getUserId().toString())
                .claim("username", user.getUsername())
                .expiresAt(expiresIn)
                .issuedAt(agora)
                .claim("scope", scopes);
        if (dispositivo != null) claims.claim("dev", dispositivo);

        var tokenJwt = jwtEncoder.encode(JwtEncoderParameters.from(claims.build())).getTokenValue();
        return new LoginResponseDTO(tokenJwt, expiresIn.toEpochMilli());
    }
}
