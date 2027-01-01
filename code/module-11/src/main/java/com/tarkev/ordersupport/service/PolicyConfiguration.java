package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import io.opentelemetry.api.trace.Tracer;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(PolicyProperties.class)
@ConditionalOnProperty(name = "assistant.policies.enabled", havingValue = "true", matchIfMissing = true)
class PolicyConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(PolicyConfiguration.class);

    @Bean
    PolicyIndex policyIndex(DataSource database, AssistantProperties assistant, PolicyProperties policies, Tracer tracer) {
        var embeddings = new OllamaEmbeddings(assistant.ollamaBaseUrl(), policies.embeddingModel());
        return new PolicyIndex(database, embeddings, Chunking.BY_SECTION, tracer);
    }

    /** The index is derived from the documents: refreshed at start, in the background; a failed refresh keeps the last one. */
    @Bean
    ApplicationRunner refreshPolicyIndex(PolicyIndex index, PolicyProperties policies) {
        return arguments -> Thread.ofVirtual().name("policy-index").start(() -> {
            try {
                var documents = PolicyDocument.loadAll(Path.of(policies.directory()));
                int embedded = index.refresh(documents);
                int dropped = index.dropOthers(documents);
                LOG.info("policy index refreshed: {} chunks embedded, {} dropped", embedded, dropped);
            } catch (Exception e) {
                LOG.warn("policy index not refreshed, the previous one stays: {}", e.getMessage());
            }
        });
    }
}
