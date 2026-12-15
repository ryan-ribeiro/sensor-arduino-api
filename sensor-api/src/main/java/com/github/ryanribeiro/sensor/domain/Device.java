package com.github.ryanribeiro.sensor.domain;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Uma placa com certificado próprio (mTLS). O certificado é emitido pela CA
 * das placas com CN = nome da placa; na porta das placas, cada requisição é
 * autenticada por ele e age em nome do usuário dono, sem senha nem token.
 *
 * Revogar: ativo = false, ou cadastrar um certificado novo (o serial muda e o
 * antigo deixa de valer). Vale a partir da próxima requisição.
 *
 * Renovação pela própria placa (docs/RENOVACAO-CERT.md do bipe-esp32): o
 * certificado novo fica PENDENTE (vale junto com o atual) até a placa usá-lo
 * pela primeira vez; aí ele é promovido e o antigo vira o "anterior", que não
 * vale mais: se ele aparecer de novo, é um clone da placa.
 */
@Entity
@Table(name = "tb_devices")
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // CN do certificado (ex.: "esp32-01")
    @Column(name = "nome", unique = true, nullable = false, length = 64)
    private String nome;

    // Serial do certificado em vigor, em hexadecimal minúsculo
    @Column(name = "cert_serial", unique = true, nullable = false, length = 64)
    private String certSerial;

    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User dono;

    @Column(name = "ativo", nullable = false)
    private boolean ativo = true;

    @Column(name = "cert_valido_ate")
    private Instant certValidoAte;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    // Certificado emitido na renovação e ainda não usado pela placa
    @Column(name = "cert_serial_pendente", unique = true, length = 64)
    private String certSerialPendente;

    @Column(name = "cert_pendente_valido_ate")
    private Instant certPendenteValidoAte;

    // PEM do pendente (público): a renovação repetida com a mesma chave devolve o mesmo
    @Column(name = "cert_pendente_pem", length = 4096)
    private String certPendentePem;

    // Serial substituído na última renovação: não vale mais e denuncia um clone
    @Column(name = "cert_serial_anterior", length = 64)
    private String certSerialAnterior;

    // Última emissão de certificado para a placa (limita a taxa de renovação)
    @Column(name = "ultima_emissao_em")
    private Instant ultimaEmissaoEm;

    // Última requisição da placa (gravada no máximo uma vez por minuto)
    @Column(name = "ultimo_acesso_em")
    private Instant ultimoAcessoEm;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }
    public String getCertSerial() { return certSerial; }
    public void setCertSerial(String certSerial) { this.certSerial = certSerial; }
    public User getDono() { return dono; }
    public void setDono(User dono) { this.dono = dono; }
    public boolean isAtivo() { return ativo; }
    public void setAtivo(boolean ativo) { this.ativo = ativo; }
    public Instant getCertValidoAte() { return certValidoAte; }
    public void setCertValidoAte(Instant certValidoAte) { this.certValidoAte = certValidoAte; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUltimoAcessoEm() { return ultimoAcessoEm; }
    public void setUltimoAcessoEm(Instant ultimoAcessoEm) { this.ultimoAcessoEm = ultimoAcessoEm; }
    public String getCertSerialPendente() { return certSerialPendente; }
    public void setCertSerialPendente(String certSerialPendente) { this.certSerialPendente = certSerialPendente; }
    public Instant getCertPendenteValidoAte() { return certPendenteValidoAte; }
    public void setCertPendenteValidoAte(Instant certPendenteValidoAte) { this.certPendenteValidoAte = certPendenteValidoAte; }
    public String getCertPendentePem() { return certPendentePem; }
    public void setCertPendentePem(String certPendentePem) { this.certPendentePem = certPendentePem; }
    public String getCertSerialAnterior() { return certSerialAnterior; }
    public void setCertSerialAnterior(String certSerialAnterior) { this.certSerialAnterior = certSerialAnterior; }
    public Instant getUltimaEmissaoEm() { return ultimaEmissaoEm; }
    public void setUltimaEmissaoEm(Instant ultimaEmissaoEm) { this.ultimaEmissaoEm = ultimaEmissaoEm; }

    /** Apaga o certificado pendente (revogação, reprovisionamento ou promoção). */
    public void limparPendente() {
        certSerialPendente = null;
        certPendenteValidoAte = null;
        certPendentePem = null;
    }
}
