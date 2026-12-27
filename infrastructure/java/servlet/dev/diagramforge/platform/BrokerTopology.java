package dev.diagramforge.platform;

import java.util.ArrayList;
import java.util.List;
import org.springframework.amqp.core.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import static dev.diagramforge.platform.Event.Type.*;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("platform")
class BrokerTopology {
    static final String EXCHANGE = "df.events.v1";

    @Bean
    Declarables durableTopology() {
        var entries = new ArrayList<Declarable>();
        var exchange = new DirectExchange(EXCHANGE, true, false);
        var dead = new DirectExchange("df.dead.v1", true, false);
        entries.add(exchange);
        entries.add(dead);
        bind(entries, exchange, dead, "architecture-service", ArchitectureAnalysisRequested,
                DocumentIndexed, DocumentIndexingFailed);
        bind(entries, exchange, dead, "ai-orchestration-service", ArchitectureGenerationRequested,
                ArchitectureGenerationCompleted, ArchitectureGenerationFailed, ArchitectureAnalysisCompleted,
                ArchitectureAnalysisFailed, ArchitectureVersionCreated);
        bind(entries, exchange, dead, "knowledge-service", DocumentUploaded, ArchitectureDecisionChanged);
        return new Declarables(entries);
    }

    private static void bind(List<Declarable> entries, DirectExchange exchange, DirectExchange dead,
                             String service, Event.Type... types) {
        String name = "df." + service + ".v1";
        Queue dlq = QueueBuilder.durable(name + ".dlq").build();
        Queue queue = QueueBuilder.durable(name).deadLetterExchange(dead.getName())
                .deadLetterRoutingKey(name).build();
        entries.add(queue);
        entries.add(dlq);
        entries.add(BindingBuilder.bind(dlq).to(dead).with(name));
        for (var type : types) entries.add(BindingBuilder.bind(queue).to(exchange).with(type.name()));
    }
}
