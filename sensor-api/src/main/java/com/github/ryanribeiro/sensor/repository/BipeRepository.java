package com.github.ryanribeiro.sensor.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.github.ryanribeiro.sensor.domain.Bipe;

@Repository
public interface BipeRepository extends JpaRepository<Bipe, Long> {
    Optional<Bipe> findTop1ByLocalAndArduinoOrderByCreatedAtDesc(
        String local, 
        String arduino
    );

    Optional<Bipe> findTop1ByReceiverUserIdAndLocalAndArduinoOrderByCreatedAtDesc(
        UUID receiverUserId,
        String local, 
        String arduino
    );

    Optional<Bipe> findByIdAndReceiverUserId(Long id, UUID receiverUserId);

    // Encontra o primeiro registro com ID menor que o atual, ordenando do maior para o menor
    Optional<Bipe> findFirstByIdLessThanAndReceiverUserIdOrderByIdDesc(Long id, UUID receiverUserId);

    // Encontra o primeiro registro com ID maior que o atual, ordenando do menor para o maior
    Optional<Bipe> findFirstByIdGreaterThanAndReceiverUserIdOrderByIdAsc(Long id, UUID receiverUserId);

    // Consulta SQL para encontrar o registro mais recente para um local e arduino específicos, ordenando por created_at
    @Query("SELECT b FROM Bipe b WHERE b.local = :local AND b.arduino = :arduino ORDER BY b.createdAt DESC LIMIT 1")
    Optional<Bipe> findLastBipeGivenLocalAndArduino(
        @Param("local") String local,
        @Param("arduino") String arduino
    );

    // Maior id de bipe recebido pelo usuário (null se ele nunca recebeu nenhum)
    @Query("SELECT MAX(b.id) FROM Bipe b WHERE b.receiver.userId = :receiverUserId")
    Long findMaxIdByReceiverUserId(@Param("receiverUserId") UUID receiverUserId);

    @Query("SELECT b from Bipe b WHERE b.id > :id AND b.receiver.userId = :receiverUserId ORDER BY b.id ASC LIMIT 1")
    Optional<Bipe> findBipeGreaterThanIdAndReceiverId(
        @Param("id") Long id,
        @Param("receiverUserId") UUID receiverUserId
    );

    // ---- Número sequencial por destinatário ----

    // Maior número de bipe recebido pelo usuário (0 se ele nunca recebeu nenhum)
    @Query("SELECT COALESCE(MAX(b.numero), 0) FROM Bipe b WHERE b.receiver.userId = :receiverUserId")
    long findMaxNumeroByReceiverUserId(@Param("receiverUserId") UUID receiverUserId);

    Optional<Bipe> findByReceiverUserIdAndNumero(UUID receiverUserId, Long numero);

    // Numera os bipes que ainda não têm número (criados antes desta coluna),
    // em ordem de id, continuando depois do maior número de cada destinatário.
    @Modifying
    @Query(value = """
        UPDATE tb_bipe b SET numero = s.base + s.rn
        FROM (
            SELECT t.id,
                   ROW_NUMBER() OVER (PARTITION BY t.receiver_id ORDER BY t.id) AS rn,
                   COALESCE((SELECT MAX(x.numero) FROM tb_bipe x WHERE x.receiver_id = t.receiver_id), 0) AS base
            FROM tb_bipe t
            WHERE t.numero IS NULL
        ) s
        WHERE b.id = s.id
        """, nativeQuery = true)
    int numerarBipesSemNumero();
}
