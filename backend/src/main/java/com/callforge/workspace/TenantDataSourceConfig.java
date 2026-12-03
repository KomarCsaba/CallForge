package com.callforge.workspace;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
class TenantDataSourceConfig {

    /** Wraps the application's DataSource so connections follow the request's {@code TenantContext}. */
    @Bean
    static BeanPostProcessor tenantAwareDataSourcePostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                return bean instanceof DataSource ds && !(bean instanceof TenantAwareDataSource)
                        ? new TenantAwareDataSource(ds) : bean;
            }
        };
    }
}
