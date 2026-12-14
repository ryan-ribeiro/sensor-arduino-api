package com.github.ryanribeiro.sensor.services;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.github.ryanribeiro.sensor.config.DevicesCa;
import com.github.ryanribeiro.sensor.domain.Device;
import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.dto.DeviceDTO;
import com.github.ryanribeiro.sensor.repository.DeviceRepository;
import com.github.ryanribeiro.sensor.repository.UserRepository;

/**
 * Placas com certificado próprio (etapa 3, mTLS). O certificado substitui a
 * senha e o token: na porta das placas, cada requisição é autenticada pelo
 * certificado do handshake (PlacaAutenticacaoFilter), sem JWT.
 */
@Service
public class DeviceServices {

    /** De quanto em quanto tempo, no máximo, o último acesso da placa é gravado. */
    static final Duration INTERVALO_ULTIMO_ACESSO = Duration.ofMinutes(1);
    static final String EKU_CLIENT_AUTH = "1.3.6.1.5.5.7.3.2";
    private static final Pattern NOME_VALIDO = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final int PEM_MAX = 8192;

    /** Certificado que não serve como certificado de placa. */
    public static class CertificadoInvalidoException extends RuntimeException {
        public CertificadoInvalidoException(String msg) { super(msg); }
    }

    /** O nome (CN) já é de uma placa de outro usuário. */
    public static class PlacaDeOutroUsuarioException extends RuntimeException {
        public PlacaDeOutroUsuarioException(String msg) { super(msg); }
    }

    /** Certificado válido na CA, mas sem placa ativa cadastrada com ele. */
    public static class PlacaNaoAutorizadaException extends RuntimeException {
        public PlacaNaoAutorizadaException(String msg) { super(msg); }
    }

    private final DeviceRepository deviceRepository;
    private final UserRepository userRepository;
    private final DevicesCa devicesCa;

    public DeviceServices(DeviceRepository deviceRepository, UserRepository userRepository,
                          DevicesCa devicesCa) {
        this.deviceRepository = deviceRepository;
        this.userRepository = userRepository;
        this.devicesCa = devicesCa;
    }

    /**
     * Cadastra (ou renova) a placa do certificado para o usuário do token.
     * Renovar = mesmo CN, mesmo dono, certificado novo: o serial antigo para de valer.
     */
    @Transactional
    public DeviceDTO registrar(String userId, String pem) {
        User dono = userRepository.findByUserId(UUID.fromString(userId))
                .orElseThrow(() -> new IllegalArgumentException("usuário não encontrado"));
        X509Certificate cert = lerPem(pem);
        validar(cert);
        String nome = nomeDaPlaca(cert);
        String serial = serial(cert);

        deviceRepository.findByCertSerial(serial)
                .filter(outra -> !outra.getNome().equals(nome))
                .ifPresent(outra -> { throw new CertificadoInvalidoException("certificado já cadastrado em outra placa"); });

        Device placa = deviceRepository.findByNome(nome).orElse(null);
        if (placa == null) {
            placa = new Device();
            placa.setNome(nome);
            placa.setDono(dono);
        } else if (!placa.getDono().getUserId().equals(dono.getUserId())) {
            throw new PlacaDeOutroUsuarioException("a placa " + nome + " é de outro usuário");
        }
        placa.setCertSerial(serial);
        placa.setCertValidoAte(cert.getNotAfter().toInstant());
        placa.setAtivo(true);
        return DeviceDTO.de(deviceRepository.save(placa));
    }

    public List<DeviceDTO> listar(String userId) {
        return deviceRepository.findByDono_UserIdOrderByNome(UUID.fromString(userId))
                .stream().map(DeviceDTO::de).toList();
    }

    /** Ativa ou revoga uma placa do usuário. Placa de outro usuário = não encontrada. */
    @Transactional
    public DeviceDTO definirAtivo(String userId, long id, boolean ativo) {
        Device placa = deviceRepository.findById(id)
                .filter(p -> p.getDono().getUserId().toString().equals(userId))
                .orElseThrow(() -> new IllegalArgumentException("placa não encontrada"));
        placa.setAtivo(ativo);
        return DeviceDTO.de(deviceRepository.save(placa));
    }

    /**
     * Identifica a placa pelo certificado apresentado no handshake, a cada
     * requisição na porta das placas. O Tomcat já conferiu a cadeia e a
     * validade; aqui conferimos o uso (clientAuth) e o cadastro: o serial
     * precisa ser o da placa ativa com esse CN. Revogar vale na próxima requisição.
     */
    @Transactional
    public Device autenticar(X509Certificate cert) {
        try {
            validar(cert);
        } catch (CertificadoInvalidoException e) {
            throw new PlacaNaoAutorizadaException(e.getMessage());
        }
        String nome = nomeDaPlaca(cert);
        Device placa = deviceRepository.findByCertSerial(serial(cert))
                .filter(p -> p.getNome().equals(nome))
                .orElseThrow(() -> new PlacaNaoAutorizadaException("certificado não cadastrado"));
        if (!placa.isAtivo()) throw new PlacaNaoAutorizadaException("placa desativada");
        // grava o último acesso no máximo uma vez por minuto, não a cada requisição
        Instant agora = Instant.now();
        Instant ultimo = placa.getUltimoAcessoEm();
        if (ultimo == null || ultimo.isBefore(agora.minus(INTERVALO_ULTIMO_ACESSO))) {
            placa.setUltimoAcessoEm(agora);
            placa = deviceRepository.save(placa);
        }
        return placa;
    }

    // ---------- certificado ----------

    static X509Certificate lerPem(String pem) {
        if (pem == null || pem.isBlank() || pem.length() > PEM_MAX) {
            throw new CertificadoInvalidoException("envie o certificado da placa em PEM");
        }
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            return (X509Certificate) cf.generateCertificate(
                    new ByteArrayInputStream(pem.trim().getBytes(StandardCharsets.US_ASCII)));
        } catch (CertificateException | ClassCastException e) {
            throw new CertificadoInvalidoException("não é um certificado X.509 em PEM");
        }
    }

    void validar(X509Certificate cert) {
        try {
            cert.checkValidity();
        } catch (CertificateException e) {
            throw new CertificadoInvalidoException("certificado fora da validade");
        }
        if (cert.getBasicConstraints() != -1) {
            throw new CertificadoInvalidoException("certificado de CA não pode ser certificado de placa");
        }
        List<String> usos;
        try {
            usos = cert.getExtendedKeyUsage();
        } catch (CertificateException e) {
            usos = null;
        }
        if (usos == null || !usos.contains(EKU_CLIENT_AUTH)) {
            throw new CertificadoInvalidoException("certificado sem extendedKeyUsage = clientAuth");
        }
        boolean daCa = devicesCa.certificados().stream().anyMatch(ca -> emitidoPor(cert, ca));
        if (!daCa) throw new CertificadoInvalidoException("certificado não foi emitido pela CA das placas");
        nomeDaPlaca(cert);
    }

    private static boolean emitidoPor(X509Certificate cert, X509Certificate ca) {
        if (!cert.getIssuerX500Principal().equals(ca.getSubjectX500Principal())) return false;
        try {
            cert.verify(ca.getPublicKey());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String nomeDaPlaca(X509Certificate cert) {
        try {
            for (Rdn rdn : new LdapName(cert.getSubjectX500Principal().getName()).getRdns()) {
                if ("CN".equalsIgnoreCase(rdn.getType())) {
                    String cn = rdn.getValue().toString();
                    if (NOME_VALIDO.matcher(cn).matches()) return cn;
                    throw new CertificadoInvalidoException("CN inválido: use letras, números, '.', '_' ou '-' (até 64)");
                }
            }
        } catch (InvalidNameException e) {
            // cai no erro abaixo
        }
        throw new CertificadoInvalidoException("certificado sem CN");
    }

    static String serial(X509Certificate cert) {
        return cert.getSerialNumber().toString(16);
    }
}
