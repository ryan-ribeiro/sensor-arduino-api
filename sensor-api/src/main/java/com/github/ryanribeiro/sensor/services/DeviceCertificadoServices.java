package com.github.ryanribeiro.sensor.services;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import org.bouncycastle.asn1.sec.SECObjectIdentifiers;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.PKCSException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.stereotype.Service;

import com.github.ryanribeiro.sensor.config.DevicesEmissora;

/**
 * Emite os certificados das placas a partir de um CSR (PKCS#10) gerado na
 * própria placa (docs/RENOVACAO-CERT.md do bipe-esp32). Do CSR só valem a
 * chave pública e o CN: o resto do certificado é decidido aqui.
 */
@Service
public class DeviceCertificadoServices {

    private static final Logger log = LoggerFactory.getLogger(DeviceCertificadoServices.class);

    static final Duration VALIDADE_MINIMA = Duration.ofDays(30);
    static final Duration VALIDADE_MAXIMA = Duration.ofDays(90);
    /** Tolera o relógio da placa (ou da API) um pouco atrasado. */
    static final Duration TOLERANCIA_RELOGIO = Duration.ofMinutes(5);
    static final int CSR_MAX = 4096;
    static final String ORGANIZACAO = "bipe-esp32";

    /** CSR que não serve para emitir um certificado de placa. */
    public static class CsrInvalidoException extends RuntimeException {
        public CsrInvalidoException(String msg) { super(msg); }
    }

    /** O CSR lido e conferido: a chave (prova de posse conferida) e o CN pedido. */
    public record Csr(PublicKey chave, String cn) {}

    private final DevicesEmissora emissora;
    private final Duration validade;
    private final SecureRandom aleatorio = new SecureRandom();

    public DeviceCertificadoServices(DevicesEmissora emissora,
            @Value("${devices.cert-validade:60d}") String validade,
            @Value("${devices.permitir-validade-curta:false}") boolean permitirCurta) {
        this.emissora = emissora;
        this.validade = DurationStyle.detectAndParse(validade);
        validarValidade(this.validade, permitirCurta);
    }

    /** A API não sobe com validade fora de 30 a 90 dias (só testes podem encurtar). */
    static void validarValidade(Duration validade, boolean permitirCurta) {
        if (validade.compareTo(VALIDADE_MAXIMA) > 0) {
            throw new IllegalStateException("devices.cert-validade acima de 90 dias: " + validade);
        }
        if (permitirCurta) {
            if (validade.compareTo(Duration.ofMinutes(1)) < 0) {
                throw new IllegalStateException("devices.cert-validade abaixo de 1 minuto: " + validade);
            }
            log.warn("devices.permitir-validade-curta ligado: certificados de placa com {} (só para testes)", validade);
        } else if (validade.compareTo(VALIDADE_MINIMA) < 0) {
            throw new IllegalStateException("devices.cert-validade abaixo de 30 dias: " + validade
                    + " (para testes, devices.permitir-validade-curta=true)");
        }
    }

    public Duration getValidade() { return validade; }

    /** Lê o CSR e confere a assinatura (posse da chave), o tipo da chave e o CN. */
    public Csr lerCsr(String pem) {
        if (pem == null || pem.isBlank() || pem.length() > CSR_MAX) {
            throw new CsrInvalidoException("envie o CSR da placa em PEM (até 4 KB)");
        }
        PKCS10CertificationRequest csr;
        try (PEMParser parser = new PEMParser(new StringReader(pem.trim()))) {
            Object lido = parser.readObject();
            if (!(lido instanceof PKCS10CertificationRequest p)) throw new CsrInvalidoException("não é um CSR em PEM");
            csr = p;
        } catch (IOException | RuntimeException e) {
            if (e instanceof CsrInvalidoException c) throw c;
            throw new CsrInvalidoException("não é um CSR em PEM");
        }
        SubjectPublicKeyInfo spki = csr.getSubjectPublicKeyInfo();
        if (!X9ObjectIdentifiers.id_ecPublicKey.equals(spki.getAlgorithm().getAlgorithm())
                || !SECObjectIdentifiers.secp256r1.equals(spki.getAlgorithm().getParameters())) {
            throw new CsrInvalidoException("a chave da placa precisa ser ECDSA P-256");
        }
        // a chave pela fábrica "EC" do JDK (a do OID id_ecPublicKey não existe no SunEC)
        PublicKey chave;
        try {
            chave = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(spki.getEncoded()));
        } catch (IOException | GeneralSecurityException e) {
            throw new CsrInvalidoException("chave do CSR inválida");
        }
        boolean assinaturaOk;
        try {
            assinaturaOk = csr.isSignatureValid(new JcaContentVerifierProviderBuilder().build(chave));
        } catch (OperatorCreationException | PKCSException e) {
            assinaturaOk = false;
        }
        if (!assinaturaOk) throw new CsrInvalidoException("assinatura do CSR não confere");
        return new Csr(chave, cn(csr.getSubject()));
    }

    private static String cn(X500Name nome) {
        RDN[] cns = nome.getRDNs(BCStyle.CN);
        if (cns.length != 1) throw new CsrInvalidoException("o CSR precisa ter um CN (o nome da placa)");
        return IETFUtils.valueToString(cns[0].getFirst().getValue());
    }

    /**
     * Emite o certificado da placa: CN = nome, O = bipe-esp32, clientAuth,
     * serial aleatório de 128 bits e a validade configurada (nunca além da
     * validade da emissora).
     */
    public X509Certificate emitir(String nome, PublicKey chave) {
        DevicesEmissora.Emissora ca = emissora.obter();
        Instant agora = Instant.now();
        Instant inicio = agora.minus(TOLERANCIA_RELOGIO);
        Instant fim = agora.plus(validade);
        Instant fimDaCa = ca.certificado().getNotAfter().toInstant();
        if (fim.isAfter(fimDaCa)) fim = fimDaCa;
        if (!fim.isAfter(agora)) throw new IllegalStateException("a CA emissora das placas venceu");

        X500Name sujeito = new X500NameBuilder(BCStyle.INSTANCE)
                .addRDN(BCStyle.CN, nome)
                .addRDN(BCStyle.O, ORGANIZACAO)
                .build();
        BigInteger serial = new BigInteger(128, aleatorio).setBit(127);  // positivo, sempre 128 bits
        try {
            JcaX509ExtensionUtils ext = new JcaX509ExtensionUtils();
            X509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(ca.certificado(), serial,
                    Date.from(inicio), Date.from(fim), sujeito, chave)
                    .addExtension(Extension.basicConstraints, true, new BasicConstraints(false))
                    .addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature))
                    .addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_clientAuth))
                    .addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(chave))
                    .addExtension(Extension.authorityKeyIdentifier, false,
                            ext.createAuthorityKeyIdentifier(ca.certificado()));
            ContentSigner assinador = new JcaContentSignerBuilder(algoritmo(ca)).build(ca.chave());
            return new JcaX509CertificateConverter().getCertificate(b.build(assinador));
        } catch (Exception e) {
            throw new IllegalStateException("falha ao emitir o certificado da placa " + nome, e);
        }
    }

    private static String algoritmo(DevicesEmissora.Emissora ca) {
        return "EC".equals(ca.chave().getAlgorithm()) ? "SHA256withECDSA" : "SHA256withRSA";
    }

    /** Folha + emissora em PEM: o que a placa usa no handshake (a 8444 confia só na raiz). */
    public String cadeiaPem(X509Certificate folha) {
        return pem(folha) + pem(emissora.obter().certificado());
    }

    static String pem(X509Certificate cert) {
        StringWriter out = new StringWriter();
        try (JcaPEMWriter w = new JcaPEMWriter(out)) {
            w.writeObject(cert);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toString().replace("\r\n", "\n");
    }
}
