package dev.diagramforge.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

@EnabledIfSystemProperty(named = "withOllama", matches = "true")
class RealModelTest {
    @Test
    void realOllamaRepairsAnInjectedBrokenConnection() {
        try (var app =
                new SpringApplicationBuilder(AiOrchestrationApplication.class)
                        .run("--server.port=0")) {
            var live = app.getBean(ChatModel.class);
            var model = mock(ChatModel.class);
            // Force this otherwise intermittent fault. Only the endpoint repair calls Ollama.
            String broken =
                    """
{"style":"EVENT_DRIVEN","name":"Notify","summary":"Buffer notifications",
 "nodes":[{"key":"api","name":"Notification API","type":"MICROSERVICE","technology":"Java",
           "responsibility":"Publish alerts","source":""},
          {"key":"queue","name":"Queue","type":"MESSAGE_BROKER","technology":"RabbitMQ",
           "responsibility":"Buffer alerts","source":""}],
 "edges":[{"from":"api","to":"missing","protocol":"AMQP","communication":"ASYNCHRONOUS"}],
 "decisions":[{"title":"Buffer","rationale":"Decouple"}],"assumptions":[],"risks":["Backlog"]}
""";
            when(model.call(any(Prompt.class)))
                    .thenReturn(
                            new ChatResponse(
                                    List.of(
                                            new Generation(
                                                    new AssistantMessage(
                                                            "{\"labels\":[\"FUNCTIONAL\"]}")))),
                            new ChatResponse(List.of(new Generation(new AssistantMessage(broken)))))
                    .thenAnswer(call -> live.call(call.getArgument(0, Prompt.class)));
            var generator =
                    new DraftGenerator(
                            true,
                            model,
                            app.getBean(LocalModels.class),
                            new SimpleMeterRegistry(),
                            4096,
                            90,
                            0);
            try {
                var draft =
                        generator.generate(
                                new Proposal.Input(
                                        "Queue notifications.",
                                        Proposal.Style.EVENT_DRIVEN,
                                        Proposal.Context.empty("NO_MATCH")),
                                ignored -> {});
                assertNull(draft.failure(), draft.diagnostics().toString());
                var graph = draft.result().graph();
                assertEquals(
                        graph.nodes().getFirst().id(), graph.edges().getFirst().sourceNodeId());
                assertEquals(graph.nodes().getLast().id(), graph.edges().getFirst().targetNodeId());
                assertTrue(draft.result().calls().getLast().outputTokens() > 0);
                verify(model, times(3)).call(any(Prompt.class));
            } finally {
                generator.shutdown();
            }
        }
    }

    @Test
    void groundedShopSphere() {
        String request =
                """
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
"""
                        .strip()
                        .replaceAll("\\s+", " ");
        var source =
                new Proposal.Source(
                        "D1",
                        java.util.UUID.randomUUID(),
                        "1",
                        "c1",
                        "Delivery",
                        "Notifications must be delivered asynchronously with three retry attempts."
                                + " All backend services must use Java Spring Boot. Orders must use"
                                + " PostgreSQL.");
        var input =
                new Proposal.Input(
                        request,
                        Proposal.Style.MICROSERVICES,
                        new Proposal.Context("RETRIEVED", java.util.List.of(source)));
        try (var app =
                new SpringApplicationBuilder(AiOrchestrationApplication.class)
                        .run("--server.port=0", "--GENERATION_ENABLED=true")) {
            var draft =
                    app.getBean(DraftGenerator.class)
                            .generate(
                                    input,
                                    stage -> {
                                        if (stage != null) System.out.println(stage);
                                    });
            assertNull(draft.failure(), draft.diagnostics().toString());
            var proposal = draft.result();
            assertEquals(input.style(), proposal.style());
            var graph = proposal.graph();
            assertTrue(graph.nodes().size() >= 7);
            assertTrue(
                    graph.nodes().stream()
                            .anyMatch(
                                    n ->
                                            n.componentType().equals("MESSAGE_BROKER")
                                                    && !n.evidenceReferences().isEmpty()));
            assertTrue(
                    graph.edges().stream()
                            .anyMatch(
                                    e ->
                                            e.retryPolicy() != null
                                                    && e.retryPolicy().get("maxAttempts") == 4));
            JobStore.validateProjection(PromptSchema.JSON.valueToTree(graph.projection()));
            System.out.printf(
                    "ShopSphere: %d nodes, %d edges, %s%n",
                    graph.nodes().size(), graph.edges().size(), proposal.calls());
        }
    }

    static final String EXAMPLE =
            "Design a notification management system that supports email, SMS and push"
                    + " notifications using asynchronous message processing.";

    @Test
    void localNotificationSystem() throws Exception {
        try (var app =
                new SpringApplicationBuilder(AiOrchestrationApplication.class)
                        .run("--server.port=0", "--GENERATION_ENABLED=true")) {
            var result =
                    app.getBean(DraftGenerator.class)
                            .generate(
                                    new Proposal.Input(
                                            EXAMPLE,
                                            Proposal.Style.EVENT_DRIVEN,
                                            Proposal.Context.empty("NO_MATCH")),
                                    stage -> {
                                        if (stage != null) System.out.println(stage);
                                    });
            assertNull(result.failure());
            var proposal = result.result();
            String json =
                    PromptSchema.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(proposal);
            Files.writeString(Path.of("target", "notification.json"), json);
            assertTrue(proposal.graph().nodes().size() >= 2);
            assertTrue(
                    proposal.graph().edges().stream()
                            .anyMatch(
                                    e ->
                                            e.communicationType().equals("ASYNCHRONOUS")
                                                    || e.communicationType()
                                                            .equals("EVENT_DRIVEN")));
            for (String channel : new String[] {"email", "sms", "push"})
                assertTrue(
                        (proposal.summary() + proposal.graph().nodes())
                                .toLowerCase(Locale.ROOT)
                                .contains(channel));
            assertTrue(proposal.warnings().isEmpty());
            assertFalse(proposal.requirements().functional().isEmpty());
            assertFalse(proposal.requirements().nonFunctional().isEmpty());
            assertEquals(
                    System.getProperty("expectedModel", "qwen3:4b-instruct"), proposal.model());
            assertTrue(proposal.calls().stream().allMatch(c -> c.outputTokens() > 0));
        }
    }
}
