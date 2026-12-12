package com.github.ryanribeiro.sensor.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;

import com.github.ryanribeiro.sensor.repository.BipeRepository;

/**
 * Ao subir a API, dá número sequencial (1, 2, 3... por destinatário) aos bipes
 * criados antes da coluna "numero" existir. Nas próximas subidas não há nada
 * sem número e a atualização não altera nenhuma linha.
 */
@Configuration(proxyBeanMethods = false)
public class NumeracaoBipesConfig implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(NumeracaoBipesConfig.class);

    private final BipeRepository bipeRepository;
    private final TransactionTemplate transactionTemplate;

    public NumeracaoBipesConfig(BipeRepository bipeRepository, TransactionTemplate transactionTemplate) {
        this.bipeRepository = bipeRepository;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public void run(String... args) {
        Integer numerados = transactionTemplate.execute(status -> bipeRepository.numerarBipesSemNumero());
        if (numerados != null && numerados > 0) {
            log.info("{} bipes antigos receberam número sequencial por destinatário", numerados);
        }
    }
}
