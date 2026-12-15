package com.github.ryanribeiro.sensor.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import com.github.ryanribeiro.sensor.domain.User;
import com.github.ryanribeiro.sensor.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class DestinoServicesTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private DestinoServices destinoServices;

    private UUID eu;

    @BeforeEach
    void setUp() {
        eu = UUID.randomUUID();
    }

    private static User usuario(String nome, String local, String arduino) {
        User u = new User(UUID.randomUUID());
        u.setUsername(nome);
        u.setLocal(local);
        u.setArduino(arduino);
        return u;
    }

    @Test
    void listaUmaLinhaPorDestinoSeparadaPorTab() {
        when(userRepository.findDestinosVisiveis(eq(eu), any(Pageable.class)))
            .thenReturn(List.of(usuario("bipe-destino", "home256", "esp32-01"), usuario("ana", "lab", "esp32-07")));
        assertEquals("home256\tesp32-01\tbipe-destino\nlab\tesp32-07\tana\n",
            destinoServices.listarDestinos(eu.toString(), 20));
    }

    @Test
    void limiteFicaEntreUmEOMaximo() {
        when(userRepository.findDestinosVisiveis(eq(eu), any(Pageable.class))).thenReturn(List.of());
        destinoServices.listarDestinos(eu.toString(), 9999);
        ArgumentCaptor<Pageable> pagina = ArgumentCaptor.forClass(Pageable.class);
        verify(userRepository).findDestinosVisiveis(eq(eu), pagina.capture());
        assertEquals(DestinoServices.LIMITE_MAXIMO, pagina.getValue().getPageSize());
    }

    @Test
    void tabEQuebraDeLinhaNosValoresNaoQuebramAsLinhas() {
        when(userRepository.findDestinosVisiveis(eq(eu), any(Pageable.class)))
            .thenReturn(List.of(usuario("a\tb", "x\ny", "z")));
        assertEquals("x y\tz\ta b\n", destinoServices.listarDestinos(eu.toString(), 20));
    }

    @Test
    void resolveOParNoUsername() {
        when(userRepository.findByLocalAndArduino("home256", "esp32-01"))
            .thenReturn(Optional.of(usuario("bipe-destino", "home256", "esp32-01")));
        assertEquals("bipe-destino", destinoServices.resolverDestino(eu.toString(), "home256", "esp32-01"));
    }

    @Test
    void resolveAnonimoTambem() {
        User anon = usuario("secreto", "lab", "esp32-09");
        anon.setAnonimo(true);
        when(userRepository.findByLocalAndArduino("lab", "esp32-09")).thenReturn(Optional.of(anon));
        assertEquals("secreto", destinoServices.resolverDestino(eu.toString(), "lab", "esp32-09"));
    }

    @Test
    void parInexistenteFalha() {
        when(userRepository.findByLocalAndArduino("nada", "nada")).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class,
            () -> destinoServices.resolverDestino(eu.toString(), "nada", "nada"));
    }

    @Test
    void proprioParEhRecusado() {
        User proprio = new User(eu);
        when(userRepository.findByLocalAndArduino("home", "esp32-01")).thenReturn(Optional.of(proprio));
        assertThrows(DestinoServices.ProprioUsuarioException.class,
            () -> destinoServices.resolverDestino(eu.toString(), "home", "esp32-01"));
    }

    @Test
    void anonimoLigaEDesliga() {
        User u = new User(eu);
        when(userRepository.findById(eu)).thenReturn(Optional.of(u));
        assertFalse(u.isAnonimo());
        assertTrue(destinoServices.definirAnonimo(eu.toString(), true));
        assertTrue(u.isAnonimo());
        assertFalse(destinoServices.definirAnonimo(eu.toString(), false));
    }
}
