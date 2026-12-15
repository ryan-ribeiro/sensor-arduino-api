package com.github.ryanribeiro.sensor.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.Extensions;
import org.bouncycastle.asn1.x509.ExtensionsGenerator;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;
import org.junit.jupiter.api.Test;

class DeviceCertificadoServicesTest {

    private final PkiDeTeste pki = new PkiDeTeste();
    private final DeviceCertificadoServices servico =
            new DeviceCertificadoServices(pki.devicesEmissora(), "60d", false);

    private X509Certificate emitirPara(String nome, KeyPair chaves) {
        DeviceCertificadoServices.Csr csr = servico.lerCsr(PkiDeTeste.csr(nome, chaves));
        return servico.emitir(csr.cn(), csr.chave());
    }

    @Test
    void emiteComAsExtensoesEAValidadeCertas() throws Exception {
        KeyPair placa = PkiDeTeste.parEc("secp256r1");
        Instant antes = Instant.now();
        X509Certificate cert = emitirPara("esp32-01", placa);

        cert.verify(pki.emissora.getPublicKey());
        assertEquals(pki.emissora.getSubjectX500Principal(), cert.getIssuerX500Principal());
        assertEquals(placa.getPublic(), cert.getPublicKey());
        assertEquals("esp32-01", DeviceServices.nomeDaPlaca(cert));
        assertTrue(cert.getSubjectX500Principal().getName().contains("O=bipe-esp32"));
        assertEquals(-1, cert.getBasicConstraints(), "não é CA");
        assertTrue(cert.getKeyUsage()[0], "digitalSignature");
        assertEquals(List.of(DeviceServices.EKU_CLIENT_AUTH), cert.getExtendedKeyUsage());
        assertTrue(cert.getCriticalExtensionOIDs().contains(Extension.basicConstraints.getId()));
        assertTrue(cert.getCriticalExtensionOIDs().contains(Extension.keyUsage.getId()));
        assertTrue(cert.getSerialNumber().bitLength() == 128, "serial de 128 bits");

        Duration vida = Duration.between(cert.getNotBefore().toInstant(), cert.getNotAfter().toInstant());
        assertTrue(vida.compareTo(Duration.ofDays(60)) >= 0 && vida.compareTo(Duration.ofDays(60).plusMinutes(6)) <= 0,
                "60 dias + tolerância de relógio: " + vida);
        assertTrue(cert.getNotBefore().toInstant().isBefore(antes), "notBefore um pouco no passado");
    }

    @Test
    void serialMudaACadaEmissao() {
        KeyPair placa = PkiDeTeste.parEc("secp256r1");
        assertNotEquals(emitirPara("esp32-01", placa).getSerialNumber(), emitirPara("esp32-01", placa).getSerialNumber());
    }

    @Test
    void cadeiaTemAFolhaEAEmissora() throws Exception {
        X509Certificate folha = emitirPara("esp32-01", PkiDeTeste.parEc("secp256r1"));
        String cadeia = servico.cadeiaPem(folha);
        var certs = CertificateFactory.getInstance("X.509")
                .generateCertificates(new ByteArrayInputStream(cadeia.getBytes(StandardCharsets.US_ASCII)));
        assertEquals(List.of(folha, pki.emissora), List.copyOf(certs));
        assertFalse(cadeia.contains("\r"), "PEM com \\n, como o firmware espera");
    }

    @Test
    void recusaCsrComAssinaturaInvalida() {
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class,
                () -> servico.lerCsr(PkiDeTeste.csrComAssinaturaErrada("esp32-01")));
    }

    @Test
    void recusaChaveRsaEP384() {
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class,
                () -> servico.lerCsr(PkiDeTeste.csr("esp32-01", PkiDeTeste.parRsa())));
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class,
                () -> servico.lerCsr(PkiDeTeste.csr("esp32-01", PkiDeTeste.parEc("secp384r1"))));
    }

    @Test
    void recusaTextoQueNaoECsrECsrGrande() {
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class, () -> servico.lerCsr("oi"));
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class, () -> servico.lerCsr(""));
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class,
                () -> servico.lerCsr("x".repeat(DeviceCertificadoServices.CSR_MAX + 1)));
        // um certificado não é um CSR
        assertThrows(DeviceCertificadoServices.CsrInvalidoException.class,
                () -> servico.lerCsr(PkiDeTeste.pem(pki.emissora)));
    }

    @Test
    void ignoraAsExtensoesPedidasNoCsr() throws Exception {
        KeyPair chaves = PkiDeTeste.parEc("secp256r1");
        ExtensionsGenerator pedidas = new ExtensionsGenerator();
        // pede para ser CA e um SAN: nada disso pode ir para o certificado
        pedidas.addExtension(Extension.basicConstraints, true,
                new org.bouncycastle.asn1.x509.BasicConstraints(true));
        pedidas.addExtension(Extension.subjectAlternativeName, false,
                new GeneralNames(new GeneralName(GeneralName.dNSName, "api.exemplo")));
        Extensions ext = pedidas.generate();
        var csr = new JcaPKCS10CertificationRequestBuilder(new X500Name("CN=esp32-01,O=bipe-esp32"), chaves.getPublic())
                .addAttribute(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest, ext)
                .build(new JcaContentSignerBuilder("SHA256withECDSA").build(chaves.getPrivate()));

        DeviceCertificadoServices.Csr lido = servico.lerCsr(PkiDeTeste.pem(csr));
        X509Certificate cert = servico.emitir(lido.cn(), lido.chave());
        assertEquals(-1, cert.getBasicConstraints());
        assertEquals(null, cert.getSubjectAlternativeNames());
    }

    @Test
    void naoPassaDaValidadeDaEmissora() {
        PkiDeTeste curta = new PkiDeTeste(Duration.ofDays(10));
        var s = new DeviceCertificadoServices(curta.devicesEmissora(), "60d", false);
        KeyPair chaves = PkiDeTeste.parEc("secp256r1");
        var csr = s.lerCsr(PkiDeTeste.csr("esp32-01", chaves));
        X509Certificate cert = s.emitir(csr.cn(), csr.chave());
        assertEquals(curta.emissora.getNotAfter(), cert.getNotAfter());
    }

    @Test
    void naoSobeComValidadeForaDe30A90Dias() {
        assertThrows(IllegalStateException.class, () -> new DeviceCertificadoServices(pki.devicesEmissora(), "29d", false));
        assertThrows(IllegalStateException.class, () -> new DeviceCertificadoServices(pki.devicesEmissora(), "91d", false));
        assertThrows(IllegalStateException.class, () -> new DeviceCertificadoServices(pki.devicesEmissora(), "15m", false));
        assertThrows(IllegalStateException.class, () -> new DeviceCertificadoServices(pki.devicesEmissora(), "91d", true));
        new DeviceCertificadoServices(pki.devicesEmissora(), "30d", false);
        new DeviceCertificadoServices(pki.devicesEmissora(), "90d", false);
        // só o perfil de teste encurta
        assertEquals(Duration.ofMinutes(15),
                new DeviceCertificadoServices(pki.devicesEmissora(), "15m", true).getValidade());
    }

    @Test
    void semEmissoraConfiguradaNaoEmite() {
        var s = new DeviceCertificadoServices(new com.github.ryanribeiro.sensor.config.DevicesEmissora("", ""), "60d", false);
        var csr = s.lerCsr(PkiDeTeste.csr("esp32-01", PkiDeTeste.parEc("secp256r1")));
        assertThrows(IllegalStateException.class, () -> s.emitir(csr.cn(), csr.chave()));
    }
}
