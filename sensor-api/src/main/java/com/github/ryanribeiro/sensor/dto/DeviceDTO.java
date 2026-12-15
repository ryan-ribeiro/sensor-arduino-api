package com.github.ryanribeiro.sensor.dto;

import java.time.Instant;

import com.github.ryanribeiro.sensor.domain.Device;

/** Placa cadastrada, como aparece em /devices (sem dados do dono). */
public record DeviceDTO(Long id, String nome, String certSerial, boolean ativo,
                        Instant certValidoAte, Instant ultimoAcessoEm,
                        Instant ultimaEmissaoEm, boolean renovacaoPendente) {

    public static DeviceDTO de(Device d) {
        return new DeviceDTO(d.getId(), d.getNome(), d.getCertSerial(), d.isAtivo(),
                d.getCertValidoAte(), d.getUltimoAcessoEm(),
                d.getUltimaEmissaoEm(), d.getCertSerialPendente() != null);
    }
}
