package com.github.ryanribeiro.sensor.services;

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringWriter;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;

import com.github.ryanribeiro.sensor.config.DevicesEmissora;

/**
 * PKI só de teste, criada em memória a cada execução (nenhuma chave vai para o
 * git): raiz das placas v2 -> CA emissora, e CSRs como os da placa.
 */
final class PkiDeTeste {

    static final String SENHA = "senha-de-teste";

    final KeyPair raizChaves = parEc("secp256r1");
    final X509Certificate raiz;
    final KeyPair emissoraChaves = parEc("secp256r1");
    final X509Certificate emissora;
    final Path keystoreEmissora;

    PkiDeTeste() {
        this(Duration.ofDays(730));
    }

    PkiDeTeste(Duration validadeEmissora) {
        try {
            raiz = ca("CN=Raiz de Teste,O=bipe-esp32", raizChaves, "CN=Raiz de Teste,O=bipe-esp32",
                    raizChaves, Duration.ofDays(3650), 1);
            emissora = ca("CN=Emissora de Teste,O=bipe-esp32", emissoraChaves, "CN=Raiz de Teste,O=bipe-esp32",
                    raizChaves, validadeEmissora, 0);
            keystoreEmissora = Files.createTempFile("emissora-teste", ".p12");
            keystoreEmissora.toFile().deleteOnExit();
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(null, null);
            ks.setKeyEntry("emissora", emissoraChaves.getPrivate(), SENHA.toCharArray(),
                    new Certificate[] {emissora, raiz});
            try (OutputStream out = Files.newOutputStream(keystoreEmissora)) {
                ks.store(out, SENHA.toCharArray());
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    DevicesEmissora devicesEmissora() {
        return new DevicesEmissora("file:" + keystoreEmissora, SENHA);
    }

    static KeyPair parEc(String curva) {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec(curva));
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static KeyPair parRsa() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static X509Certificate ca(String sujeito, KeyPair chaves, String emissor, KeyPair chavesEmissor,
                                      Duration validade, int pathlen) throws Exception {
        Instant agora = Instant.now();
        var b = new JcaX509v3CertificateBuilder(new X500Name(emissor), BigInteger.valueOf(agora.toEpochMilli()),
                Date.from(agora.minusSeconds(60)), Date.from(agora.plus(validade)), new X500Name(sujeito),
                chaves.getPublic())
                .addExtension(Extension.basicConstraints, true, new BasicConstraints(pathlen))
                .addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        return new JcaX509CertificateConverter().getCertificate(
                b.build(new JcaContentSignerBuilder("SHA256withECDSA").build(chavesEmissor.getPrivate())));
    }

    /** CSR como o firmware gera: CN = nome, O = bipe-esp32, sem extensões. */
    static String csr(String cn, KeyPair chaves) {
        String alg = "EC".equals(chaves.getPrivate().getAlgorithm()) ? "SHA256withECDSA" : "SHA256withRSA";
        try {
            PKCS10CertificationRequest csr = new JcaPKCS10CertificationRequestBuilder(
                    new X500Name("CN=" + cn + ",O=bipe-esp32"), chaves.getPublic())
                    .build(new JcaContentSignerBuilder(alg).build(chaves.getPrivate()));
            return pem(csr);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** CSR com a assinatura de OUTRA chave (sem prova de posse). */
    static String csrComAssinaturaErrada(String cn) {
        KeyPair chave = parEc("secp256r1");
        KeyPair outra = parEc("secp256r1");
        try {
            PKCS10CertificationRequest csr = new JcaPKCS10CertificationRequestBuilder(
                    new X500Name("CN=" + cn + ",O=bipe-esp32"), chave.getPublic())
                    .build(new JcaContentSignerBuilder("SHA256withECDSA").build(outra.getPrivate()));
            return pem(csr);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String pem(Object o) {
        StringWriter out = new StringWriter();
        try (JcaPEMWriter w = new JcaPEMWriter(out)) {
            w.writeObject(o);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toString();
    }
}
