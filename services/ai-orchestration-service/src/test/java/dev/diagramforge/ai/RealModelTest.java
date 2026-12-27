package dev.diagramforge.ai;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "withOllama", matches = "true")
class RealModelTest {
    @Test
    void groundedShopSphere() {
        String request = """
                Design an e-commerce platform named ShopSphere.
                The application should support:
                1. Customer registration and authentication.
                2. Order creation and order history.
                3. Online payment processing.
                4. Asynchronous email, SMS and push notifications.
                5. Reliable message delivery.
                Include a web client, API gateway, Order Service, Payment Service, Notification Service,
                a message broker and appropriate databases.
                Use RabbitMQ for asynchronous messaging.
                Follow the uploaded ShopSphere business requirements.
                Keep the architecture simple and avoid unnecessary microservices.
                """.strip().replaceAll("\\s+", " ");
        var source = new Proposal.Source("D1", java.util.UUID.randomUUID(), "1", "c1", "Delivery",
                "Notifications must be delivered asynchronously with three retry attempts. "
                + "All backend services must use Java Spring Boot. Orders must use PostgreSQL.");
        var input = new Proposal.Input(request, Proposal.Style.MICROSERVICES,
                new Proposal.Context("RETRIEVED", java.util.List.of(source)));
        try (var app = new SpringApplicationBuilder(AiOrchestrationApplication.class)
                .run("--server.port=0", "--GENERATION_ENABLED=true")) {
            var draft = app.getBean(DraftGenerator.class).generate(input,
                    stage -> { if (stage != null) System.out.println(stage); });
            assertNull(draft.failure());
            var proposal = draft.result();
            assertEquals(input.style(), proposal.style());
            var graph = proposal.graph();
            assertTrue(graph.nodes().size() >= 7);
            assertTrue(graph.nodes().stream().anyMatch(n -> n.componentType().equals("MESSAGE_BROKER")
                    && !n.evidenceReferences().isEmpty()));
            assertTrue(graph.edges().stream().anyMatch(e -> e.retryPolicy() != null
                    && e.retryPolicy().get("maxAttempts") == 4));
            JobStore.validateProjection(PromptSchema.JSON.valueToTree(graph.projection()));
            System.out.printf("ShopSphere: %d nodes, %d edges, %s%n",
                    graph.nodes().size(), graph.edges().size(), proposal.calls());
        }
    }

    static final String EXAMPLE = "Design a notification management system that supports email, SMS and push notifications using asynchronous message processing.";

    @Test
    void localNotificationSystem() throws Exception {
        try (var app = new SpringApplicationBuilder(AiOrchestrationApplication.class)
                .run("--server.port=0", "--GENERATION_ENABLED=true")) {
            var result = app.getBean(DraftGenerator.class).generate(new Proposal.Input(EXAMPLE,
                    Proposal.Style.EVENT_DRIVEN, Proposal.Context.empty("NO_MATCH")),
                    stage -> { if (stage != null) System.out.println(stage); });
            assertNull(result.failure());
            var proposal = result.result();
            String json = PromptSchema.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(proposal);
            Files.writeString(Path.of("target", "notification.json"), json);
            assertTrue(proposal.graph().nodes().size() >= 2);
            assertTrue(proposal.graph().edges().stream().anyMatch(e ->
                    e.communicationType().equals("ASYNCHRONOUS") || e.communicationType().equals("EVENT_DRIVEN")));
            for (String channel : new String[]{"email", "sms", "push"})
                assertTrue((proposal.summary() + proposal.graph().nodes()).toLowerCase(Locale.ROOT).contains(channel));
            assertTrue(proposal.warnings().isEmpty());
            assertFalse(proposal.requirements().functional().isEmpty());
            assertFalse(proposal.requirements().nonFunctional().isEmpty());
            assertEquals(System.getProperty("expectedModel", "qwen3:4b-instruct"), proposal.model());
            assertTrue(proposal.calls().stream().allMatch(c -> c.outputTokens() > 0));
        }
    }
}
