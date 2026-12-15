package com.github.ryanribeiro.sensor.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * CA EMISSORA das placas (docs/RENOVACAO-CERT.md do bipe-esp32): a
 * intermediária, assinada pela raiz das placas v2 (que fica offline), cuja
 * chave a API usa para emitir os certificados das placas a partir do CSR.
 *
 * Lida na primeira vez que é usada: a aplicação (e os testes) sobem mesmo sem
 * o arquivo; só a emissão falha. Sem senha configurada, não há emissora.
 */
@Component
public class DevicesEmissora {

    /** A chave e o certificado da emissora. */
    public record Emissora(PrivateKey chave, X509Certificate certificado) {}

    private final String keystore;
    private final String senha;
    private volatile Emissora emissora;

    public DevicesEmissora(@Value("${devices.emissora.keystore:}") String keystore,
                           @Value("${devices.emissora.password:}") String senha) {
        this.keystore = DevicesConnectorConfig.semPrefixoFile(keystore);
        this.senha = senha;
    }

    /** true se há keystore e senha configurados (não confere se o arquivo abre). */
    public boolean configurada() {
        return !keystore.isBlank() && !senha.isBlank();
    }

    /** A emissora; IllegalStateException se não estiver configurada ou não abrir. */
    public Emissora obter() {
        Emissora atual = emissora;
        if (atual == null) {
            atual = carregar();
            emissora = atual;
        }
        return atual;
    }

    /** O certificado da emissora, se ela estiver configurada e abrir. */
    public Optional<X509Certificate> certificado() {
        if (!configurada()) return Optional.empty();
        try {
            return Optional.of(obter().certificado());
        } catch (IllegalStateException e) {
            return Optional.empty();
        }
    }

    private Emissora carregar() {
        if (!configurada()) {
            throw new IllegalStateException("CA emissora das placas não configurada "
                    + "(devices.emissora.keystore e DEVICES_EMISSORA_PASSWORD)");
        }
        try (InputStream in = new FileInputStream(keystore)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(in, senha.toCharArray());
            for (String alias : Collections.list(ks.aliases())) {
                if (!ks.isKeyEntry(alias)) continue;
                Certificate c = ks.getCertificate(alias);
                if (c instanceof X509Certificate cert && cert.getBasicConstraints() >= 0) {
                    PrivateKey chave = (PrivateKey) ks.getKey(alias, senha.toCharArray());
                    return new Emissora(chave, cert);
                }
            }
            throw new IllegalStateException("keystore da emissora sem chave de CA: " + keystore);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("não foi possível ler a CA emissora das placas: " + keystore, e);
        }
    }
}
