package com.github.ryanribeiro.sensor.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.github.ryanribeiro.sensor.config.DevicesCa;
import com.github.ryanribeiro.sensor.domain.Device;
import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.dto.DeviceDTO;
import com.github.ryanribeiro.sensor.repository.DeviceRepository;
import com.github.ryanribeiro.sensor.repository.UserRepository;

/**
 * Certificados em src/test/resources/mtls, de uma CA SÓ DE TESTE (as chaves
 * não foram guardadas): placa-teste (clientAuth, CA de teste), placa-serverauth
 * (sem clientAuth) e placa-outra-ca (mesmo CN, emitida por outra CA).
 */
@ExtendWith(MockitoExtension.class)
class DeviceServicesTest {

    @Mock private DeviceRepository deviceRepository;
    @Mock private UserRepository userRepository;
    @Mock private DevicesCa devicesCa;
    @Mock private DeviceCertificadoServices certificadosMock;

    @InjectMocks private DeviceServices deviceServices;

    private User eu;
    private String pemPlaca;

    private static String recurso(String nome) throws IOException {
        try (InputStream in = DeviceServicesTest.class.getResourceAsStream("/mtls/" + nome)) {
            return new String(in.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    @BeforeEach
    void setUp() throws IOException {
        eu = new User(UUID.randomUUID());
        eu.setUsername("ryan255");
        pemPlaca = recurso("placa-teste.pem");
        X509Certificate ca = DeviceServices.lerPem(recurso("test-ca.pem"));
        lenient().when(devicesCa.certificados()).thenReturn(List.of(ca));
        lenient().when(userRepository.findByUserId(eu.getUserId())).thenReturn(Optional.of(eu));
        lenient().when(deviceRepository.save(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Device placa(String nome, String serial, User dono, boolean ativo) {
        Device d = new Device();
        d.setId(7L);
        d.setNome(nome);
        d.setCertSerial(serial);
        d.setDono(dono);
        d.setAtivo(ativo);
        return d;
    }

    private String serialDaPlaca() {
        return DeviceServices.serial(DeviceServices.lerPem(pemPlaca));
    }

    @Test
    void cadastraPlacaComCertificadoDaCa() {
        when(deviceRepository.findByNome("placa-teste")).thenReturn(Optional.empty());

        DeviceDTO dto = deviceServices.registrar(eu.getUserId().toString(), pemPlaca);

        ArgumentCaptor<Device> salvo = ArgumentCaptor.forClass(Device.class);
        verify(deviceRepository).save(salvo.capture());
        assertEquals("placa-teste", salvo.getValue().getNome());
        assertSame(eu, salvo.getValue().getDono());
        assertEquals(serialDaPlaca(), dto.certSerial());
        assertTrue(dto.ativo());
    }

    @Test
    void recusaCertificadoDeOutraCa() throws IOException {
        String outra = recurso("placa-outra-ca.pem");
        assertThrows(DeviceServices.CertificadoInvalidoException.class,
                () -> deviceServices.registrar(eu.getUserId().toString(), outra));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void recusaCertificadoSemClientAuth() throws IOException {
        String semUso = recurso("placa-serverauth.pem");
        assertThrows(DeviceServices.CertificadoInvalidoException.class,
                () -> deviceServices.registrar(eu.getUserId().toString(), semUso));
    }

    @Test
    void recusaCertificadoDeCaComoPlaca() throws IOException {
        String ca = recurso("test-ca.pem");
        assertThrows(DeviceServices.CertificadoInvalidoException.class,
                () -> deviceServices.registrar(eu.getUserId().toString(), ca));
    }

    @Test
    void recusaTextoQueNaoEPem() {
        assertThrows(DeviceServices.CertificadoInvalidoException.class,
                () -> deviceServices.registrar(eu.getUserId().toString(), "nao sou um certificado"));
        assertThrows(DeviceServices.CertificadoInvalidoException.class,
                () -> deviceServices.registrar(eu.getUserId().toString(), "  "));
    }

    @Test
    void placaDeOutroUsuarioDaConflito() {
        User outro = new User(UUID.randomUUID());
        when(deviceRepository.findByNome("placa-teste")).thenReturn(Optional.of(placa("placa-teste", "abc", outro, true)));

        assertThrows(DeviceServices.PlacaDeOutroUsuarioException.class,
                () -> deviceServices.registrar(eu.getUserId().toString(), pemPlaca));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void mesmoDonoRenovaOCertificadoEReativa() {
        Device antiga = placa("placa-teste", "serial-antigo", eu, false);
        when(deviceRepository.findByNome("placa-teste")).thenReturn(Optional.of(antiga));

        DeviceDTO dto = deviceServices.registrar(eu.getUserId().toString(), pemPlaca);

        assertEquals(serialDaPlaca(), dto.certSerial());
        assertTrue(dto.ativo());
        assertEquals(7L, dto.id());
    }

    @Test
    void placaAtivaEAutenticadaEmNomeDoDono() {
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        Device cadastrada = placa("placa-teste", serialDaPlaca(), eu, true);
        when(deviceRepository.findByCertSerial(serialDaPlaca())).thenReturn(Optional.of(cadastrada));

        Device autenticada = deviceServices.autenticar(cert);

        assertSame(eu, autenticada.getDono());
        assertEquals("placa-teste", autenticada.getNome());
        assertNotNull(autenticada.getUltimoAcessoEm());
    }

    @Test
    void ultimoAcessoRecenteNaoEGravadoDeNovo() {
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        Device cadastrada = placa("placa-teste", serialDaPlaca(), eu, true);
        Instant agorinha = Instant.now().minusSeconds(5);
        cadastrada.setUltimoAcessoEm(agorinha);
        when(deviceRepository.findByCertSerial(serialDaPlaca())).thenReturn(Optional.of(cadastrada));

        deviceServices.autenticar(cert);

        assertEquals(agorinha, cadastrada.getUltimoAcessoEm());
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void placaDesativadaNaoEAutenticada() {
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        when(deviceRepository.findByCertSerial(serialDaPlaca()))
                .thenReturn(Optional.of(placa("placa-teste", serialDaPlaca(), eu, false)));

        assertThrows(DeviceServices.PlacaNaoAutorizadaException.class, () -> deviceServices.autenticar(cert));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void certificadoNaoCadastradoNaoEAutenticado() {
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        when(deviceRepository.findByCertSerial(serialDaPlaca())).thenReturn(Optional.empty());

        assertThrows(DeviceServices.PlacaNaoAutorizadaException.class, () -> deviceServices.autenticar(cert));
    }

    @Test
    void certificadoAntigoDepoisDaRenovacaoNaoEAutenticado() {
        // O serial do certificado apresentado pertence a outra placa (outro CN): recusa
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        when(deviceRepository.findByCertSerial(serialDaPlaca()))
                .thenReturn(Optional.of(placa("outra-placa", serialDaPlaca(), eu, true)));

        assertThrows(DeviceServices.PlacaNaoAutorizadaException.class, () -> deviceServices.autenticar(cert));
    }

    @Test
    void certificadoDeOutraCaNaoEAutenticado() throws IOException {
        X509Certificate outra = DeviceServices.lerPem(recurso("placa-outra-ca.pem"));
        assertThrows(DeviceServices.PlacaNaoAutorizadaException.class, () -> deviceServices.autenticar(outra));
        verify(deviceRepository, never()).findByCertSerial(any());
    }

    @Test
    void naoRevogaPlacaDeOutroUsuario() {
        User outro = new User(UUID.randomUUID());
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(placa("placa-teste", "abc", outro, true)));

        assertThrows(IllegalArgumentException.class,
                () -> deviceServices.definirAtivo(eu.getUserId().toString(), 7L, false));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void donoRevogaASuaPlaca() {
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(placa("placa-teste", "abc", eu, true)));

        DeviceDTO dto = deviceServices.definirAtivo(eu.getUserId().toString(), 7L, false);

        assertFalse(dto.ativo());
        verify(deviceRepository).save(any(Device.class));
    }

    // ---------- provisionamento e renovação (docs/RENOVACAO-CERT.md) ----------

    /** DeviceServices com a emissão de verdade (PKI de teste em memória). */
    private DeviceServices comPki(PkiDeTeste pki) {
        var certificados = new DeviceCertificadoServices(pki.devicesEmissora(), "60d", false);
        return new DeviceServices(deviceRepository, userRepository, devicesCa, certificados, "1h");
    }

    private static X509Certificate folha(String cadeia) {
        return DeviceServices.lerPem(cadeia);  // o primeiro certificado da cadeia
    }

    @Test
    void provisionaPlacaNovaPeloCsr() {
        PkiDeTeste pki = new PkiDeTeste();
        KeyPair chaves = PkiDeTeste.parEc("secp256r1");
        when(deviceRepository.findByNome("esp32-01")).thenReturn(Optional.empty());

        String cadeia = comPki(pki).provisionar(eu.getUserId().toString(), "esp32-01", PkiDeTeste.csr("esp32-01", chaves));

        X509Certificate cert = folha(cadeia);
        assertEquals(chaves.getPublic(), cert.getPublicKey());
        ArgumentCaptor<Device> salvo = ArgumentCaptor.forClass(Device.class);
        verify(deviceRepository).save(salvo.capture());
        Device d = salvo.getValue();
        assertEquals("esp32-01", d.getNome());
        assertSame(eu, d.getDono());
        assertEquals(DeviceServices.serial(cert), d.getCertSerial());
        assertEquals(cert.getNotAfter().toInstant(), d.getCertValidoAte());
        assertNotNull(d.getUltimaEmissaoEm());
        assertTrue(d.isAtivo());
    }

    @Test
    void provisionarRecusaCnDiferenteDoNome() {
        PkiDeTeste pki = new PkiDeTeste();
        String csr = PkiDeTeste.csr("outra", PkiDeTeste.parEc("secp256r1"));
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class,
                () -> comPki(pki).provisionar(eu.getUserId().toString(), "esp32-01", csr));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void provisionarPlacaDeOutroUsuarioDaConflito() {
        PkiDeTeste pki = new PkiDeTeste();
        User outro = new User(UUID.randomUUID());
        when(deviceRepository.findByNome("esp32-01")).thenReturn(Optional.of(placa("esp32-01", "abc", outro, true)));
        String csr = PkiDeTeste.csr("esp32-01", PkiDeTeste.parEc("secp256r1"));
        assertThrows(DeviceServices.PlacaDeOutroUsuarioException.class,
                () -> comPki(pki).provisionar(eu.getUserId().toString(), "esp32-01", csr));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void reprovisionarApagaPendenteEAnteriorEReativa() {
        PkiDeTeste pki = new PkiDeTeste();
        Device existente = placa("esp32-01", "abc", eu, false);
        existente.setCertSerialPendente("def");
        existente.setCertPendentePem("PEM");
        existente.setCertSerialAnterior("123");
        when(deviceRepository.findByNome("esp32-01")).thenReturn(Optional.of(existente));

        comPki(pki).provisionar(eu.getUserId().toString(), "esp32-01", PkiDeTeste.csr("esp32-01", PkiDeTeste.parEc("secp256r1")));

        assertNotEquals("abc", existente.getCertSerial());
        assertEquals(null, existente.getCertSerialPendente());
        assertEquals(null, existente.getCertPendentePem());
        assertEquals(null, existente.getCertSerialAnterior());
        assertTrue(existente.isAtivo());
    }

    @Test
    void renovarDeixaONovoPendenteEOAtualValendo() {
        PkiDeTeste pki = new PkiDeTeste();
        Device d = placa("esp32-01", "abc", eu, true);
        d.setUltimaEmissaoEm(Instant.now().minus(Duration.ofDays(40)));
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(d));
        KeyPair nova = PkiDeTeste.parEc("secp256r1");

        String cadeia = comPki(pki).renovar(7L, PkiDeTeste.csr("esp32-01", nova), "192.168.1.4");

        X509Certificate cert = folha(cadeia);
        assertEquals(nova.getPublic(), cert.getPublicKey());
        assertEquals("abc", d.getCertSerial(), "o atual continua valendo");
        assertEquals(DeviceServices.serial(cert), d.getCertSerialPendente());
        assertEquals(cert.getNotAfter().toInstant(), d.getCertPendenteValidoAte());
        assertEquals(cadeia, d.getCertPendentePem());
        assertTrue(d.getUltimaEmissaoEm().isAfter(Instant.now().minusSeconds(5)));
    }

    @Test
    void renovarDeNovoComAMesmaChaveDevolveOMesmoCertificado() {
        PkiDeTeste pki = new PkiDeTeste();
        Device d = placa("esp32-01", "abc", eu, true);
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(d));
        KeyPair nova = PkiDeTeste.parEc("secp256r1");
        DeviceServices servico = comPki(pki);

        String primeira = servico.renovar(7L, PkiDeTeste.csr("esp32-01", nova), "ip");
        // a resposta se perdeu: a placa repete logo depois, com a mesma chave (sem 429)
        String segunda = servico.renovar(7L, PkiDeTeste.csr("esp32-01", nova), "ip");

        assertEquals(primeira, segunda);
    }

    @Test
    void renovarComOutraChaveAntesDoIntervaloDa429() {
        PkiDeTeste pki = new PkiDeTeste();
        Device d = placa("esp32-01", "abc", eu, true);
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(d));
        DeviceServices servico = comPki(pki);
        servico.renovar(7L, PkiDeTeste.csr("esp32-01", PkiDeTeste.parEc("secp256r1")), "ip");

        var e = assertThrows(DeviceServices.RenovacaoAntecipadaException.class,
                () -> servico.renovar(7L, PkiDeTeste.csr("esp32-01", PkiDeTeste.parEc("secp256r1")), "ip"));
        assertTrue(e.getEspera().compareTo(Duration.ofMinutes(59)) > 0);
    }

    @Test
    void renovarRecusaCsrDeOutraPlaca() {
        PkiDeTeste pki = new PkiDeTeste();
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(placa("esp32-01", "abc", eu, true)));
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class,
                () -> comPki(pki).renovar(7L, PkiDeTeste.csr("esp32-02", PkiDeTeste.parEc("secp256r1")), "ip"));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void placaDesativadaNaoRenova() {
        PkiDeTeste pki = new PkiDeTeste();
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(placa("esp32-01", "abc", eu, false)));
        assertThrows(DeviceServices.PlacaNaoAutorizadaException.class,
                () -> comPki(pki).renovar(7L, PkiDeTeste.csr("esp32-01", PkiDeTeste.parEc("secp256r1")), "ip"));
    }

    @Test
    void pendenteEAceitoEPromovidoNoPrimeiroUso() {
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        Device d = placa("placa-teste", "antigo", eu, true);
        d.setCertSerialPendente(serialDaPlaca());
        d.setCertPendenteValidoAte(cert.getNotAfter().toInstant());
        d.setCertPendentePem(pemPlaca);
        when(deviceRepository.findByCertSerial(serialDaPlaca())).thenReturn(Optional.empty());
        when(deviceRepository.findByCertSerialPendente(serialDaPlaca())).thenReturn(Optional.of(d));

        Device autenticada = deviceServices.autenticar(cert);

        assertSame(d, autenticada);
        assertEquals(serialDaPlaca(), d.getCertSerial());
        assertEquals("antigo", d.getCertSerialAnterior());
        assertEquals(cert.getNotAfter().toInstant(), d.getCertValidoAte());
        assertEquals(null, d.getCertSerialPendente());
        assertEquals(null, d.getCertPendentePem());
    }

    @Test
    void certificadoAnteriorDepoisDaPromocaoDesativaAPlacaComoClone() {
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        Device d = placa("placa-teste", "novo", eu, true);
        d.setCertSerialAnterior(serialDaPlaca());
        d.setCertSerialPendente("pendente");
        when(deviceRepository.findByCertSerial(serialDaPlaca())).thenReturn(Optional.empty());
        when(deviceRepository.findByCertSerialAnterior(serialDaPlaca())).thenReturn(Optional.of(d));

        var e = assertThrows(DeviceServices.PlacaNaoAutorizadaException.class, () -> deviceServices.autenticar(cert));

        assertTrue(e.getMessage().contains("clone"));
        assertFalse(d.isAtivo());
        assertEquals(null, d.getCertSerialPendente());
        verify(deviceRepository).save(d);
    }

    @Test
    void pendenteDePlacaDesativadaNaoEPromovido() {
        X509Certificate cert = DeviceServices.lerPem(pemPlaca);
        Device d = placa("placa-teste", "antigo", eu, false);
        d.setCertSerialPendente(serialDaPlaca());
        when(deviceRepository.findByCertSerial(serialDaPlaca())).thenReturn(Optional.empty());
        when(deviceRepository.findByCertSerialPendente(serialDaPlaca())).thenReturn(Optional.of(d));

        assertThrows(DeviceServices.PlacaNaoAutorizadaException.class, () -> deviceServices.autenticar(cert));
        assertEquals("antigo", d.getCertSerial());
    }

    @Test
    void revogarApagaOPendente() {
        Device d = placa("placa-teste", "abc", eu, true);
        d.setCertSerialPendente("def");
        d.setCertPendentePem("PEM");
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(d));

        deviceServices.definirAtivo(eu.getUserId().toString(), 7L, false);

        assertEquals(null, d.getCertSerialPendente());
        assertEquals(null, d.getCertPendentePem());
    }
}
