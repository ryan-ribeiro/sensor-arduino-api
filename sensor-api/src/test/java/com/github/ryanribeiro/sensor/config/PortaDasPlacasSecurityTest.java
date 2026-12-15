package com.github.ryanribeiro.sensor.config;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.github.ryanribeiro.sensor.controller.BipeController;
import com.github.ryanribeiro.sensor.controller.DestinoController;
import com.github.ryanribeiro.sensor.controller.DeviceController;
import com.github.ryanribeiro.sensor.domain.Device;
import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.services.BipeServices;
import com.github.ryanribeiro.sensor.services.DestinoServices;
import com.github.ryanribeiro.sensor.services.DeviceServices;

/**
 * As duas portas com o SecurityConfig de verdade. O MockMvc não abre socket:
 * a porta é simulada com setLocalPort e o certificado com o atributo que o
 * Tomcat preencheria depois do handshake mTLS.
 */
@WebMvcTest(controllers = {BipeController.class, DestinoController.class, DeviceController.class},
        properties = {"devices.enabled=true", "devices.port=8444"})
@Import(SecurityConfig.class)
class PortaDasPlacasSecurityTest {

    static final int PRINCIPAL = 8443;
    static final int PLACAS = 8444;

    static final Path chavesJwt = gerarChavesJwt();

    // As chaves reais do JWT ficam fora do git: gera um par temporário
    static Path gerarChavesJwt() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            KeyPair kp = kpg.generateKeyPair();
            Path dir = Files.createTempDirectory("sensor-api-test-keys");
            Files.write(dir.resolve("app.pub"), kp.getPublic().getEncoded()).toFile().deleteOnExit();
            Files.write(dir.resolve("app.key"), kp.getPrivate().getEncoded()).toFile().deleteOnExit();
            dir.toFile().deleteOnExit();
            return dir;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry registry) {
        registry.add("jwt.public.key", () -> chavesJwt.resolve("app.pub").toUri().toString());
        registry.add("jwt.private.key", () -> chavesJwt.resolve("app.key").toUri().toString());
    }

    @Autowired private MockMvc mockMvc;

    @MockitoBean private DeviceServices deviceServices;
    @MockitoBean private BipeServices bipeServices;
    @MockitoBean private DestinoServices destinoServices;

    private User dono;
    private X509Certificate certPlaca;

    @BeforeEach
    void setUp() throws Exception {
        dono = new User(UUID.randomUUID());
        try (InputStream in = getClass().getResourceAsStream("/mtls/placa-teste.pem")) {
            certPlaca = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        Device placa = new Device();
        placa.setId(7L);
        placa.setNome("placa-teste");
        placa.setDono(dono);
        placa.setAtivo(true);
        when(deviceServices.autenticar(certPlaca)).thenReturn(placa);
        when(bipeServices.getUltimoNumero(dono.getUserId().toString())).thenReturn(42L);
    }

    private static RequestPostProcessor porta(int porta) {
        return request -> {
            request.setLocalPort(porta);
            return request;
        };
    }

    private static RequestPostProcessor certificado(X509Certificate cert) {
        return request -> {
            request.setAttribute(PlacaAutenticacaoFilter.ATRIBUTO_CERT, new X509Certificate[] {cert});
            return request;
        };
    }

    private RequestPostProcessor jwtDoDono() {
        return jwt().jwt(j -> j.subject(dono.getUserId().toString()))
                .authorities(new SimpleGrantedAuthority("SCOPE_USER"));
    }

    // ---------- porta das placas ----------

    @Test
    void placaComCertificadoAgeEmNomeDoDono() throws Exception {
        mockMvc.perform(get("/bipes/ultimo-numero").with(porta(PLACAS)).with(certificado(certPlaca)))
                .andExpect(status().isOk())
                .andExpect(content().string("42"));
    }

    @Test
    void semCertificadoNaPortaDasPlacasDa401() throws Exception {
        mockMvc.perform(get("/bipes/ultimo-numero").with(porta(PLACAS)))
                .andExpect(status().isUnauthorized());
        verify(bipeServices, never()).getUltimoNumero(any());
    }

    @Test
    void placaRevogadaDa401NaProximaRequisicao() throws Exception {
        when(deviceServices.autenticar(certPlaca))
                .thenThrow(new DeviceServices.PlacaNaoAutorizadaException("placa desativada"));

        mockMvc.perform(get("/bipes/ultimo-numero").with(porta(PLACAS)).with(certificado(certPlaca)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("placa desativada"));
    }

    @Test
    void jwtNaoValeNaPortaDasPlacas() throws Exception {
        mockMvc.perform(get("/bipes/ultimo-numero").with(porta(PLACAS)).with(jwtDoDono()))
                .andExpect(status().isUnauthorized());
        verify(bipeServices, never()).getUltimoNumero(any());
    }

    @Test
    void placaNaoGerenciaPlacas() throws Exception {
        mockMvc.perform(get("/devices").with(porta(PLACAS)).with(certificado(certPlaca)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/devices").with(porta(PLACAS)).with(certificado(certPlaca))
                        .contentType("text/plain").content("PEM"))
                .andExpect(status().isForbidden());
        verify(deviceServices, never()).listar(any());
        verify(deviceServices, never()).registrar(any(), any());
    }

    @Test
    void placaNaoMudaOAnonimatoDoDono() throws Exception {
        mockMvc.perform(put("/users/anonimo").param("ativo", "true")
                        .with(porta(PLACAS)).with(certificado(certPlaca)))
                .andExpect(status().isForbidden());
        verify(destinoServices, never()).definirAnonimo(any(), anyBoolean());
    }

    @Test
    void placaRenovaNaPortaDasPlacas() throws Exception {
        when(deviceServices.renovar(eq(7L), eq("CSR"), any())).thenReturn("CADEIA");
        mockMvc.perform(post("/devices/renovar").with(porta(PLACAS)).with(certificado(certPlaca))
                        .contentType("text/plain").content("CSR"))
                .andExpect(status().isCreated())
                .andExpect(content().string("CADEIA"));
    }

    @Test
    void renovacaoAntecipadaDa429ComRetryAfter() throws Exception {
        when(deviceServices.renovar(eq(7L), any(), any()))
                .thenThrow(new DeviceServices.RenovacaoAntecipadaException(java.time.Duration.ofMinutes(30)));
        mockMvc.perform(post("/devices/renovar").with(porta(PLACAS)).with(certificado(certPlaca))
                        .contentType("text/plain").content("CSR"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "1800"));
    }

    @Test
    void renovarSemCertificadoDa401() throws Exception {
        mockMvc.perform(post("/devices/renovar").with(porta(PLACAS)).contentType("text/plain").content("CSR"))
                .andExpect(status().isUnauthorized());
        verify(deviceServices, never()).renovar(anyLong(), any(), any());
    }

    @Test
    void placaNaoProvisionaPeloCsr() throws Exception {
        mockMvc.perform(post("/devices/csr").param("nome", "placa-teste").with(porta(PLACAS)).with(certificado(certPlaca))
                        .contentType("text/plain").content("CSR"))
                .andExpect(status().isForbidden());
        verify(deviceServices, never()).provisionar(any(), any(), any());
    }

    // ---------- porta principal ----------

    @Test
    void donoProvisionaPeloCsrNaPortaPrincipal() throws Exception {
        when(deviceServices.provisionar(dono.getUserId().toString(), "esp32-01", "CSR")).thenReturn("CADEIA");
        mockMvc.perform(post("/devices/csr").param("nome", "esp32-01").with(porta(PRINCIPAL)).with(jwtDoDono())
                        .contentType("text/plain").content("CSR"))
                .andExpect(status().isCreated())
                .andExpect(content().string("CADEIA"));
    }

    @Test
    void donoNaoUsaARenovacaoDaPlaca() throws Exception {
        mockMvc.perform(post("/devices/renovar").with(porta(PRINCIPAL)).with(jwtDoDono())
                        .contentType("text/plain").content("CSR"))
                .andExpect(status().isForbidden());
        verify(deviceServices, never()).renovar(anyLong(), any(), any());
    }

    @Test
    void donoComJwtUsaOsMesmosEndpointsNaPortaPrincipal() throws Exception {
        mockMvc.perform(get("/bipes/ultimo-numero").with(porta(PRINCIPAL)).with(jwtDoDono()))
                .andExpect(status().isOk())
                .andExpect(content().string("42"));
    }

    @Test
    void certificadoNaoValeNaPortaPrincipal() throws Exception {
        mockMvc.perform(get("/bipes/ultimo-numero").with(porta(PRINCIPAL)).with(certificado(certPlaca)))
                .andExpect(status().isUnauthorized());
        verify(deviceServices, never()).autenticar(any());
    }

    @Test
    void tokenDePlacaNaoExisteMais() throws Exception {
        mockMvc.perform(post("/devices/token").with(porta(PLACAS)).with(certificado(certPlaca)))
                .andExpect(status().isForbidden());
    }
}
