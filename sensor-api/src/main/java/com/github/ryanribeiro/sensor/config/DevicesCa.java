package com.github.ryanribeiro.sensor.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * As CAs que podem emitir certificados de placa: as do truststore da porta
 * das placas (DevicesConnectorConfig) e a CA emissora (DevicesEmissora), se
 * ela foi assinada por uma delas. Lidas na primeira vez que são usadas, para
 * a aplicação (e os testes) subirem mesmo sem os arquivos.
 */
@Component
public class DevicesCa {

    private final String truststore;
    private final String senha;
    private final DevicesEmissora emissora;
    private volatile List<X509Certificate> cas;

    public DevicesCa(@Value("${devices.truststore:}") String truststore,
                     @Value("${devices.truststore-password:}") String senha,
                     DevicesEmissora emissora) {
        this.truststore = DevicesConnectorConfig.semPrefixoFile(truststore);
        this.senha = senha;
        this.emissora = emissora;
    }

    public List<X509Certificate> certificados() {
        List<X509Certificate> atual = cas;
        if (atual == null) {
            atual = carregar();
            cas = atual;
        }
        return atual;
    }

    private List<X509Certificate> carregar() {
        if (truststore.isBlank()) throw new IllegalStateException("devices.truststore não configurado");
        try (InputStream in = new FileInputStream(truststore)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(in, senha.toCharArray());
            List<X509Certificate> lista = new ArrayList<>();
            for (String alias : Collections.list(ks.aliases())) {
                Certificate c = ks.getCertificate(alias);
                if (ks.isCertificateEntry(alias) && c instanceof X509Certificate x509) lista.add(x509);
            }
            if (lista.isEmpty()) throw new IllegalStateException("truststore sem CA: " + truststore);
            // a emissora só vale se uma raiz do truststore a assinou
            emissora.certificado()
                    .filter(e -> lista.stream().anyMatch(raiz -> assinadaPor(e, raiz)))
                    .ifPresent(lista::add);
            return List.copyOf(lista);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("não foi possível ler o truststore das placas: " + truststore, e);
        }
    }

    static boolean assinadaPor(X509Certificate cert, X509Certificate ca) {
        if (!cert.getIssuerX500Principal().equals(ca.getSubjectX500Principal())) return false;
        try {
            cert.verify(ca.getPublicKey());
            return true;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
