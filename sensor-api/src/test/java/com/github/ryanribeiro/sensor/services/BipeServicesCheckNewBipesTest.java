package com.github.ryanribeiro.sensor.services;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.repository.BipeRepository;
import com.github.ryanribeiro.sensor.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class BipeServicesCheckNewBipesTest {

    @Mock
    private BipeRepository bipeRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private BipeServices bipeServices;

    private UUID userId;
    private User user;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        user = new User(userId);
    }

    private void usuarioExiste() {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
    }

    @Test
    void semNenhumBipeRecebidoMarcaPontoDePartidaZero() {
        usuarioExiste();
        when(bipeRepository.findMaxIdByReceiverUserId(userId)).thenReturn(null);

        assertFalse(bipeServices.checkNewBipes(userId.toString()));
        verify(userRepository).avancarUltimoBipeVerificado(userId, 0L);
    }

    @Test
    void semNenhumBipeEComPontoDePartidaJaMarcadoNaoAtualiza() {
        usuarioExiste();
        user.setUltimoBipeVerificadoId(0L);
        when(bipeRepository.findMaxIdByReceiverUserId(userId)).thenReturn(null);

        assertFalse(bipeServices.checkNewBipes(userId.toString()));
        verify(userRepository, never()).avancarUltimoBipeVerificado(any(), anyLong());
    }

    @Test
    void primeiroBipeDaVidaDoUsuarioToca() {
        // regressão: antes o primeiro bipe virava o ponto de partida e não tocava
        usuarioExiste();
        user.setUltimoBipeVerificadoId(0L);
        when(bipeRepository.findMaxIdByReceiverUserId(userId)).thenReturn(152L);
        when(userRepository.avancarUltimoBipeVerificado(userId, 152L)).thenReturn(1);

        assertTrue(bipeServices.checkNewBipes(userId.toString()));
    }

    @Test
    void primeiraVerificacaoSoMarcaOPontoDePartida() {
        usuarioExiste();
        user.setUltimoBipeVerificadoId(null);
        when(bipeRepository.findMaxIdByReceiverUserId(userId)).thenReturn(10L);
        when(userRepository.avancarUltimoBipeVerificado(userId, 10L)).thenReturn(1);

        assertFalse(bipeServices.checkNewBipes(userId.toString()));
        verify(userRepository).avancarUltimoBipeVerificado(userId, 10L);
    }

    @Test
    void bipeNovoDesdeAUltimaVerificacaoDevolveTrue() {
        usuarioExiste();
        user.setUltimoBipeVerificadoId(10L);
        when(bipeRepository.findMaxIdByReceiverUserId(userId)).thenReturn(12L);
        when(userRepository.avancarUltimoBipeVerificado(userId, 12L)).thenReturn(1);

        assertTrue(bipeServices.checkNewBipes(userId.toString()));
    }

    @Test
    void semBipeNovoDevolveFalse() {
        usuarioExiste();
        user.setUltimoBipeVerificadoId(12L);
        when(bipeRepository.findMaxIdByReceiverUserId(userId)).thenReturn(12L);
        when(userRepository.avancarUltimoBipeVerificado(userId, 12L)).thenReturn(0);

        assertFalse(bipeServices.checkNewBipes(userId.toString()));
    }

    @Test
    void verificacaoSimultaneaQueNaoAvancouDevolveFalse() {
        usuarioExiste();
        // outra requisição já avançou a marca entre a leitura e o UPDATE
        user.setUltimoBipeVerificadoId(10L);
        when(bipeRepository.findMaxIdByReceiverUserId(userId)).thenReturn(12L);
        when(userRepository.avancarUltimoBipeVerificado(userId, 12L)).thenReturn(0);

        assertFalse(bipeServices.checkNewBipes(userId.toString()));
    }

    @Test
    void usuarioInexistenteERecusado() {
        UUID outro = UUID.randomUUID();
        when(userRepository.findById(outro)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> bipeServices.checkNewBipes(outro.toString()));
    }
}
