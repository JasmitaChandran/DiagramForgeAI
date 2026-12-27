package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ConfigurationReader.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.util.List;

class ConfigurationReaderTest {
    private final ConfigurationReader reader = new ConfigurationReader();

    private static Upload file(Format format, String entity, String text) {
        return new Upload(format, entity, text);
    }

    @Test
    void recognizesSupportedFormatsAndKeepsOnlyTypedFacts() {
        String secret = "test" + "-redaction-marker";
        var observed =
                reader.read(
                        List.of(
                                file(
                                        Format.COMPOSE,
                                        null,
                                        """
services:
  notify:
    image: registry.local/team/notify:v1
    ports:
      - "127.0.0.1:18080:8080"
      - target: 9000
        published: 9001
        protocol: udp
    networks: [internal]
    depends_on: [db]
    environment:
      SPRING_DATASOURCE_URL: "jdbc:postgresql://account:%s@db:5432/alerts?secret=%s"
      PASSWORD: "%s"
    command: ["sh", "-c", "echo %s"]
  db:
    image: postgres:17
    expose: ["5432"]
"""
                                                .formatted(secret, secret, secret, secret)),
                                file(
                                        Format.OPENAPI,
                                        "notify",
                                        """
{"openapi":"3.1.0","servers":[{"url":"https://user:%s@private.invalid"}],
 "paths":{"/notifications/{id}":{"get":{"description":"%s","$ref":"http://private.invalid/data"}},
    "/ignored?token=%s":{"post":{}}}}
"""
                                                .formatted(secret, secret, secret)),
                                file(
                                        Format.KUBERNETES,
                                        null,
                                        """
apiVersion: apps/v1
kind: Deployment
metadata: {name: cache, namespace: messaging}
spec:
  template:
    metadata: {labels: {app: cache}}
    spec: {containers: [{name: cache, image: "valkey:8", ports: [{containerPort: 6379}]}]}
---
apiVersion: v1
kind: Service
metadata: {name: cache, namespace: messaging}
spec: {selector: {app: cache}, ports: [{port: 6379}]}
---
apiVersion: v1
kind: Secret
metadata: {name: ignored}
stringData: {password: "%s"}
"""
                                                .formatted(secret)),
                                file(
                                        Format.SPRING_YAML,
                                        "notify",
                                        """
                                        spring:
                                          rabbitmq:
                                            host: broker
                                            port: 5672
                                            password: "%s"
                                        server: {port: 8080, ssl: {enabled: true}}
                                        """
                                                .formatted(secret)),
                                file(
                                        Format.SPRING_PROPERTIES,
                                        null,
                                        """
                                        spring.application.name=worker
                                        spring.data.redis.host=cache
                                        spring.data.redis.port=6379
                                        spring.kafka.bootstrap-servers=events:9092
                                        spring.kafka.password=%s
                                        spring.config.import=optional:file:/tmp/%s
                                        """
                                                .formatted(secret, secret))));
        var notify = observed.services().get("notify");
        assertEquals(List.of("registry.local/team/notify:v1"), notify.images());
        assertTrue(notify.ports().contains(new Port(18080, "TCP", PortScope.PUBLISHED)));
        assertTrue(notify.ports().contains(new Port(9000, "UDP", PortScope.CONTAINER)));
        assertEquals(List.of(new Endpoint("GET", "/notifications/{id}")), notify.endpoints());
        assertEquals(List.of("internal"), notify.networks());
        assertEquals(List.of("HTTPS"), notify.protocols());
        assertEquals(List.of("Valkey"), observed.services().get("messaging/cache").technologies());
        assertEquals(List.of("PostgreSQL"), observed.services().get("db").technologies());
        assertTrue(
                observed.links()
                        .contains(new Link("notify", "db", Relation.STARTUP_ORDER, null, null, 1)));
        assertTrue(
                observed.links()
                        .contains(
                                new Link(
                                        "notify",
                                        "db",
                                        Relation.CONFIGURED_CONNECTION,
                                        "SQL",
                                        5432,
                                        1)));
        assertTrue(
                observed.links()
                        .contains(
                                new Link(
                                        "notify",
                                        "broker",
                                        Relation.CONFIGURED_CONNECTION,
                                        "AMQP",
                                        5672,
                                        4)));
        assertTrue(
                observed.links()
                        .contains(
                                new Link(
                                        "worker",
                                        "cache",
                                        Relation.CONFIGURED_CONNECTION,
                                        "RESP",
                                        6379,
                                        5)));
        assertTrue(
                observed.links()
                        .contains(
                                new Link(
                                        "worker",
                                        "events",
                                        Relation.CONFIGURED_CONNECTION,
                                        "Kafka",
                                        9092,
                                        5)));
        var projection = new JsonMapper().writeValueAsString(observed);
        for (var excluded :
                List.of(secret, "account", "private.invalid", "127.0.0.1", "optional:file"))
            assertFalse(projection.contains(excluded));
    }

    @Test
    void readsSpringProfileDeclarationsWithoutSelectingAnActiveProfile() {
        var observed =
                reader.read(
                        List.of(
                                file(
                                        Format.SPRING_YAML,
                                        null,
                                        """
                                        spring: {application: {name: notify}}
                                        server: {port: 8080}
                                        ---
                                        spring: {config: {activate: {on-profile: test}}}
                                        server: {port: 8081}
                                        """)));
        assertEquals(
                List.of(
                        new Port(8080, "TCP", PortScope.SERVICE),
                        new Port(8081, "TCP", PortScope.SERVICE)),
                observed.services().get("notify").ports());
    }

    @Test
    void rejectsYamlConstructionAliasesDuplicatesDepthAndTrailingJson() {
        for (var input :
                List.of(
                        file(
                                Format.COMPOSE,
                                null,
                                "services: !!javax.script.ScriptEngineManager {}"),
                        file(Format.COMPOSE, null, "services: {a: &a {image: postgres}, b: *a}"),
                        file(
                                Format.COMPOSE,
                                null,
                                "services:\n  a: {image: postgres}\n  a: {image: redis}"),
                        file(
                                Format.COMPOSE,
                                null,
                                "services: {a: {env: "
                                        + "[".repeat(26)
                                        + "0"
                                        + "]".repeat(26)
                                        + "}}"),
                        file(
                                Format.OPENAPI,
                                "api",
                                "{\"openapi\":\"3.0.0\",\"openapi\":\"3.1.0\",\"paths\":{}}"),
                        file(Format.OPENAPI, "api", "{\"openapi\":\"3.0.0\"} {}"),
                        file(Format.SPRING_PROPERTIES, "api", "server.port=5000\nserver.port=6000"),
                        file(Format.SPRING_PROPERTIES, "api", "server.port=" + "x".repeat(100001))))
            assertThrows(GraphErrors.Invalid.class, () -> reader.read(List.of(input)));
    }
}
