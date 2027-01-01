package com.tarkev.ordersupport.service;

import org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration;
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextType;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

/**
 * The management port runs in a context of its own, which the service's filters do not reach: the context log of
 * 5.06 answered anyone (14.05). The same check runs here; an operator's token opens the context log.
 */
@ManagementContextConfiguration(ManagementContextType.CHILD)
class ManagementSecurity {
    @Bean
    FilterRegistrationBean<CallerAuthentication> managementCallerAuthentication(CallerTokens tokens) {
        var registration = new FilterRegistrationBean<>(new CallerAuthentication(tokens));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
