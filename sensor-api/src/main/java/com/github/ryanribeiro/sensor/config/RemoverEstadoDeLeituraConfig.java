package com.github.ryanribeiro.sensor.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A API não guarda mais o que cada usuário já viu: quem sabe qual foi o
 * último bipe avisado é o dispositivo (o bipe-esp32 compara
 * GET /bipes/ultimo-numero com o próprio cache). Ao subir, apaga a coluna
 * do antigo /bipes/check-new-bipes, que o ddl-auto=update não remove.
 * Nas próximas subidas a coluna já não existe e nada muda.
 */
@Configuration(proxyBeanMethods = false)
public class RemoverEstadoDeLeituraConfig implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(RemoverEstadoDeLeituraConfig.class);

    private final JdbcTemplate jdbc;

    public RemoverEstadoDeLeituraConfig(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        Integer existe = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE LOWER(table_name) = 'tb_users' AND LOWER(column_name) = 'ultimo_bipe_verificado_id'",
                Integer.class);
        if (existe == null || existe == 0) return;
        jdbc.execute("ALTER TABLE tb_users DROP COLUMN ultimo_bipe_verificado_id");
        log.info("Coluna tb_users.ultimo_bipe_verificado_id removida: o estado de leitura fica no dispositivo");
    }
}
