package com.percy.cursos.config;

import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import com.percy.cursos.service.CashRegisterBootstrapService;

@Configuration
public class DataInitializer {

    @Bean
    @Order(1)
    @ConditionalOnProperty(name = "app.seed-users", havingValue = "true")
    public CommandLineRunner seedBar(InitialBarData initialBarData, Environment env) {
        ZoneId barZone = ZoneId.of(env.getProperty("APP_TIMEZONE", "America/Lima"));
        return args -> initialBarData.seed(LocalDateTime.now(barZone));
    }

    // Las cajas y sus migraciones también se inicializan sin datos de demostración.
    @Bean
    @Order(2)
    public CommandLineRunner seedCashRegisters(CashRegisterBootstrapService cashRegisterBootstrapService) {
        return args -> cashRegisterBootstrapService.run();
    }
}
