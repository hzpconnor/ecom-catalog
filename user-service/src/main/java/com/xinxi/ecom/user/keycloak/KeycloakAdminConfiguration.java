package com.xinxi.ecom.user.keycloak;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the Keycloak admin client. Tests switch the real implementation off with
 * {@code ecom.keycloak.enabled=false} and contribute their own bean.
 */
@Configuration
@EnableConfigurationProperties(KeycloakAdminProperties.class)
public class KeycloakAdminConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "ecom.keycloak", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    @ConditionalOnMissingBean(KeycloakAdminClient.class)
    public KeycloakAdminClient restClientKeycloakAdminClient(KeycloakAdminProperties properties) {
        return new RestClientKeycloakAdminClient(properties);
    }
}
