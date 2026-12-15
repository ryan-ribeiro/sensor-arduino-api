package com.github.ryanribeiro.sensor.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.web.filter.OncePerRequestFilter;

import com.github.ryanribeiro.sensor.domain.Device;
import com.github.ryanribeiro.sensor.services.DeviceServices;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Autenticação da porta das placas: cada requisição é identificada pelo
 * certificado de cliente do handshake mTLS, sem JWT. A placa age em nome do
 * dono, mas só com o papel SCOPE_DEVICE, que abre apenas os endpoints que o
 * firmware usa (SecurityConfig.ENDPOINTS_DA_PLACA).
 *
 * O certificado vem do atributo que o próprio Tomcat preenche ao terminar o
 * TLS, não de um header: não há nada que o cliente possa forjar.
 *
 * Não é um @Component de propósito: senão o Spring Boot o registraria como
 * filtro de servlet para todas as portas. Ele só entra na cadeia da 8444.
 */
public class PlacaAutenticacaoFilter extends OncePerRequestFilter {

    public static final String ATRIBUTO_CERT = "jakarta.servlet.request.X509Certificate";
    public static final String PAPEL_PLACA = "SCOPE_DEVICE";

    private final DeviceServices deviceServices;
    private final SecurityContextHolderStrategy contextos = SecurityContextHolder.getContextHolderStrategy();

    public PlacaAutenticacaoFilter(DeviceServices deviceServices) {
        this.deviceServices = deviceServices;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Object atributo = request.getAttribute(ATRIBUTO_CERT);
        if (!(atributo instanceof X509Certificate[] cadeia) || cadeia.length == 0) {
            recusar(response, "certificado de cliente ausente");
            return;
        }
        Device placa;
        try {
            placa = deviceServices.autenticar(cadeia[0]);
        } catch (DeviceServices.PlacaNaoAutorizadaException e) {
            recusar(response, e.getMessage());
            return;
        }
        SecurityContext contexto = contextos.createEmptyContext();
        contexto.setAuthentication(new PlacaAutenticada(placa));
        contextos.setContext(contexto);
        try {
            chain.doFilter(request, response);
        } finally {
            contextos.clearContext();
        }
    }

    private static void recusar(HttpServletResponse response, String motivo) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.TEXT_PLAIN_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(motivo);
    }

    /**
     * A placa autenticada. getName() é o userId do dono, como o "sub" do JWT,
     * para os controllers tratarem os dois do mesmo jeito.
     */
    public static final class PlacaAutenticada extends AbstractAuthenticationToken {

        private final String donoId;
        private final String placa;
        private final long placaId;

        PlacaAutenticada(Device device) {
            super(List.of(new SimpleGrantedAuthority(PAPEL_PLACA)));
            this.donoId = device.getDono().getUserId().toString();
            this.placa = device.getNome();
            this.placaId = device.getId() == null ? -1 : device.getId();
            setAuthenticated(true);
        }

        /** Nome (CN) da placa. */
        public String getPlaca() { return placa; }

        /** Id da placa em tb_devices. */
        public long getPlacaId() { return placaId; }

        @Override
        public Object getPrincipal() { return donoId; }

        @Override
        public Object getCredentials() { return null; }
    }
}
