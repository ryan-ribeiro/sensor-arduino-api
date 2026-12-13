package com.github.ryanribeiro.sensor.controller;

import java.security.cert.X509Certificate;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.github.ryanribeiro.sensor.dto.DeviceDTO;
import com.github.ryanribeiro.sensor.services.DeviceServices;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

/** Placas com certificado próprio (mTLS, etapa 3 da spec de segurança). */
@RestController
@Tag(name = "Dispositivos", description = "Placas com certificado próprio: cadastro, revogação e token por mTLS")
public class DeviceController {

    static final String ATRIBUTO_CERT = "jakarta.servlet.request.X509Certificate";

    private final DeviceServices deviceServices;
    private final int portaDasPlacas;

    public DeviceController(DeviceServices deviceServices,
                            @Value("${devices.port:8444}") int portaDasPlacas) {
        this.deviceServices = deviceServices;
        this.portaDasPlacas = portaDasPlacas;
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

    @Operation(summary = "Lista as placas do usuário")
    @GetMapping("/devices")
    @PreAuthorize("hasAuthority('SCOPE_USER')")
    public ResponseEntity<List<DeviceDTO>> listar(JwtAuthenticationToken token) {
        return ResponseEntity.ok(deviceServices.listar(token.getName()));
    }

    @Operation(summary = "Ativa ou revoga uma placa",
            description = "ativo=false impede a placa de obter novos tokens (o token já emitido vale até 1 h). 404 se a placa não é do usuário.")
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

    @Operation(summary = "Token da placa (mTLS)",
            description = "Só na porta das placas (devices.port, 8444), que exige certificado de cliente da CA das placas. "
                    + "Sem corpo: a placa é identificada pelo certificado do handshake. Devolve o JWT do dono, válido por 1 h. "
                    + "401 se o certificado não é de uma placa ativa cadastrada; 403 fora da porta das placas.")
    @SecurityRequirements  // sem JWT: a credencial é o certificado
    @PostMapping("/devices/token")
    public ResponseEntity<Object> token(HttpServletRequest request) {
        if (request.getLocalPort() != portaDasPlacas) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("use a porta das placas (" + portaDasPlacas + ")");
        }
        Object atributo = request.getAttribute(ATRIBUTO_CERT);
        if (!(atributo instanceof X509Certificate[] cadeia) || cadeia.length == 0) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(deviceServices.emitirToken(cadeia[0]));
        } catch (DeviceServices.PlacaNaoAutorizadaException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(e.getMessage());
        }
    }
}
