package com.github.ryanribeiro.sensor.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.github.ryanribeiro.sensor.domain.User;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByUsername(String username);

    Optional<User> findByUserId(UUID userId);

    Optional<User> findByLocalAndArduino(String local, String arduino);

    // Avança a marca de "já verificado" só se o novo id for maior. A condição
    // no WHERE torna a operação atômica: se duas verificações chegarem juntas,
    // apenas uma consegue avançar (e só ela informa bipe novo).
    @Modifying
    @Query("UPDATE User u SET u.ultimoBipeVerificadoId = :novoId " +
           "WHERE u.userId = :userId " +
           "AND (u.ultimoBipeVerificadoId IS NULL OR u.ultimoBipeVerificadoId < :novoId)")
    int avancarUltimoBipeVerificado(@Param("userId") UUID userId, @Param("novoId") Long novoId);
}
