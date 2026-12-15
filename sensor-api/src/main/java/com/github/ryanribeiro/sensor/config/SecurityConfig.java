package com.github.ryanribeiro.sensor.config;

import java.io.IOException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.github.ryanribeiro.sensor.services.DeviceServices;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * O que a placa pode chamar na porta das placas: só o que o firmware do
     * bipe-esp32 usa. Qualquer outra rota nessa porta é recusada (403), mesmo
     * com certificado válido. Os métodos também precisam de SCOPE_DEVICE no
     * @PreAuthorize do controller.
     */
    static final RequestMatcher ENDPOINTS_DA_PLACA = new OrRequestMatcher(
            AntPathRequestMatcher.antMatcher(HttpMethod.POST, "/bipes/enviarBipe"),
            AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/bipes/numero"),
            AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/bipes/ultimo-numero"),
            AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/bipes/check-new-bipes"),
            AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/users/destino"),
            AntPathRequestMatcher.antMatcher(HttpMethod.GET, "/users/destinos"),
            AntPathRequestMatcher.antMatcher(HttpMethod.POST, "/devices/renovar"));

    @Value("${jwt.public.key:}")
    private String jwtPublicKeyLocation;

    @Value("${jwt.private.key:}")
    private String jwtPrivateKeyLocation;

    private final ResourceLoader resourceLoader;

    private RSAPublicKey publicKey;
    private RSAPrivateKey privateKey;

    public SecurityConfig(
        ResourceLoader resourceLoader,
        @Value("${jwt.public.key:}") String jwtPublicKeyLocation,
        @Value("${jwt.private.key:}") String jwtPrivateKeyLocation
    ) {
        this.resourceLoader = resourceLoader;
        this.jwtPublicKeyLocation = jwtPublicKeyLocation;
        this.jwtPrivateKeyLocation = jwtPrivateKeyLocation;
        loadKeyPair();
    }

    private void loadKeyPair() {
        if (jwtPublicKeyLocation == null || jwtPublicKeyLocation.isBlank()) {
            throw new IllegalStateException("jwt.public.key is not configured");
        }
        if (jwtPrivateKeyLocation == null || jwtPrivateKeyLocation.isBlank()) {
            throw new IllegalStateException("jwt.private.key is not configured");
        }
        try {
            byte[] publicBytes = readResourceBytes(jwtPublicKeyLocation);
            byte[] privateBytes = readResourceBytes(jwtPrivateKeyLocation);

            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            this.publicKey = (RSAPublicKey) keyFactory.generatePublic(
                new X509EncodedKeySpec(publicBytes)
            );
            this.privateKey = (RSAPrivateKey) keyFactory.generatePrivate(
                new PKCS8EncodedKeySpec(privateBytes)
            );
        } catch (Exception e) {
            throw new IllegalStateException("Unable to load RSA keys", e);
        }
    }

    private byte[] readResourceBytes(String location) throws IOException {
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException("Key resource not found: " + location);
        }
        try (var inputStream = resource.getInputStream()) {
            return inputStream.readAllBytes();
        }
    }

    /**
     * Porta das placas (devices.port, 8444): o Tomcat já exigiu certificado da
     * CA das placas no handshake; aqui cada requisição é autenticada por ele
     * (placa cadastrada e ativa) e ganha só SCOPE_DEVICE. JWT não é aceito
     * nesta porta: não há oauth2ResourceServer nesta cadeia.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain placasFilterChain(HttpSecurity http, DeviceServices deviceServices,
            @Value("${devices.enabled:false}") boolean placasLigadas,
            @Value("${devices.port:8444}") int portaDasPlacas) throws Exception {
        http
                .securityMatcher(request -> placasLigadas && request.getLocalPort() == portaDasPlacas)
                .authorizeHttpRequests(authorize -> authorize
                    .requestMatchers(ENDPOINTS_DA_PLACA).hasAuthority(PlacaAutenticacaoFilter.PAPEL_PLACA)
                    .anyRequest().denyAll())
                .addFilterBefore(new PlacaAutenticacaoFilter(deviceServices), AuthorizationFilter.class)
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        return http.build();
    }

    /** Porta principal (server.port, 8443): JWT. Credencial de placa não existe aqui. */
    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception{
        http
                .authorizeHttpRequests(authorize -> authorize
                    .requestMatchers(HttpMethod.POST, "/login").permitAll()
                    .requestMatchers(HttpMethod.POST, "/users").permitAll()
                    // documentação (Swagger UI e OpenAPI): só leitura, sem dados
                    .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                    .requestMatchers(HttpMethod.GET, "/user").authenticated()
                    .requestMatchers(HttpMethod.GET, "/admin/**").hasAuthority("SCOPE_ADMIN")
                    .anyRequest().authenticated())
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(java.util.List.of("*"));
        configuration.setAllowedMethods(java.util.List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(java.util.List.of("*"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public JwtEncoder jwtEncoder() {
        JWK jwk = new RSAKey.Builder(this.publicKey).privateKey(privateKey).build();
        var jwks = new ImmutableJWKSet<>(new JWKSet(jwk));
        return new NimbusJwtEncoder(jwks);
    }

    @Bean
    public JwtDecoder jwtDecoder() {
        return NimbusJwtDecoder.withPublicKey(publicKey).build();
    }

    @Bean
    public BCryptPasswordEncoder bCryptPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
