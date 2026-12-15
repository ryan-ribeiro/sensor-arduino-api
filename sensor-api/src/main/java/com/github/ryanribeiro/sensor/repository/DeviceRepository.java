package com.github.ryanribeiro.sensor.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.github.ryanribeiro.sensor.domain.Device;

@Repository
public interface DeviceRepository extends JpaRepository<Device, Long> {
    Optional<Device> findByNome(String nome);

    Optional<Device> findByCertSerial(String certSerial);

    Optional<Device> findByCertSerialPendente(String certSerialPendente);

    Optional<Device> findByCertSerialAnterior(String certSerialAnterior);

    List<Device> findByDono_UserIdOrderByNome(UUID userId);
}
