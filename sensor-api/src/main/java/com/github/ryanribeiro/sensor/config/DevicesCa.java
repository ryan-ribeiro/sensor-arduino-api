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
 * As CAs que podem emitir certificados de placa: as mesmas do truststore da
 * porta das placas (DevicesConnectorConfig). Lidas na primeira vez que são
 * usadas, para a aplicação (e os testes) subirem mesmo sem o arquivo.
 */
@Component
public class DevicesCa {

    private final String truststore;
    private final String senha;
    private volatile List<X509Certificate> cas;

    public DevicesCa(@Value("${devices.truststore:}") String truststore,
                     @Value("${devices.truststore-password:}") String senha) {
        this.truststore = DevicesConnectorConfig.semPrefixoFile(truststore);
        this.senha = senha;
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
            return List.copyOf(lista);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("não foi possível ler o truststore das placas: " + truststore, e);
        }
    }
}
