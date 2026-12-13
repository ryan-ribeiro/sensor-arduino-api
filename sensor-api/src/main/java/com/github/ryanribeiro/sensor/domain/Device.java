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
 * local com CN = nome da placa; a placa troca o certificado por um JWT do
 * usuário dono em POST /devices/token, sem senha no firmware.
 *
 * Revogar: ativo = false, ou cadastrar um certificado novo (o serial muda e o
 * antigo deixa de valer).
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

    @Column(name = "ultimo_token_em")
    private Instant ultimoTokenEm;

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
    public Instant getUltimoTokenEm() { return ultimoTokenEm; }
    public void setUltimoTokenEm(Instant ultimoTokenEm) { this.ultimoTokenEm = ultimoTokenEm; }
}
