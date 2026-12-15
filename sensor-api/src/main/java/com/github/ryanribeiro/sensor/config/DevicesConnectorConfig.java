package com.github.ryanribeiro.sensor.config;

import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Porta das placas (etapa 3 da spec docs/SEGURANCA.md do bipe-esp32): um
 * segundo conector HTTPS que EXIGE certificado de cliente emitido pela CA DAS
 * PLACAS (separada da CA que emitiu o certificado do servidor). Uma conexão sem certificado, ou com certificado de outra CA, cai no
 * handshake TLS e nunca chega ao Spring. Depois, cada requisição é autenticada
 * pelo certificado (PlacaAutenticacaoFilter, na cadeia própria desta porta em
 * SecurityConfig), sem JWT.
 *
 * A porta principal (server.port, 8443) continua só com TLS de servidor, para
 * o Swagger, o navegador e os testes manuais.
 *
 * O TLS termina no próprio Tomcat, então o certificado da placa chega ao
 * Spring como atributo da requisição (jakarta.servlet.request.X509Certificate),
 * e não por header: não há header X-Client-Cert-* que alguém possa forjar.
 */
@Configuration
@ConditionalOnProperty(name = "devices.enabled", havingValue = "true")
public class DevicesConnectorConfig {

    // As mesmas suítes da porta principal: ECDHE + AES-GCM ou ChaCha20-Poly1305
    private static final String CIFRAS = String.join(",",
            "TLS_AES_128_GCM_SHA256", "TLS_AES_256_GCM_SHA384", "TLS_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256", "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256");

    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> conectorDasPlacas(
            @Value("${devices.port}") int porta,
            @Value("${server.ssl.key-store}") String keystore,
            @Value("${server.ssl.key-store-password}") String keystoreSenha,
            @Value("${server.ssl.key-alias}") String alias,
            @Value("${devices.truststore}") String truststore,
            @Value("${devices.truststore-password}") String truststoreSenha) {
        return factory -> factory.addAdditionalTomcatConnectors(
                conector(porta, semPrefixoFile(keystore), keystoreSenha, alias,
                        semPrefixoFile(truststore), truststoreSenha));
    }

    // "file:C:/..." (formato do Spring) -> "C:/..." (formato do Tomcat)
    static String semPrefixoFile(String caminho) {
        return caminho.startsWith("file:") ? caminho.substring("file:".length()) : caminho;
    }

    private static Connector conector(int porta, String keystore, String keystoreSenha, String alias,
                                      String truststore, String truststoreSenha) {
        Connector conector = new Connector(Http11NioProtocol.class.getName());
        conector.setPort(porta);
        conector.setScheme("https");
        conector.setSecure(true);

        Http11NioProtocol protocolo = (Http11NioProtocol) conector.getProtocolHandler();
        protocolo.setSSLEnabled(true);

        SSLHostConfig tls = new SSLHostConfig();
        tls.setProtocols("TLSv1.2,TLSv1.3");
        tls.setCiphers(CIFRAS);
        // "required": sem certificado de cliente válido, o handshake falha
        tls.setCertificateVerification("required");
        tls.setTruststoreFile(truststore);
        tls.setTruststorePassword(truststoreSenha);
        tls.setTruststoreType("PKCS12");

        // o certificado do servidor é o mesmo da porta principal
        SSLHostConfigCertificate servidor =
                new SSLHostConfigCertificate(tls, SSLHostConfigCertificate.Type.UNDEFINED);
        servidor.setCertificateKeystoreFile(keystore);
        servidor.setCertificateKeystorePassword(keystoreSenha);
        servidor.setCertificateKeystoreType("PKCS12");
        servidor.setCertificateKeyAlias(alias);
        tls.addCertificate(servidor);

        protocolo.addSslHostConfig(tls);
        return conector;
    }
}
