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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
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

    private static final Logger log = LoggerFactory.getLogger(DeviceServices.class);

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

    /** Renovação antes do intervalo mínimo desde a última emissão (429). */
    public static class RenovacaoAntecipadaException extends RuntimeException {
        private final Duration espera;
        public RenovacaoAntecipadaException(Duration espera) {
            super("renovação muito próxima da anterior; tente de novo em " + espera.toSeconds() + " s");
            this.espera = espera;
        }
        public Duration getEspera() { return espera; }
    }

    private final DeviceRepository deviceRepository;
    private final UserRepository userRepository;
    private final DevicesCa devicesCa;
    private final DeviceCertificadoServices certificados;
    private final Duration intervaloMinimo;

    public DeviceServices(DeviceRepository deviceRepository, UserRepository userRepository,
                          DevicesCa devicesCa, DeviceCertificadoServices certificados,
                          @Value("${devices.renovacao-intervalo-minimo:1h}") String intervaloMinimo) {
        this.deviceRepository = deviceRepository;
        this.userRepository = userRepository;
        this.devicesCa = devicesCa;
        this.certificados = certificados;
        this.intervaloMinimo = intervaloMinimo == null ? Duration.ofHours(1) : DurationStyle.detectAndParse(intervaloMinimo);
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
        placa.limparPendente();
        placa.setCertSerialAnterior(null);
        placa.setAtivo(true);
        return DeviceDTO.de(deviceRepository.save(placa));
    }

    /**
     * Primeiro certificado (ou reprovisionamento) a partir do CSR gerado NA
     * PLACA, que chega pelo USB (tools/provisionar-placa.py): a chave privada
     * nunca sai dela. Mesmas regras de dono do registrar. Devolve a cadeia
     * (folha + emissora) em PEM.
     */
    @Transactional
    public String provisionar(String userId, String nome, String csrPem) {
        User dono = userRepository.findByUserId(UUID.fromString(userId))
                .orElseThrow(() -> new IllegalArgumentException("usuário não encontrado"));
        DeviceCertificadoServices.Csr csr = certificados.lerCsr(csrPem);
        if (nome == null || !NOME_VALIDO.matcher(nome).matches()) {
            throw new CertificadoInvalidoException("nome inválido: use letras, números, '.', '_' ou '-' (até 64)");
        }
        if (!nome.equals(csr.cn())) {
            throw new DeviceCertificadoServices.CsrInvalidoException(
                    "o CN do CSR (" + csr.cn() + ") não é o nome da placa (" + nome + ")");
        }
        Device placa = deviceRepository.findByNome(nome).orElse(null);
        if (placa == null) {
            placa = new Device();
            placa.setNome(nome);
            placa.setDono(dono);
        } else if (!placa.getDono().getUserId().equals(dono.getUserId())) {
            throw new PlacaDeOutroUsuarioException("a placa " + nome + " é de outro usuário");
        }
        X509Certificate cert = certificados.emitir(nome, csr.chave());
        placa.setCertSerial(serial(cert));
        placa.setCertValidoAte(cert.getNotAfter().toInstant());
        placa.limparPendente();
        placa.setCertSerialAnterior(null);
        placa.setUltimaEmissaoEm(Instant.now());
        placa.setAtivo(true);
        deviceRepository.save(placa);
        log.info("placa {} provisionada pelo dono: serial {}, válido até {}", nome, serial(cert), cert.getNotAfter().toInstant());
        return certificados.cadeiaPem(cert);
    }

    /**
     * Renovação pedida pela própria placa, já autenticada pelo certificado
     * atual (porta 8444). O certificado novo fica PENDENTE: o atual continua
     * valendo até a placa usar o novo (ver autenticar). Repetir o pedido com
     * a mesma chave devolve o mesmo pendente (a resposta anterior pode ter se
     * perdido). Devolve a cadeia (folha + emissora) em PEM.
     */
    @Transactional
    public String renovar(long placaId, String csrPem, String ip) {
        Device placa = deviceRepository.findById(placaId)
                .orElseThrow(() -> new PlacaNaoAutorizadaException("placa não encontrada"));
        if (!placa.isAtivo()) throw new PlacaNaoAutorizadaException("placa desativada");
        DeviceCertificadoServices.Csr csr = certificados.lerCsr(csrPem);
        if (!placa.getNome().equals(csr.cn())) {
            throw new DeviceCertificadoServices.CsrInvalidoException(
                    "o CN do CSR (" + csr.cn() + ") não é o nome da placa (" + placa.getNome() + ")");
        }
        if (placa.getCertPendentePem() != null) {
            X509Certificate pendente = lerPem(placa.getCertPendentePem());
            if (pendente.getPublicKey().equals(csr.chave())) {
                log.info("placa {} repetiu a renovação com a mesma chave: devolvido o pendente {}",
                        placa.getNome(), placa.getCertSerialPendente());
                return placa.getCertPendentePem();
            }
        }
        Instant agora = Instant.now();
        if (placa.getUltimaEmissaoEm() != null) {
            Instant libera = placa.getUltimaEmissaoEm().plus(intervaloMinimo);
            if (agora.isBefore(libera)) throw new RenovacaoAntecipadaException(Duration.between(agora, libera));
        }
        X509Certificate novo = certificados.emitir(placa.getNome(), csr.chave());
        String cadeia = certificados.cadeiaPem(novo);
        placa.setCertSerialPendente(serial(novo));
        placa.setCertPendenteValidoAte(novo.getNotAfter().toInstant());
        placa.setCertPendentePem(cadeia);
        placa.setUltimaEmissaoEm(agora);
        deviceRepository.save(placa);
        log.info("placa {} renovou pelo mTLS (ip {}): serial atual {}, novo pendente {}, válido até {}",
                placa.getNome(), ip, placa.getCertSerial(), serial(novo), novo.getNotAfter().toInstant());
        return cadeia;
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
        if (!ativo) placa.limparPendente();
        return DeviceDTO.de(deviceRepository.save(placa));
    }

    /**
     * Identifica a placa pelo certificado apresentado no handshake, a cada
     * requisição na porta das placas. O Tomcat já conferiu a cadeia e a
     * validade; aqui conferimos o uso (clientAuth) e o cadastro: o serial
     * precisa ser o em vigor (ou o pendente) da placa ativa com esse CN.
     * Revogar vale na próxima requisição.
     *
     * Primeiro uso do pendente: ele é promovido e o antigo para de valer na
     * hora. O antigo aparecer depois disso quer dizer que outra placa tem a
     * mesma chave (clone): a placa é desativada (a gravação não é desfeita
     * pela exceção, por isso o noRollbackFor).
     */
    @Transactional(noRollbackFor = PlacaNaoAutorizadaException.class)
    public Device autenticar(X509Certificate cert) {
        try {
            validar(cert);
        } catch (CertificadoInvalidoException e) {
            throw new PlacaNaoAutorizadaException(e.getMessage());
        }
        String nome = nomeDaPlaca(cert);
        String serial = serial(cert);
        Device placa = deviceRepository.findByCertSerial(serial)
                .filter(p -> p.getNome().equals(nome))
                .or(() -> deviceRepository.findByCertSerialPendente(serial)
                        .filter(p -> p.getNome().equals(nome) && p.isAtivo())
                        .map(DeviceServices::promoverPendente)
                        .map(deviceRepository::save))
                .orElseGet(() -> {
                    deviceRepository.findByCertSerialAnterior(serial)
                            .filter(p -> p.getNome().equals(nome))
                            .ifPresent(this::desativarPorClone);
                    throw new PlacaNaoAutorizadaException("certificado não cadastrado");
                });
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

    private static Device promoverPendente(Device placa) {
        log.info("placa {} passou a usar o certificado renovado: serial {} (o {} não vale mais)",
                placa.getNome(), placa.getCertSerialPendente(), placa.getCertSerial());
        placa.setCertSerialAnterior(placa.getCertSerial());
        placa.setCertSerial(placa.getCertSerialPendente());
        placa.setCertValidoAte(placa.getCertPendenteValidoAte());
        placa.limparPendente();
        return placa;
    }

    private void desativarPorClone(Device placa) {
        if (placa.isAtivo()) {
            placa.setAtivo(false);
            placa.limparPendente();
            deviceRepository.save(placa);
            log.warn("placa {} DESATIVADA: usou o certificado {} depois de renovar para {} (possível clone)",
                    placa.getNome(), placa.getCertSerialAnterior(), placa.getCertSerial());
        }
        throw new PlacaNaoAutorizadaException("placa desativada: possível clone");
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
