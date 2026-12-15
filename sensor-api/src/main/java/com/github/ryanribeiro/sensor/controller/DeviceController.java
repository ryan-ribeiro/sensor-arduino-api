package com.github.ryanribeiro.sensor.controller;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.github.ryanribeiro.sensor.config.PlacaAutenticacaoFilter;
import com.github.ryanribeiro.sensor.dto.DeviceDTO;
import com.github.ryanribeiro.sensor.services.DeviceCertificadoServices;
import com.github.ryanribeiro.sensor.services.DeviceServices;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Placas com certificado próprio (mTLS, etapa 3 da spec de segurança): o dono
 * as gerencia aqui, com o seu JWT, na porta principal. A placa em si não usa
 * estes endpoints: ela fala com a porta das placas e se autentica pelo
 * certificado em cada requisição (PlacaAutenticacaoFilter).
 */
@RestController
@Tag(name = "Dispositivos", description = "Placas com certificado próprio (mTLS): cadastro, lista e revogação")
public class DeviceController {

    private final DeviceServices deviceServices;

    public DeviceController(DeviceServices deviceServices) {
        this.deviceServices = deviceServices;
    }

    @Operation(summary = "Cadastra ou renova uma placa",
            description = "Corpo: o certificado da placa em PEM (texto). Precisa ter sido emitido pela CA das placas (separada da CA do servidor), "
                    + "com extendedKeyUsage = clientAuth. O CN vira o nome da placa e o dono é o usuário do token. "
                    + "Mesmo CN com certificado novo = renovação (o certificado antigo deixa de valer). "
                    + "400 se o certificado não serve; 409 se o CN já é de outro usuário.")
    @PostMapping(value = "/devices", consumes = {MediaType.TEXT_PLAIN_VALUE, "application/x-pem-file"})
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    public ResponseEntity<Object> registrar(@RequestBody String pem, JwtAuthenticationToken token) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(deviceServices.registrar(token.getName(), pem));
        } catch (DeviceServices.CertificadoInvalidoException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        } catch (DeviceServices.PlacaDeOutroUsuarioException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
        }
    }

    @Operation(summary = "Provisiona uma placa a partir do CSR gerado nela",
            description = "Corpo: o CSR (PKCS#10) em PEM, gerado NA placa (a chave privada nunca sai dela) e trazido pelo USB "
                    + "(tools/provisionar-placa.py do bipe-esp32). O CN do CSR precisa ser igual a 'nome'. Emite o certificado "
                    + "(devices.cert-validade, 30 a 90 dias) e responde a cadeia em PEM (folha + CA emissora). "
                    + "Mesmo nome do mesmo dono = reprovisionamento (o certificado anterior deixa de valer). "
                    + "400 se o CSR não serve; 409 se o nome já é de outro usuário.")
    @PostMapping(value = "/devices/csr", consumes = {MediaType.TEXT_PLAIN_VALUE, "application/pkcs10"},
            produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    public ResponseEntity<String> provisionar(@RequestParam String nome, @RequestBody String csr,
                                              JwtAuthenticationToken token) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.TEXT_PLAIN)
                    .body(deviceServices.provisionar(token.getName(), nome, csr));
        } catch (DeviceServices.CertificadoInvalidoException | DeviceCertificadoServices.CsrInvalidoException e) {
            return ResponseEntity.badRequest().contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
        } catch (DeviceServices.PlacaDeOutroUsuarioException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
        } catch (IllegalStateException e) {
            return emissaoIndisponivel(e);
        }
    }

    // CA emissora não configurada ou vencida: a API sobe sem ela, mas não emite
    private static ResponseEntity<String> emissaoIndisponivel(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).contentType(MediaType.TEXT_PLAIN)
                .body("emissão de certificados indisponível: " + e.getMessage());
    }

    @Operation(summary = "Renova o certificado da placa (só a placa, na porta das placas)",
            description = "Chamado pela própria placa na porta mTLS, autenticada pelo certificado atual. Corpo: CSR em PEM com uma "
                    + "chave NOVA gerada na placa e CN = nome da placa. Responde a cadeia nova em PEM; o certificado novo fica "
                    + "pendente (o atual continua valendo) até a placa usá-lo. Repetir com a mesma chave devolve o mesmo "
                    + "certificado. 400 se o CSR não serve; 429 (com Retry-After) se a última emissão foi há pouco.")
    @PostMapping(value = "/devices/renovar", consumes = {MediaType.TEXT_PLAIN_VALUE, "application/pkcs10"},
            produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize("hasAuthority('SCOPE_DEVICE')")
    public ResponseEntity<String> renovar(@RequestBody String csr, Authentication autenticacao,
                                          HttpServletRequest request) {
        if (!(autenticacao instanceof PlacaAutenticacaoFilter.PlacaAutenticada placa)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        try {
            return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.TEXT_PLAIN)
                    .body(deviceServices.renovar(placa.getPlacaId(), csr, request.getRemoteAddr()));
        } catch (DeviceCertificadoServices.CsrInvalidoException e) {
            return ResponseEntity.badRequest().contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
        } catch (DeviceServices.RenovacaoAntecipadaException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, e.getEspera().toSeconds())))
                    .contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
        } catch (DeviceServices.PlacaNaoAutorizadaException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
        } catch (IllegalStateException e) {
            return emissaoIndisponivel(e);
        }
    }

    @Operation(summary = "Lista as placas do usuário")
    @GetMapping("/devices")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    public ResponseEntity<List<DeviceDTO>> listar(JwtAuthenticationToken token) {
        return ResponseEntity.ok(deviceServices.listar(token.getName()));
    }

    @Operation(summary = "Ativa ou revoga uma placa",
            description = "ativo=false recusa a placa já na próxima requisição (401 na porta das placas). 404 se a placa não é do usuário.")
    @PutMapping("/devices/{id}/ativo")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    public ResponseEntity<DeviceDTO> ativo(@PathVariable long id, @RequestParam boolean ativo,
                                           JwtAuthenticationToken token) {
        try {
            return ResponseEntity.ok(deviceServices.definirAtivo(token.getName(), id, ativo));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
