package com.github.ryanribeiro.sensor.services;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.repository.UserRepository;

/**
 * Destinos para os aparelhos (bipe-esp32): a lista de quem pode receber bipes,
 * a resolução de um par local/arduino em usuário e a flag "anonimo".
 */
@Service
public class DestinoServices {

    public static final int LIMITE_PADRAO = 20;
    public static final int LIMITE_MAXIMO = 50;

    /** O par local/arduino é do próprio usuário (ninguém manda bipe para si). */
    public static class ProprioUsuarioException extends RuntimeException {
        public ProprioUsuarioException() {
            super("Esse local/arduino é do próprio usuário.");
        }
    }

    private final UserRepository userRepository;

    public DestinoServices(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Lista em texto, uma linha por destino: "local\tarduino\tusername".
     * Sem anônimos e sem o próprio usuário. Texto simples para o firmware ler
     * sem biblioteca JSON.
     */
    @Transactional(readOnly = true)
    public String listarDestinos(String userId, int limite) {
        int n = Math.max(1, Math.min(limite, LIMITE_MAXIMO));
        List<User> destinos = userRepository.findDestinosVisiveis(UUID.fromString(userId), PageRequest.of(0, n));
        StringBuilder sb = new StringBuilder();
        for (User u : destinos) {
            sb.append(limpar(u.getLocal())).append('\t')
              .append(limpar(u.getArduino())).append('\t')
              .append(limpar(u.getUsername())).append('\n');
        }
        return sb.toString();
    }

    /**
     * Username do dono do par local/arduino. Anônimos também são resolvidos:
     * a flag só os esconde da lista.
     */
    @Transactional(readOnly = true)
    public String resolverDestino(String userId, String local, String arduino) {
        User u = userRepository.findByLocalAndArduino(local, arduino)
            .orElseThrow(() -> new IllegalArgumentException("Nenhum usuário com esse local/arduino."));
        if (u.getUserId().equals(UUID.fromString(userId))) {
            throw new ProprioUsuarioException();
        }
        return u.getUsername();
    }

    @Transactional
    public boolean definirAnonimo(String userId, boolean anonimo) {
        User u = userRepository.findById(UUID.fromString(userId))
            .orElseThrow(() -> new IllegalArgumentException("Usuário não encontrado."));
        u.setAnonimo(anonimo);
        userRepository.save(u);
        return u.isAnonimo();
    }

    // Tab e quebra de linha separam os campos: não podem aparecer nos valores
    private static String limpar(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }
}
