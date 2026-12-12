package com.github.ryanribeiro.sensor.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.github.ryanribeiro.sensor.domain.Bipe;
import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.dto.BipeDTO;
import com.github.ryanribeiro.sensor.repository.BipeRepository;
import com.github.ryanribeiro.sensor.repository.UserRepository;

/** Número sequencial dos bipes por destinatário (1, 2, 3...). */
@ExtendWith(MockitoExtension.class)
class BipeServicesNumeroTest {

    @Mock
    private BipeRepository bipeRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private BipeServices bipeServices;

    private User sender;
    private User receiver;

    @BeforeEach
    void setUp() {
        sender = new User(UUID.randomUUID());
        receiver = new User(UUID.randomUUID());
    }

    private BipeDTO pedidoDeEnvio() {
        BipeDTO dto = new BipeDTO();
        dto.setSenderId(sender.getUserId());
        dto.setLocal("home");
        dto.setArduino("esp32-01");
        dto.setMensagem("OLA");
        return dto;
    }

    private Bipe enviar(BipeDTO dto) {
        when(userRepository.findById(sender.getUserId())).thenReturn(Optional.of(sender));
        when(userRepository.findByLocalAndArduino("home", "esp32-01")).thenReturn(Optional.of(receiver));
        bipeServices.enviarBipe(dto);
        ArgumentCaptor<Bipe> salvo = ArgumentCaptor.forClass(Bipe.class);
        org.mockito.Mockito.verify(bipeRepository).save(salvo.capture());
        return salvo.getValue();
    }

    @Test
    void primeiroBipeDoDestinatarioRecebeNumeroUm() {
        when(bipeRepository.findMaxNumeroByReceiverUserId(receiver.getUserId())).thenReturn(0L);
        assertEquals(1L, enviar(pedidoDeEnvio()).getNumero());
    }

    @Test
    void proximoNumeroEhOMaiorMaisUm() {
        when(bipeRepository.findMaxNumeroByReceiverUserId(receiver.getUserId())).thenReturn(41L);
        assertEquals(42L, enviar(pedidoDeEnvio()).getNumero());
    }

    @Test
    void travaODestinatarioAntesDeCalcularONumero() {
        when(bipeRepository.findMaxNumeroByReceiverUserId(receiver.getUserId())).thenReturn(7L);
        enviar(pedidoDeEnvio());
        InOrder ordem = inOrder(userRepository, bipeRepository);
        ordem.verify(userRepository).travarParaNumerarBipe(receiver.getUserId());
        ordem.verify(bipeRepository).findMaxNumeroByReceiverUserId(receiver.getUserId());
        ordem.verify(bipeRepository).save(any(Bipe.class));
    }

    @Test
    void numeroEnviadoPeloClienteEhIgnorado() {
        when(bipeRepository.findMaxNumeroByReceiverUserId(receiver.getUserId())).thenReturn(3L);
        BipeDTO dto = pedidoDeEnvio();
        dto.setNumero(999L);
        assertEquals(4L, enviar(dto).getNumero());
    }

    @Test
    void ultimoNumeroDevolveOMaiorDoUsuario() {
        when(bipeRepository.findMaxNumeroByReceiverUserId(receiver.getUserId())).thenReturn(12L);
        assertEquals(12L, bipeServices.getUltimoNumero(receiver.getUserId().toString()));
    }

    @Test
    void bipePorNumeroDevolveODoUsuario() {
        Bipe bipe = new Bipe();
        bipe.setId(335L);
        bipe.setNumero(5L);
        // com espaço: não é Base64 válido (o bug de Base64 da API corromperia "OLA")
        bipe.setMensagem("OLA MUNDO");
        bipe.setLocal("home");
        bipe.setArduino("esp32-01");
        bipe.setSender(sender);
        bipe.setReceiver(receiver);
        when(bipeRepository.findByReceiverUserIdAndNumero(receiver.getUserId(), 5L)).thenReturn(Optional.of(bipe));

        BipeDTO dto = bipeServices.getBipeByNumero(5L, receiver.getUserId().toString());
        assertEquals(5L, dto.getNumero());
        assertEquals(335L, dto.getId());
        assertEquals("OLA MUNDO", dto.getMensagem());
    }

    @Test
    void bipePorNumeroInexistenteFalha() {
        when(bipeRepository.findByReceiverUserIdAndNumero(receiver.getUserId(), 99L)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class,
            () -> bipeServices.getBipeByNumero(99L, receiver.getUserId().toString()));
    }
}
