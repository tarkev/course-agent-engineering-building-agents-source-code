package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.returns.ReturnActivities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Incident Drill 1 (8.09). With the profile "drill-1" the process halts right after the refund activity has recorded a
 * refund, before the activity can report it: a kill -9 at the worst moment, made repeatable.
 */
@Configuration
@Profile("drill-1")
class DrillOneConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(DrillOneConfiguration.class);

    @Bean
    static BeanPostProcessor haltAfterRefund() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                return bean instanceof ReturnActivities activities ? new HaltingActivities(activities) : bean;
            }
        };
    }

    record HaltingActivities(ReturnActivities delegate) implements ReturnActivities {
        @Override
        public String issueLabel(String caseId, String orderId) {
            return delegate.issueLabel(caseId, orderId);
        }

        @Override
        public String refund(String caseId, String orderId, String customerId) {
            String outcome = delegate.refund(caseId, orderId, customerId);
            LOG.warn("drill-1: refund for {} recorded ({}); halting the process", caseId, outcome);
            Runtime.getRuntime().halt(137);
            return outcome;
        }

        @Override
        public void notifyCustomer(String key, String customerId, String message) {
            delegate.notifyCustomer(key, customerId, message);
        }

        @Override
        public void voidLabel(String caseId) {
            delegate.voidLabel(caseId);
        }
    }
}
